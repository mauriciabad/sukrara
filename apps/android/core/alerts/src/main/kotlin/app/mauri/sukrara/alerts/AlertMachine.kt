// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import java.time.ZoneId

/** Everything that can change what alerts (one call of [AlertMachine.handle] each). */
sealed interface AlertInput {
    /**
     * A new reading (any source; an older one than the newest only re-evaluates). [delivered]: the source in use brought it;
     * false = one the source before it left, which is no first reading of this one (SPEC §1 "The source's start").
     * [sameUntil]: the source said already that it still shows this reading's number, believed until then (epoch s, 0 = no):
     * told with the reading, since an old one alone would ring no data at once.
     */
    data class Reading(val reading: AlertReading, val delivered: Boolean = true, val sameUntil: Long = 0) : AlertInput

    /** The timer ([AlertEffect.Schedule]) or any re-check. */
    data object Tick : AlertInput

    /** The treatment log changed (logged, edited, deleted; deleted ones already left out). */
    data class Treatments(val doses: Doses) : AlertInput

    data class Settings(val settings: AlertSettings) : AlertInput

    /** The sensor started, ended or was replaced (null = none known). */
    data class Sensor(val sensor: SensorWindow?) : AlertInput

    /**
     * The reading source started at [startedAt] (epoch s; null = none): no data counts from it until a newer reading,
     * so a source that never delivers a first reading alerts too. [sameUntil]: what a new start would forget, for a machine
     * that got this source's reading first ([Reading.sameUntil]).
     */
    data class Source(val startedAt: Long?, val sameUntil: Long = 0) : AlertInput

    /**
     * The source still shows a number that brings no reading, believed [until] (epoch s, 0 = no more), and [shown] = which one
     * (SPEC §1 "The same number", "A low that lasts").
     */
    data class SameNumber(val until: Long, val shown: ShownNumber = ShownNumber.STEADY) : AlertInput

    /** The source shows another number and can't tell how old it is (SPEC §1 "A number of unknown age"). */
    data class Held(val reading: AlertReading) : AlertInput

    /** The source in use now says when its glucose was measured: what another one said of a number it couldn't date is over. */
    data object Dated : AlertInput

    /** This device's actions (SPEC §2): never shared with the followers. */
    data class Mute(val kind: AlertKind, val minutes: Int) : AlertInput

    data class RemindLess(val kind: AlertKind) : AlertInput

    data class RemindAsUsual(val kind: AlertKind) : AlertInput

    data class Unmute(val kind: AlertKind) : AlertInput

    /** *Mute all* until [until] (epoch s, [Rules.NEVER] = until turned off). */
    data class MuteAll(val until: Long) : AlertInput

    data object UnmuteAll : AlertInput

    /** #39: the wearer tapped, swiped or opened [kind]'s alert (or the app while it rang): an answer on this phone. */
    data class Acknowledge(val kind: AlertKind) : AlertInput

    /** The wearer's `alert` event (followers mirroring the wearer; ignored otherwise). */
    data class Remote(val event: AlertEvent) : AlertInput
}

/** What the runtime does, in order; [Schedule] is always the last effect of a call. */
sealed interface AlertEffect {
    /**
     * Post [firing]'s notification ([silent]: shown again after a restart, no sound). [quiet]: a new alert shown
     * without sound or vibration and never on the wrist, as her *Alert sources* ask (SPEC §2): the pump rings for it.
     */
    data class Fire(val firing: Firing, val silent: Boolean = false, val quiet: Boolean = false) : AlertEffect

    /** Show [firing] without sound: the episode's alert on screen again between its alerts (SPEC §1 "Showing an alert"). */
    data class Show(val firing: Firing) : AlertEffect

    /** Remove the notification of firing [id]. */
    data class Clear(val kind: AlertKind, val id: String) : AlertEffect

    /** [side]'s Mute / Remind less ended: back by the margin (history line, badge). */
    data class Back(val side: Side) : AlertEffect

    /** Send [event] to the followers (wearer only; what the rules decide without this device's actions). */
    data class Mirror(val event: AlertEvent) : AlertEffect

    /** #39 (a follower): the wearer answered the escalated [firing]: show it again plain, without sound. */
    data class Answered(val firing: Firing) : AlertEffect

    /** #39 (the wearer): nobody answered the very low here for [minutes]: the followers got it escalated (history). */
    data class Escalated(val minutes: Int) : AlertEffect

    /** Wake [at] (epoch s, exact alarm) and send [AlertInput.Tick]; null = no timer needed. */
    data class Schedule(val at: Long?) : AlertEffect
}

