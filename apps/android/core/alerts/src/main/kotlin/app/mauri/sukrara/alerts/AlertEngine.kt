// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.TrendRate
import java.security.SecureRandom
import java.time.ZoneId
import java.util.EnumMap

/** What one run of the rules decided (SPEC §1–§2). */
sealed interface RuleAction {
    /** Alert now. */
    data class Fire(val firing: Firing) : RuleAction

    /**
     * Show [firing] without sound (SPEC §1 "Showing an alert"): the episode's alert is back on screen between its
     * alerts, after a reading back in range for a moment or a change to a milder kind of its side.
     */
    data class Show(val firing: Firing) : RuleAction

    /** The notification of firing [id] goes (the condition left, a mute started, the kind changed). */
    data class Clear(val kind: AlertKind, val id: String, val at: Long) : RuleAction

    /** [side]'s Mute / Remind less ended: back by the margin (no notification; the app notes it). */
    data class Back(val side: Side, val at: Long) : RuleAction
}

/**
 * The alert rules of contracts/alerts/SPEC.md §1–§2 as a state machine: readings, doses, settings, this device's
 * actions and an explicit `now` (epoch s) in, [RuleAction]s out; no clock, no I/O. Not thread-safe: the runtime
 * calls it from one serial dispatcher. Guarded by the timeline scenarios (`AlertScenarioTest`).
 *
 * What comes in only changes what it knows; [evaluate] alone decides, and [AlertMachine] calls it once after everything that comes in.
 *
 * Three groups (level, rate, no data), each with at most one [Episode] on one side. Within an episode the first
 * match alerts at once, a more severe kind of the side at once, then every `repeatMin` from the last alert (0 = once).
 * A treatment that answers it quiets it for its window and restarts the count (at once when the window ends if it
 * still matches); the falling-high and rising-low quiets ([Trend]) only postpone. This device's *Mute* / *Remind less*
 * act on a side, outlive the episode and end at their time or once back by the margin; *Mute all* quiets everything
 * until its end.
 */