/**
 * The alert state machine of one device, the one entry point of the runtime: [handle] an [AlertInput] at `now`, get
 * [AlertEffect]s. Per [role]: the wearer runs the rules twice (SPEC §2) — [local] with this device's actions for its
 * notifications, [shared] without them for the followers ([AlertEffect.Mirror]); a follower with its own rules runs
 * [local]; a follower mirroring the wearer shows the wearer's events through [WearerMirror] and still checks its own
 * `no_data` locally (its link to the wearer). [snapshot] after every call; [start] after a restart, also from the
 * alarm receiver with the service dead (no data needs only the saved last reading and `now`).
 */
class AlertMachine(
    val role: AlertRole,
    settings: AlertSettings,
    doses: Doses = Doses(),
    private val newId: () -> String = AlertEngine::randomId,
    /** The local time zone of this device: the night window is read in it (SPEC §1 "Night alerts"). */
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    var settings: AlertSettings = settings
        private set

    /** The log as it came, and what the rules know of its doses' ages. */
    private var logged = doses
    private var known = KnownDoses()

    /** The doses at the times the rules count them: as old as they are, whatever the clock did since ([KnownDoses]). */
    var doses: Doses = doses
        private set
    private val local = AlertEngine(zone, wearersOwn = role == AlertRole.WEARER, newId = newId)

    /** The wearer's run for the followers: carbs never quiet very low there (#2). */
    private val shared = if (role == AlertRole.WEARER) AlertEngine(zone, wearersOwn = false, newId = newId) else null
    private var mirror = if (role == AlertRole.FOLLOWER_MIRROR) WearerMirror() else null
    private var lastNow = 0L

    /** The wearer's wait for an answer to a very low (#39). */
    private var escalation = EscalationMemory()

    /** [lastNow]'s moment on the monotonic clock (null = not seen in this process). */
    private var lastElapsed: Long? = null

    /** How far every kept time was moved back since this machine was made (s): whoever keeps times beside it moves them too. */
    var movedBack = 0L
        private set

    /**
     * The rules [local] runs at [now]: a mirroring follower checks only `no_data` itself (its day or night rule, read at
     * [now]: the night set would turn very low on again).
     */
    private fun localSettings(now: Long): AlertSettings {
        if (role != AlertRole.FOLLOWER_MIRROR) return settings
        val inForce = settings.at(now, zone())
        return inForce.copy(
            rules =
                AlertKind.entries.associateWith { k ->
                    inForce.rule(k).let {
                        if (k ==
                            AlertKind.NO_DATA
                        ) {
                            it
                        } else {
                            it.copy(on = false)
                        }
                    }
                },
            night = inForce.night.copy(on = false),
        )
    }

    /**
     * The settings with the rules in force at [now] (the night set inside its window): what an alert rings with. The
     * wearer's own phone rings as her *Alert sources* ask (SPEC §2: like an alarm only where [AlertSettings.ring] says).
     */
    fun settingsAt(now: Long): AlertSettings =
        settings.at(now, zone()).let { if (role == AlertRole.WEARER) it.ringing() else it }.copy(wearersOwn = role == AlertRole.WEARER)

    /**
     * The wearer's own rings her *Alert sources* quiet (SPEC §2): shown without sound. Only this phone's own
     * notifications: the followers' run, its events and the escalation stay as the rules decide.
     */
    private fun rang(effects: List<AlertEffect>, now: Long): List<AlertEffect> {
        if (role != AlertRole.WEARER || settings.preset != RingPreset.QUIET) return effects
        val inForce = settings.at(now, zone())
        return effects.map { e ->
            if (e is AlertEffect.Fire && !e.silent && inForce.ring(e.firing.kind) == AlertRing.SILENT) e.copy(quiet = true) else e
        }
    }

    val engine: AlertEngine get() = local
    val wearerMirror: WearerMirror? get() = mirror

    /**
     * Restores [saved] (ignored when it belongs to another role) and seeds the newest stored reading [seed], sensor
     * [sensor], then evaluates once (whatever came due while the process was down; a stale reading never alerts).
     * Returns the notifications to show again silently, what alerts now, and the timer.
     */
    fun start(
        saved: AlertState?,
        seed: AlertReading?,
        sensor: SensorWindow?,
        now: Long,
        elapsed: Long? = null,
    ): List<AlertEffect> {
        val state = saved?.let { if (it.role == role) it else carried(it) }
        local.sensor = sensor
        shared?.sensor = sensor
        val shown = state?.let { local.restore(it.local, localSettings(now), now) }.orEmpty()
        state?.shared?.let { shared?.restore(it, settings, now) }
        state?.mirror?.let { if (role == AlertRole.FOLLOWER_MIRROR) mirror = WearerMirror(it) }
        if (role == AlertRole.WEARER) escalation = state?.escalation ?: EscalationMemory()
        // the clock and the ages of what is logged are this device's, whatever it watches now
        lastNow = saved?.lastNow ?: 0
        known = saved?.doses ?: KnownDoses()
        observe(now, elapsed) // a clock set back while the process was down
        log(logged, now)
        local.seed(seed?.notAfter(now))
        shared?.seed(seed?.notAfter(now))
        // what came due while the process was down (no data, a repeat, a mute's end) alerts now; stale readings can't
        // (an alert up shows again with its reading as old as it was, so the newer ones replace its value)
        val again = shown.map { AlertEffect.Fire(it.shiftedBack(movedBack), silent = true) }
        return rang(again + reevaluate(now), now) + schedule(now)
    }

    /**
     * #6: a *Settings from* change (mirroring the wearer ↔ own rules) still watches the same person, so this device's
     * Mute all and side mutes carry over to the new role (and its own no data); any other role change, a new follow or
     * *Stop following* starts fresh (null).
     */
    private fun carried(s: AlertState): AlertState? {
        val followers = setOf(AlertRole.FOLLOWER_OWN, AlertRole.FOLLOWER_MIRROR)
        if (s.role !in followers || role !in followers) return null
        val m = s.mirror ?: MirrorMemory()
        val noData = s.local.episodes.filterKeys { it == AlertGroup.NO_DATA }
        return if (role == AlertRole.FOLLOWER_OWN) {
            val local =
                s.local.copy(
                    episodes = noData,
                    snoozes = m.snoozes + s.local.snoozes,
                    muteAllUntil = maxOf(s.local.muteAllUntil, m.muteAllUntil),
                )
            AlertState(role = role, local = local, lastNow = s.lastNow)
        } else {
            val local = s.local.copy(episodes = noData, snoozes = s.local.snoozes.filterKeys { it == Side.NO_DATA })
            val mirror = MirrorMemory(snoozes = s.local.snoozes.filterKeys { it != Side.NO_DATA }, muteAllUntil = s.local.muteAllUntil)
            AlertState(role = role, local = local, mirror = mirror, lastNow = s.lastNow)
        }
    }

    /** What every surface shows about this device's alerts (the mirror's mutes on a mirroring follower). */
    fun uiState(now: Long): AlertUiState {
        val nightUntil = if (settings.nightAt(now, zone())) settings.night.nextSwitch(now, zone()) ?: 0 else 0
        val inForce = localSettings(now).at(now, zone()).copy(wearersOwn = role == AlertRole.WEARER)
        val own = AlertUiState.of(local, inForce, doses, now).copy(nightUntil = nightUntil)
        val m = mirror ?: return own
        return own.copy(
            quiet = own.quiet + AlertUiState.ofMirror(m, settingsAt(now), now).quiet,
            muteAllUntil = maxOf(own.muteAllUntil, m.muteAllUntil.takeIf { it > now } ?: 0),
        )
    }

    /** The badge under the value at [now] (the effective rules, also a mirroring follower's: the wearer's). */
    fun status(now: Long): AlertStatus =
        AlertStatus.of(local.last, settingsAt(now), doses, now, uiState(now)).let {
            // the card finds the treatment by its time in the log
            if (it is AlertStatus.Taken) it.copy(at = known.loggedAt(it.treatment, it.at)) else it
        }

    fun snapshot(): AlertState =
        AlertState(
            role = role,
            local = local.snapshot(),
            shared = shared?.snapshot(),
            mirror = mirror?.snapshot(),
            lastNow = lastNow,
            escalation = escalation,
            doses = known,
        )

    /** The treatment log is [d] at [now]. */
    private fun log(d: Doses, now: Long) {
        logged = d
        known = known.with(d, now)
        doses = known.counted(d, now)
    }

    /**
     * Notes [now] at [elapsed] (the monotonic clock in s, `SystemClock.elapsedRealtime`; null = unknown). A clock set
     * back (beyond NTP noise) moves every kept time back with it ([AlertEngine.shiftBack]): by exactly the jump when
     * the monotonic clock says how much time passed since the last input, else (the first input after a restart) as if
     * none had, so what was due comes at most that long later. Every input does it by itself ([handle]).
     *
     * The doses keep their age ([KnownDoses]), back and forward: a clock put forward moves them too, and what is compared with
     * their times goes with them, so a quiet the person lifted stays lifted, and carbs from before a very low are no answer to it.
     */
    fun observe(now: Long, elapsed: Long?) {
        val passed = lastElapsed?.let { prev -> elapsed?.minus(prev)?.takeIf { it >= 0 } }
        val delta = lastNow + (passed ?: 0) - now
        if (delta > Rules.CLOCK_BACK_TOLERANCE_S) {
            known = known.setBack(logged, delta, measured = passed != null, now)
            local.shiftBack(delta)
            shared?.shiftBack(delta)
            mirror?.shiftBack(delta)
            escalation = escalation.copy(since = escalation.since.shiftedBack(delta))
            movedBack += delta
        } else if (passed == null) {
            known = known.away(-delta)
        } else if (-delta > Rules.CLOCK_BACK_TOLERANCE_S) {
            known = known.putForward(-delta)
            local.dosesForward(-delta)
            shared?.dosesForward(-delta)
            escalation = escalation.copy(since = escalation.since.shiftedBack(delta))
        }
        doses = known.counted(logged, now)
        if (passed != null || delta > Rules.CLOCK_BACK_TOLERANCE_S || now > lastNow) lastNow = now
        if (elapsed != null) lastElapsed = elapsed
    }

    /** Runs [input] at [now] (epoch s); [elapsed] = the monotonic clock in s, so a clock set back is measured exactly. */
    fun handle(input: AlertInput, now: Long, elapsed: Long? = null): List<AlertEffect> {
        observe(now, elapsed)
        val out = mutableListOf<AlertEffect>()
        when (input) {
            is AlertInput.Reading -> {
                out += published(shared?.reading(input.reading, settings, doses, now, input.delivered, input.sameUntil))
                out += mirrorReading(input.reading, now)
                out += own(local.reading(input.reading, localSettings(now), doses, now, input.delivered, input.sameUntil))
            }

            AlertInput.Tick -> {
                out += published(shared?.evaluate(settings, doses, now))
                out += mirrorReading(local.last, now)
                out += own(local.evaluate(localSettings(now), doses, now))
            }

            is AlertInput.Treatments -> {
                log(input.doses, now)
                out += reevaluate(now)
            }

            is AlertInput.Settings -> {
                settings = input.settings
                if (!settings.on) mirror?.let { m -> m.hideAll().forEach { out += AlertEffect.Clear(it.kind, it.id) } }
                out += reevaluate(now)
            }

            is AlertInput.Sensor -> {
                local.sensor = input.sensor
                shared?.sensor = input.sensor
                out += reevaluate(now)
            }

            is AlertInput.Source -> {
                out += published(shared?.sourceStarted(input.startedAt, settings, doses, now, input.sameUntil))
                out += own(local.sourceStarted(input.startedAt, localSettings(now), doses, now, input.sameUntil))
            }

            is AlertInput.SameNumber -> {
                out += published(shared?.sameNumber(input.until, input.shown, settings, doses, now))
                out += own(local.sameNumber(input.until, input.shown, localSettings(now), doses, now))
            }

            is AlertInput.Held -> {
                val news = shared != null && Rules.possibleLow(input.reading, now) && !shared.knows(input.reading, now)
                val told = published(shared?.heldNumber(input.reading, settings, doses, now))
                out += told
                // followers with their own rules hear of it whatever the wearer's rules make of it (SPEC §1, §4)
                if (news && told.none { (it as AlertEffect.Mirror).event.held == true }) {
                    out += AlertEffect.Mirror(AlertEvent.held(newId(), input.reading.notAfter(now), now))
                }
                out += own(local.heldNumber(input.reading, localSettings(now), doses, now))
            }

            AlertInput.Dated -> {
                out += published(shared?.dated(settings, doses, now))
                out += own(local.dated(localSettings(now), doses, now))
            }

            is AlertInput.Remote -> {
                out += remote(input.event, now)
            }

            is AlertInput.Acknowledge -> {
                Unit // only an answer (below): nothing to evaluate
            }

            else -> {
                out += action(input, now)
            }
        }
        if (role == AlertRole.WEARER) escalate(out, input, now)
        // a follower's Mute all over by its time (the timer, or any input that comes first): the wearer's newest alert
        // still up shows at once — after the input, so a firing arriving at that moment shows once
        mirror?.let { m -> m.expire(now).forEach { out += AlertEffect.Fire(it) } }
        return rang(out, now) + schedule(now)
    }

    private fun reevaluate(now: Long): List<AlertEffect> =
        published(shared?.evaluate(settings, doses, now)) + own(local.evaluate(localSettings(now), doses, now))

    private fun mirrorsKind(kind: AlertKind) = mirror != null && kind != AlertKind.NO_DATA

    private fun action(input: AlertInput, now: Long): List<AlertEffect> {
        val s = localSettings(now)
        val m = mirror
        return when (input) {
            is AlertInput.Mute -> {
                if (input.minutes <= 0) {
                    emptyList()
                } else if (m != null && mirrorsKind(input.kind)) {
                    listOfNotNull(m.mute(input.kind, now + input.minutes * 60L)?.let { AlertEffect.Clear(it.kind, it.id) })
                } else {
                    own(local.mute(input.kind, input.minutes, s, doses, now))
                }
            }

            is AlertInput.RemindLess -> {
                if (m != null && mirrorsKind(input.kind)) {
                    emptyList<AlertEffect>().also { m.relax(input.kind, settings.actions.relaxMin) }
                } else {
                    own(local.relax(input.kind, s, doses, now))
                }
            }

            is AlertInput.RemindAsUsual -> {
                if (m != null && mirrorsKind(input.kind)) {
                    listOfNotNull(m.unrelax(input.kind, now)?.let { AlertEffect.Fire(it) })
                } else {
                    own(local.unrelax(input.kind, s, doses, now))
                }
            }

            is AlertInput.Unmute -> {
                if (m != null && mirrorsKind(input.kind)) {
                    listOfNotNull(m.unmute(input.kind, now)?.let { AlertEffect.Fire(it) })
                } else {
                    own(local.unmute(input.kind, s, doses, now))
                }
            }

            is AlertInput.MuteAll -> {
                m?.muteAll(input.until).orEmpty().map { AlertEffect.Clear(it.kind, it.id) } +
                    own(local.muteAll(input.until, s, doses, now))
            }

            AlertInput.UnmuteAll -> {
                m?.unmuteAll(now).orEmpty().map { AlertEffect.Fire(it) } + own(local.unmuteAll(s, doses, now))
            }

            else -> {
                error("not an action: $input")
            }
        }
    }

    private fun remote(e: AlertEvent, now: Long): List<AlertEffect> {
        if (!settings.on || now - e.at > AlertEvent.MAX_AGE_S || e.k == AlertKind.NO_DATA) return emptyList()
        if (mirror != null && e.state == AlertEvent.State.HELD) return emptyList() // no alert of the wearer's
        val m = mirror
        if (m == null) {
            // own rules: the wearer's alerts aren't this device's, but a held number reaches it in no other way
            if (role != AlertRole.FOLLOWER_OWN || e.held != true || e.state == AlertEvent.State.CLEAR) return emptyList()
            val number = AlertReading(e.t ?: return emptyList(), e.sgv ?: return emptyList())
            return own(local.heldNumber(number, settings, doses, now))
        }
        return when (e.state) {
            AlertEvent.State.FIRE -> {
                e.toFiring(escalated = settings.escalation.follow).let { f -> if (m.fire(f)) listOf(AlertEffect.Fire(f)) else emptyList() }
            }

            AlertEvent.State.SHOW -> {
                listOfNotNull(m.show(e.toFiring())?.let { AlertEffect.Show(it) })
            }

            AlertEvent.State.CLEAR -> {
                listOfNotNull(m.clear(e.k, e.id)?.let { AlertEffect.Clear(it.kind, it.id) })
            }

            AlertEvent.State.ANSWERED -> {
                listOfNotNull(m.answered(e.k)?.let { AlertEffect.Answered(it) })
            }

            AlertEvent.State.HELD -> {
                emptyList()
            }
        }
    }

    /**
     * The wearer's wait for an answer to a very low (SPEC §4 "No answer to a very low", #39), after each input: the
     * followers' very-low firings start or carry it, an answer on this phone ends it (`answered` when it was sent), and
     * once nobody answered for `escalation.min` minutes the very low goes out escalated (`esc`): on the repeat sent
     * now, or the newest firing sent again.
     */
    private fun escalate(out: MutableList<AlertEffect>, input: AlertInput, now: Long) {
        var esc = escalation
        val s = settings.escalation

        fun minutes() = maxOf(s.min.toLong(), (now - esc.since) / 60).toInt()
        for (i in out.indices) {
            val e = (out[i] as? AlertEffect.Mirror)?.event ?: continue
            when {
                e.state == AlertEvent.State.FIRE && e.k == AlertKind.VERY_LOW -> {
                    esc = if (esc.id == null) EscalationMemory(e.id, now) else esc.copy(id = e.id)
                    if (esc.sent && !esc.answered) out[i] = AlertEffect.Mirror(e.copy(esc = minutes()))
                }

                // the very low is over: cleared, or another level kind now
                e.k == AlertKind.VERY_LOW && e.state == AlertEvent.State.CLEAR -> {
                    esc = EscalationMemory()
                }

                e.k.isLevel && e.state == AlertEvent.State.FIRE -> {
                    esc = EscalationMemory()
                }
            }
        }
        val id = esc.id
        if (id != null && !esc.answered && answers(input, esc.since)) {
            if (esc.sent) out += AlertEffect.Mirror(AlertEvent.answered(AlertKind.VERY_LOW, id, now))
            esc = esc.copy(answered = true)
        }
        if (id != null && !esc.sent && !esc.answered && s.on && now >= esc.since + s.min * 60L) {
            val i =
                out.indexOfLast {
                    (it as? AlertEffect.Mirror)?.event?.let { e ->
                        e.state == AlertEvent.State.FIRE &&
                            e.k == AlertKind.VERY_LOW
                    } ==
                        true
                }
            if (i >= 0) {
                out[i] = AlertEffect.Mirror((out[i] as AlertEffect.Mirror).event.copy(esc = minutes()))
            } else {
                shared
                    ?.episodes()
                    ?.get(AlertGroup.LEVEL)
                    ?.shown
                    ?.takeIf { it.kind == AlertKind.VERY_LOW }
                    ?.let { f -> out += AlertEffect.Mirror(AlertEvent.fire(f).copy(at = now, esc = minutes())) }
            }
            out += AlertEffect.Escalated(minutes())
            esc = esc.copy(sent = true)
        }
        escalation = esc
    }

    /** [input] is an answer to a very low that first fired at [since], on this phone (#39). */
    private fun answers(input: AlertInput, since: Long): Boolean =
        when (input) {
            is AlertInput.Acknowledge -> input.kind.side == Side.LOW
            is AlertInput.Mute -> input.kind.side == Side.LOW
            is AlertInput.RemindLess -> input.kind.side == Side.LOW
            is AlertInput.RemindAsUsual -> input.kind.side == Side.LOW
            is AlertInput.Unmute -> input.kind.side == Side.LOW
            is AlertInput.MuteAll, AlertInput.UnmuteAll -> true
            is AlertInput.Treatments -> doses.carbs.any { it >= since }
            else -> false
        }

    /** When the escalation of the very low comes due (#39), or null. */
    private fun escalationDue(): Long? =
        escalation
            .takeIf { it.id != null && !it.sent && !it.answered && settings.escalation.on }
            ?.let { it.since + settings.escalation.min * 60L }

    private fun mirrorReading(r: AlertReading?, now: Long): List<AlertEffect> =
        mirror?.reading(r, settings, now).orEmpty().map { AlertEffect.Back(it) }

    private fun own(actions: List<RuleAction>): List<AlertEffect> =
        actions.map {
            when (it) {
                is RuleAction.Fire -> AlertEffect.Fire(it.firing)
                is RuleAction.Show -> AlertEffect.Show(it.firing)
                is RuleAction.Clear -> AlertEffect.Clear(it.kind, it.id)
                is RuleAction.Back -> AlertEffect.Back(it.side)
            }
        }

    /** The shared run's decisions as `alert` events (its Back can't happen: it has no actions of this device). */
    private fun published(actions: List<RuleAction>?): List<AlertEffect> =
        actions.orEmpty().mapNotNull {
            when (it) {
                is RuleAction.Fire -> AlertEffect.Mirror(AlertEvent.fire(it.firing))
                is RuleAction.Show -> AlertEffect.Mirror(AlertEvent.show(it.firing))
                is RuleAction.Clear -> AlertEffect.Mirror(AlertEvent.clear(it.kind, it.id, it.at, shared?.last))
                is RuleAction.Back -> null
            }
        }

    private fun schedule(now: Long) =
        AlertEffect.Schedule(
            listOfNotNull(
                local.nextCheckAt(localSettings(now), now),
                shared?.nextCheckAt(settings, now),
                mirror?.nextCheckAt(now),
                escalationDue()?.takeIf { it > now },
            ).minOrNull(),
        )
}