class AlertEngine(
    /** The local time zone the night window is read in (SPEC §1 "Night alerts"). */
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    /** This run is the wearer's own phone's: carbs may quiet very low here, nowhere else (#2, SPEC §2). */
    private val wearersOwn: Boolean = true,
    private val newId: () -> String = ::randomId,
) {
    /** [settings] as this run applies them at [now]: the night set inside its window, carbs and very low (#2). */
    private fun inForce(settings: AlertSettings, now: Long): AlertSettings =
        settings.at(now, zone()).let { if (it.wearersOwn == wearersOwn) it else it.copy(wearersOwn = wearersOwn) }

    private val episodes = EnumMap<AlertGroup, Episode>(AlertGroup::class.java)
    private val snoozes = EnumMap<Side, Snooze>(Side::class.java)

    var muteAllUntil: Long = 0
        private set
    var last: AlertReading? = null
        private set

    /** The readings of the last few minutes, ascending: the falling / rising quiet read their trend from them ([Trend]). */
    var recent: List<AlertReading> = emptyList()
        private set

    /**
     * When the reading source started (epoch s, 0 = none known): a sensor paired and connecting, Juggluco chosen, a
     * follow the wearer allowed. Until it delivers a reading no data counts from it (or from a newer reading), so a
     * source that never delivers a first reading still alerts (SPEC §1 "The source's start").
     */
    var sourceStart: Long = 0
        private set

    /** A reading came since the source started: no data counts from the readings alone (also an old first one). */
    private var sourceDelivered = false

    /**
     * Since the source was set up anew by hand ([sourceStarted]) no reading taken after it has come: one from before is no first
     * one, however late it comes, and that no data is over says nothing against a Mute on it.
     */
    private var sourceAnew = false

    /** The start that counts, if it is of that kind, as it was told: never moved with the clock, so told again it is known. 0 = it isn't. */
    private var anewAt = 0L

    /**
     * No data fell due while nobody could hear the source ([slept]): it is asked first (SPEC §1 "A source that must be asked").
     * null = nothing to wait for; always so on a phone that reads its own sensor.
     */
    private var asking: Asking? = null

    /** The current sensor: no `no_data` while it has ended or warms up (a running one clears). */
    var sensor: SensorWindow? = null

    /** Since when no data counts: the newer of the last reading and the source's start; null = nothing to count from. */
    fun noDataSince(): Long? = (if (sourceDelivered) last?.t ?: 0 else maxOf(last?.t ?: 0, sourceStart)).takeIf { it > 0 }

    private fun sensorSilent(now: Long) = sensor?.with(last?.t)?.silent(last?.t, now) ?: false

    private fun mustAsk(now: Long) = sensor?.with(last?.t)?.takeIf { it.mustAsk(now) }

    /**
     * Since when the source has said nothing: [noDataSince], or its word that the sensor has ended, which counts as a reading does
     * until a reading of another sensor.
     */
    private fun silentSince(now: Long): Long? = noDataSince()?.let { maxOf(it, mustAsk(now)?.saidEnded ?: 0) }

    /**
     * This device slept [seconds] until [now], or was off: nothing could be heard. No data that fell due in that time, or falls due
     * right after ([early] s), waits until the source was asked. Only a device whose source must be asked says so.
     */
    fun slept(
        seconds: Long,
        settings: AlertSettings,
        now: Long,
        early: Long = Asking.WAIT_S,
    ) {
        val still = asking
        if (still != null) {
            // not heard yet: the time awake since then counts, so waking again and again never puts it off for good
            val awake = (now - still.from - seconds).takeIf { it >= Asking.ANSWER_S } ?: 0
            asking = still.copy(from = now, awake = still.awake + awake)
            return
        }
        val s = inForce(settings, now)
        val since = silentSince(now) ?: return
        // of one that is up, its next ring
        val due = if (noDataUp(s, now)) episodes.getValue(AlertGroup.NO_DATA).next else since + noDataAfter(s)
        if (due != Long.MAX_VALUE && now >= due - early) asking = Asking(from = now, since = since)
    }

    private fun noDataAfter(s: AlertSettings) = (s.rule(AlertKind.NO_DATA).threshold * 60).toLong()

    /** No data has rung and that isn't over. */
    private fun noDataUp(
        s: AlertSettings,
        now: Long,
    ) = episodes[AlertGroup.NO_DATA]?.let { it.firedAt != null && (it.on || now - it.lastIn < hold(it, s)) } == true

    /**
     * Until when the source is waited for (null = it isn't). With the last sensor known past its end, as long as for any silence:
     * someone may well be between sensors.
     */
    private fun askedUntil(
        s: AlertSettings,
        now: Long,
    ): Long? =
        asking?.let {
            val wait = if (mustAsk(now) != null) maxOf(Asking.WAIT_S, noDataAfter(s)) else Asking.WAIT_S
            it.from + maxOf(Asking.ANSWER_S, wait - it.awake)
        }

    /** A stored reading newer than [last] (after a restart): no data counts from it. No evaluation: old news never alerts. */
    fun seed(r: AlertReading?) {
        if (r != null && last.let { it == null || r.t > it.t }) {
            last = r
            recent = Recent.keep(recent, r)
        }
    }

    fun snapshot(): AlertMemory =
        AlertMemory(
            episodes = episodes.mapValues { it.value.copy() },
            snoozes = snoozes.toMap(),
            muteAllUntil = muteAllUntil,
            last = last,
            recent = recent,
            sourceStart = sourceStart,
            sourceDelivered = sourceDelivered,
            sourceAnew = sourceAnew,
            anewAt = anewAt,
            asking = asking,
        )

    /**
     * What [restore] says of the alerts that were up. [up]: they still are, and the runtime shows them again without sound. [over]:
     * their episode is over, so their notifications go.
     */
    class Restored(
        val up: List<Firing>,
        val over: List<Firing>,
    )

    /**
     * Back to [m]. The next [evaluate] goes on from there. A level or rate alert that was up is there again as long as it would have
     * stayed with Sukrara running, however short its repeat: while its glucose can still alert (SPEC §1 "After a start of the app").
     * The other episodes over by [now] are dropped, a no data too: whether readings came and stopped again meanwhile nobody knows
     * here, and a second failure must ring. A Mute all that ended meanwhile keeps its end, as a side's Mute does: what it held back is
     * due ([due]).
     */
    fun restore(m: AlertMemory, settings: AlertSettings, now: Long): Restored {
        val s = inForce(settings, now)
        episodes.clear()
        snoozes.clear()
        snoozes.putAll(m.snoozes.filterValues { !it.isEmpty })
        muteAllUntil = m.muteAllUntil
        sourceStart = m.sourceStart
        sourceDelivered = m.sourceDelivered
        sourceAnew = m.sourceAnew
        anewAt = m.anewAt
        asking = m.asking
        recent = m.recent.sortedBy { it.t }
        seed(m.last)
        for ((g, e) in m.episodes) {
            val lasts = e.shown != null && g != AlertGroup.NO_DATA && Rules.fresh(last, now)
            if (e.kind.group == g && (lasts || now - e.lastIn < hold(e, s))) episodes[g] = e.copy()
        }
        val (up, over) = m.episodes.entries.partition { it.key in episodes }
        return Restored(up.mapNotNull { it.value.shown }, over.mapNotNull { it.value.shown })
    }

    // region this device's actions (SPEC §2 "Notification actions", "States and exits")

    /** *Mute…* [kind]'s side for [min] minutes (on a muted side: Change). */
    fun mute(kind: AlertKind, min: Int, now: Long) {
        if (min <= 0) return
        snoozes[kind.side] = (snoozes[kind.side] ?: Snooze()).copy(until = now + min * 60L, backSince = 0)
    }

    /** *Remind less* on [kind]'s side: repeats every `relaxMin` at least. */
    fun relax(kind: AlertKind, s: AlertSettings) {
        snoozes[kind.side] = (snoozes[kind.side] ?: Snooze()).copy(relaxMin = s.actions.relaxMin, backSince = 0)
    }

    /**
     * *Unmute* / *Alert me anyway*: the side's Mute ends and what quiets its episode now (treatments so far, the
     * falling mute) is lifted for the rest of the episode; still matching → alerts at once. Nothing quiet → nothing.
     */
    fun unmute(kind: AlertKind, settings: AlertSettings, d: Doses, now: Long) {
        val s = inForce(settings, now)
        val side = kind.side
        val sn = snoozes[side]
        val muted = sn != null && sn.until > now
        val e = episodes[kind.group]?.takeIf { it.side == side }
        val quiet = e != null && (e.quiet != null || Rules.coveringDose(e.kind, s, d, now, e.lifted) != null)
        if (!muted && !quiet) return
        if (sn != null) putSnooze(side, sn.copy(until = 0))
        e?.let {
            it.lifted = now
            it.liftPending = true
        }
    }

    /** *Remind as usual*: the kind's own interval again (a repeat already due alerts at once). */
    fun unrelax(kind: AlertKind) {
        snoozes[kind.side]?.takeIf { it.relaxMin > 0 }?.let { putSnooze(kind.side, it.copy(relaxMin = 0)) }
    }

    /** *Mute all* until [until] ([Rules.NEVER] = until turned back on; a later call changes it). */
    fun muteAll(until: Long, now: Long) {
        if (until > now) muteAllUntil = until
    }

    /**
     * *Unmute* (Mute all): whatever matches and isn't muted otherwise alerts at once, however recent its last alert
     * (every episode was quiet under Mute all, as when it ends at its time).
     */
    fun unmuteAll(now: Long) {
        if (muteAllUntil <= now) return
        muteAllUntil = 0
        episodes.values.forEach { it.liftPending = true }
    }

    // endregion

    /** Mute all's end at [now] (0 = off, [Rules.NEVER] = until turned back on). */
    fun allMuted(now: Long): Long = muteAllUntil.takeIf { it > now } ?: 0

    /** This device's actions in force per side (ended mutes as 0). */
    fun snoozes(now: Long): Map<Side, Snooze> =
        snoozes
            .filterValues { it.until > now || it.relaxMin > 0 }
            .mapValues { (_, sn) -> sn.copy(until = sn.until.takeIf { it > now } ?: 0) }

    fun relaxed(kind: AlertKind): Boolean = (snoozes[kind.side]?.relaxMin ?: 0) > 0

    /** The open episodes (a read-only copy, for [AlertUiState]). */
    fun episodes(): Map<AlertGroup, Episode> = episodes.mapValues { it.value.copy() }

    /**
     * A new reading (an older one than [last] only fills the trend's window). [last] sent again with another value
     * (a corrected one: MiniMed's value from before, then the new one, at one time) is judged at once unless it would
     * alert less ([milder]: the next reading clears it); the episodes, their repeats and the Mutes go on. A reading dated after [now] (a sensor or phone clock ahead) counts as
     * taken now: otherwise it would hide every reading until the clock caught up. [delivered]: [AlertInput.Reading.delivered].
     */
    fun reading(
        r: AlertReading,
        s: AlertSettings,
        now: Long,
        delivered: Boolean = true,
    ) {
        val at = r.notAfter(now)
        // an older one (a late or backfilled reading) still fills the trend's window
        recent = Recent.keep(recent, at)
        val was = last
        if (was != null && was.t == at.t && was.mgdl != at.mgdl && !milder(at, was, inForce(s, now), now)) last = at else seed(at)
        // set up anew it may hand over what it had from before that (a sensor's last values): no first reading of it
        if (delivered && (!sourceAnew || at.t >= sourceStart)) {
            sourceDelivered = true
            sourceAnew = false
        }
    }

    /** [r] would alert less than [was], taken at the same time: no level kind, or a milder one of the same side. */
    private fun milder(r: AlertReading, was: AlertReading, s: AlertSettings, now: Long): Boolean {
        val had = Rules.levelOf(was, s, now) ?: return false
        val has = Rules.levelOf(r, s, now) ?: return true
        return has.side == had.side && has.severity < had.severity
    }

    /**
     * The reading source started at [at] (null = none any more; the start already known changes nothing). [anew]: the person set it up
     * again then, for the same glucose (its sensor was scanned): a no data from before it is over with its rhythm, and the next
     * counts from it. Every Mute and every other alert stay (SPEC §1 "The same source started anew by hand").
     */
    fun sourceStarted(at: Long?, anew: Boolean = false) {
        val start = at ?: 0
        // a scan is told again after every restart, by the clock of then: [sourceStart] moved if the clock was set back since
        if (start == (if (anew) anewAt else sourceStart)) return
        sourceStart = start
        sourceDelivered = false
        sourceAnew = anew
        anewAt = if (anew) start else 0
        if (!anew) return
        asking = null
        // over at once, not after its hold time: its next ring would come in the rhythm of before
        episodes[AlertGroup.NO_DATA]?.lastIn = 0
    }

    /**
     * The clock was set back by [delta] seconds: every time this engine keeps moves back with it, so a repeat, a
     * window, a Mute or Mute all stays as far away as it was, the last reading keeps its age, and nothing goes quiet
     * for the length of the jump (a forward jump needs nothing: what came due alerts at once).
     */
    fun shiftBack(delta: Long) {
        episodes.values.forEach { it.shiftBack(delta) }
        snoozes.replaceAll { _, sn -> sn.copy(until = sn.until.shiftedBack(delta), backSince = sn.backSince.shiftedBack(delta)) }
        muteAllUntil = muteAllUntil.shiftedBack(delta)
        last = last?.let { it.copy(t = it.t - delta) }
        recent = recent.map { it.copy(t = it.t - delta) }
        sourceStart = sourceStart.shiftedBack(delta)
        asking = asking?.let { it.copy(from = it.from - delta, since = it.since - delta) }
        sensor = sensor?.let { it.copy(saidAt = it.saidAt?.shiftedBack(delta)) }
    }

    /** The clock was put forward by [delta] s, and the doses with it: what is compared with their times goes too. */
    fun dosesForward(delta: Long) {
        episodes.values.forEach {
            it.start += delta
            it.lifted = it.lifted.shiftedBack(-delta)
        }
    }

    /**
     * Re-check everything against the newest reading at [now]: no data, repeats, windows ending, the margin. [settings]'s
     * night set applies inside its window. Once more at the same time changes nothing.
     */
    fun evaluate(settings: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        val s = inForce(settings, now)
        val out = mutableListOf<RuleAction>()
        if (!s.on) {
            episodes.values.forEach { e -> e.shown?.let { out += RuleAction.Clear(it.kind, it.id, now) } }
            episodes.clear()
            return out
        }
        val r = last
        val fresh = Rules.fresh(r, now)
        val noDataRule = s.rule(AlertKind.NO_DATA)
        val since = silentSince(now)
        val silent = since != null && now - since >= noDataRule.threshold * 60
        // it answered: the next time nobody can hear it starts anew
        if (!silent && since != null && asking.let { it != null && since > it.since }) asking = null
        val waits = askedUntil(s, now).let { it != null && now < it }
        // one that is up stays up; only its next ring waits ([step])
        val noData = noDataRule.on && silent && !sensorSilent(now) && (!waits || noDataUp(s, now))
        // once no data holds, the last reading is no longer now: the level and rate alerts go (no data's own alert
        // says the last value and its time; SPEC §1 "Showing an alert"), and a source set up anew doesn't bring them back. One that
        // it hadn't taken the place of by then goes on until it does
        val past = noData || (sourceAnew && noDataRule.on && r != null && sourceStart - r.t >= noDataAfter(s))
        val level = if (past) null else Rules.levelOf(r, s, now)
        val rateKind = if (past) null else Rules.rateOf(r, s, now)
        for (side in snoozes.keys.toList()) {
            val sn = snoozes.getValue(side)
            if (sn.until in 1..now) {
                // the Mute's time is over: an alert of its side from before it comes at once (SPEC §2), also when the
                // repeat is later (`due` can't read the end once it is cleared)
                episodes.values.forEach { e -> if (e.side == side && (e.firedAt ?: Long.MAX_VALUE) < sn.until) e.liftPending = true }
                putSnooze(side, sn.copy(until = 0))
            }
            val cur = snoozes[side] ?: continue
            // nothing new to judge the margin by; and that no data is over by a scan ([sourceAnew]) is no sign that readings are back
            if (!fresh && side != Side.NO_DATA) continue
            val back =
                when (side) {
                    Side.LOW, Side.HIGH -> r != null && Rules.backBy(side, r, s) == true
                    Side.NO_DATA -> if (sourceAnew && !noData) continue else !noData
                    else -> if (r?.held == null) continue else rateKind?.side != side // not held: can't tell
                }
            if (!back) {
                snoozes[side] = cur.copy(backSince = 0)
                continue
            }
            val since = cur.backSince.takeIf { it > 0 } ?: now
            if (now - since >= s.actions.backMin * 60L) {
                snoozes.remove(side)
                out += RuleAction.Back(side, now)
            } else {
                snoozes[side] = cur.copy(backSince = since)
            }
        }
        // back over the threshold but not yet by the margin: the level episode holds (SPEC §1 #37)
        val holding = level == null && !noData && episodes[AlertGroup.LEVEL]?.let { Rules.outOfRange(it.side, r, s, now) } == true
        step(AlertGroup.LEVEL, level, s, d, now, out, holding)
        // a fresh reading without a held trend is no sign the fast change stopped: the rate episode stays (its repeat
        // due, its hold not running down, a Mute holds). One without any trend (a LO / HI) also takes its notification
        // away: at a LO the very low is the message, a "falling 3 mg/dL/min" left up beside it misleads (#127, SPEC §1)
        when {
            !fresh || past || r?.held != null -> step(AlertGroup.RATE, rateKind, s, d, now, out)
            r?.rate == null -> episodes[AlertGroup.RATE]?.let { hide(it, now, out) }
            else -> Unit // a trend not held for 5 min yet (after a gap or a LO / HI): nothing changes
        }
        step(AlertGroup.NO_DATA, if (noData) AlertKind.NO_DATA else null, s, d, now, out)
        return out
    }

    /**
     * When a timer check is next useful (no-data deadline, a repeat, a window or mute ending, the margin), or null. Only after
     * [evaluate] at [now]: what is due by then is left out.
     */
    fun nextCheckAt(settings: AlertSettings, now: Long): Long? {
        if (!settings.on) return null
        val s = inForce(settings, now)
        val c = mutableListOf<Long>()
        settings.night.nextSwitch(now, zone())?.let { c += it } // the rules switch: what matches changes
        val r = last
        val nd = s.rule(AlertKind.NO_DATA)
        val since = silentSince(now)
        val asked = askedUntil(s, now)
        if (since != null && nd.on && episodes[AlertGroup.NO_DATA]?.on != true) c += maxOf(since + noDataAfter(s), asked ?: 0)
        // the time awake is counted as it goes: it can end (a sleep, a crash) without a word
        if (asked != null && asked > now) c += now + Asking.ANSWER_S
        if (r != null) c += r.t + Rules.FRESH_S + 1 // level/rate alerts end when the reading goes stale
        sensor?.let { if (it.warming(r?.t, now)) c += it.warmupEndEpoch + SensorWindow.WARMUP_GRACE_S }
        for (e in episodes.values) if (e.on && e.next != Long.MAX_VALUE) c += e.next
        // a trend quiet ends once the newest reading is too old for a trend: a held alert comes then without readings
        if (episodes.values.any { it.on && it.quiet.let { q -> q == EpisodeQuiet.FALLING || q == EpisodeQuiet.RISING } }) {
            recent.lastOrNull()?.let { c += it.t + TrendRate.CLEAR_MAX_AGE_S + 1 }
        }
        for (sn in snoozes.values) {
            if (sn.until > now) c += sn.until
            if (sn.backSince > 0) c += sn.backSince + s.actions.backMin * 60L
        }
        if (muteAllUntil in (now + 1) until Rules.NEVER) c += muteAllUntil
        return c.filter { it > now }.minOrNull()
    }

    private fun putSnooze(side: Side, sn: Snooze) {
        if (sn.isEmpty) snoozes.remove(side) else snoozes[side] = sn
    }

    private fun muteEnd(side: Side, now: Long): Long = snoozes[side]?.until?.takeIf { it > now } ?: 0

    private fun hold(e: Episode, s: AlertSettings) = maxOf(s.rule(e.kind).repeatMin, Rules.MIN_HOLD_MIN) * 60L

    private fun hide(e: Episode, now: Long, out: MutableList<RuleAction>) {
        e.shown?.let { out += RuleAction.Clear(it.kind, it.id, now) }
        e.shown = null
    }

    private fun step(
        group: AlertGroup,
        want: AlertKind?,
        s: AlertSettings,
        d: Doses,
        now: Long,
        out: MutableList<RuleAction>,
        holding: Boolean = false,
    ) {
        var e = episodes[group]
        if (want == null) {
            if (e == null) return
            hide(e, now, out)
            e.on = false
            e.quiet = null
            if (holding) {
                // between the threshold and the margin: nothing alerts, but the episode holds and a wait keeps counting
                e.lastIn = now
                return
            }
            e.outSince = 0
            if (now - e.lastIn >= hold(e, s)) episodes.remove(group)
            return
        }
        if (e != null && (e.side != want.side || (!e.on && now - e.lastIn >= hold(e, s)))) {
            hide(e, now, out)
            e = null
        }
        val ep = e ?: Episode(want.side, now, want).also { episodes[group] = it }
        if (ep.outSince == 0L) ep.outSince = now // out of range again: a waiting first alert counts from here
        ep.on = true
        ep.lastIn = now
        ep.kind = want
        if (ep.shown.let { it != null && it.kind != want }) hide(ep, now, out)

        val cover = Rules.coveringDose(want, s, d, now, ep.lifted)
        val treatmentQuiet =
            when {
                cover != null -> EpisodeQuiet.TREATMENT
                ep.lifted == 0L && Rules.fallingBackIntoRange(want, recent, s, now) -> EpisodeQuiet.FALLING
                ep.lifted == 0L && risingHolds(ep, want, s, now) -> EpisodeQuiet.RISING
                else -> null
            }
        if (treatmentQuiet != null) {
            hide(ep, now, out)
            ep.quiet = treatmentQuiet
            ep.quietUntil = if (cover != null) cover + s.quietSeconds(s.mutedBy(want)!!) else 0
            ep.next = ep.quietUntil
            return
        }
        val all = allMuted(now)
        val userQuietUntil = maxOf(muteEnd(ep.side, now), all)
        if (userQuietUntil > 0) {
            hide(ep, now, out)
            ep.quiet = if (userQuietUntil == all) EpisodeQuiet.ALL else EpisodeQuiet.NOTIFICATION
            ep.quietUntil = userQuietUntil
            ep.next = userQuietUntil
            return
        }
        ep.quiet = null
        ep.quietUntil = 0
        // the episode's first alert waits until the side has been out of range long enough (never very low, #37)
        val waitUntil = ep.outSince + s.persistence.waitMin(want, last) * 60L
        if (ep.firedAt == null && now < waitUntil) {
            ep.next = waitUntil
            return
        }
        ep.next = due(ep, want, s, d, now)
        if (group == AlertGroup.NO_DATA) askedUntil(s, now)?.let { ep.next = maxOf(ep.next, it) }
        if (now < ep.next) {
            // between its alerts the episode's alert stays on screen: after a reading back in range for a moment or a
            // change to a milder kind it is shown again at once, without sound (its sound waits for the repeat)
            if (ep.shown == null && ep.firedAt != null) {
                val f = Firing(want, newId(), ep.n, last, s.rule(want).threshold, now, treated(ep, want, s, d, now))
                ep.shown = f
                out += RuleAction.Show(f)
            }
            return
        }
        ep.n++
        ep.firedAt = now
        ep.firedKind = want
        ep.liftPending = false
        val firing = Firing(want, newId(), ep.n, last, s.rule(want).threshold, now, treated(ep, want, s, d, now))
        ep.shown = firing
        ep.next = due(ep, want, s, d, now)
        out += RuleAction.Fire(firing)
    }

    /**
     * The rise back into range holds [want] in [e] (SPEC §2 `muteRisingLow`, #193): any low alert; a very low only once a
     * very low has alerted in the episode (never its first alert, nor the escalation from low to very low), and not by the
     * reading it is up with, until its repeat is due: another look at that one would take its first alert away as it rings (#394).
     */
    private fun risingHolds(e: Episode, want: AlertKind, s: AlertSettings, now: Long): Boolean {
        val justRang = e.shown?.reading?.t == last?.t && now < e.next
        val alerted = e.firedAt != null && e.firedKind == AlertKind.VERY_LOW && !justRang
        return (want != AlertKind.VERY_LOW || alerted) && Rules.risingBackIntoRange(want, recent, s, now)
    }

    /** When [e] alerts next for [k] (see the class comment). */
    private fun due(e: Episode, k: AlertKind, s: AlertSettings, d: Doses, now: Long): Long {
        val fired = e.firedAt ?: return e.start
        if (k.side == e.firedKind.side && k.severity > e.firedKind.severity) return now
        if (e.liftPending) return now // an Unmute / Alert me anyway since the last alert: at once
        val by = s.mutedBy(k)
        val dose = by?.let { d.of(it).filter { t -> t in fired..now && t > e.lifted }.maxOrNull() }
        // a treatment, the side's Mute or Mute all after the last alert: at once when its window ends
        val ends =
            listOfNotNull(
                if (dose != null && by != null) dose + s.quietSeconds(by) else null,
                snoozes[e.side]?.until?.takeIf { it > fired },
                muteAllUntil.takeIf { it > fired && it != Rules.NEVER },
            )
        if (ends.isNotEmpty()) return maxOf(ends.max(), fired + 1)
        val base = s.rule(k).repeatMin
        val relax = snoozes[e.side]?.relaxMin ?: 0
        val repeatS = (if (relax > 0 && base > 0) maxOf(base, relax) else base) * 60L
        return if (repeatS > 0) fired + repeatS else Long.MAX_VALUE
    }

    /** Entries of the treatment answering level [k] logged in the episode or within its window before: 0, 1, 2. */
    private fun treated(e: Episode, k: AlertKind, s: AlertSettings, d: Doses, now: Long): Int {
        if (!k.isLevel) return 0
        val tk = k.answeredBy ?: return 0
        val from = e.start - s.quietSeconds(tk)
        return d.of(tk).count { it in from..now }.coerceAtMost(2)
    }

    companion object {
        private val rng = SecureRandom()

        /** A random firing id (16 hex), SPEC §4 `id`. */
        fun randomId(): String = ByteArray(8).also(rng::nextBytes).joinToString("") { "%02x".format(it) }
    }
}
