// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import app.mauri.sukrara.core.model.SensorPhase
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

    /** The current sensor: no `no_data` while it has ended or warms up (a running one clears). */
    var sensor: SensorWindow? = null

    /** What the source last said of a number it still shows; null = nothing. */
    private var same: SameNumberMemory? = null

    /**
     * The number the source still shows, as it said last (SPEC §1 "The same number", "A low that lasts"); null = none, also
     * once a newer reading came (the last one again, after a restart, ends nothing).
     */
    val sameNumber: SameNumberMemory?
        get() =
            same?.takeIf {
                if (it.shown == ShownNumber.HELD) (last?.t ?: 0) <= it.t else it.t == last?.t && it.mgdl == last?.mgdl
            }

    /** Until when that number can be a steady glucose, so that no data waits; 0 = it can't. */
    val sameNumberUntil: Long
        get() = sameNumber?.takeIf { it.shown == ShownNumber.STEADY }?.until ?: 0

    /**
     * The numbers of the last 15 min whose age the source can't tell (SPEC §1 "A number of unknown age"): judged for a low
     * alone, never readings, until a reading newer than the number itself comes ([heldLow]).
     */
    var held: List<AlertReading> = emptyList()
        private set

    fun sameNumber(until: Long, shown: ShownNumber, s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        same = repeated(until, shown)
        return evaluate(s, d, now)
    }

    /** [shown] = which number it is: the last reading's, or the newest one of unknown age. */
    private fun repeated(until: Long, shown: ShownNumber = ShownNumber.STEADY): SameNumberMemory? =
        (if (shown == ShownNumber.HELD) held.maxByOrNull { it.t } else last)
            ?.takeIf { until > 0 }
            ?.let { SameNumberMemory(until, it.t, it.mgdl, shown) }

    /** [r]: at the time of the post (the source's, never this phone's idea of when it saw it). */
    fun heldNumber(r: AlertReading, s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        val h = r.notAfter(now).copy(rate = null, held = null, band = null)
        if (h !in held) held = held.filter { Rules.fresh(it, now) } + h
        // it shows this one now, no longer the one before
        if (same.let { it != null && it.t < h.t }) same = null
        return evaluate(s, d, now)
    }

    /** The held number [r] was given before. */
    fun knows(r: AlertReading, now: Long): Boolean = r.notAfter(now).let { n -> held.any { it.t == n.t && it.mgdl == n.mgdl } }

    /** Another source, one that dates its glucose: no number repeats and none is held any more. */
    fun dated(s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        same = null
        held = emptyList()
        return evaluate(s, d, now)
    }

    /**
     * The held low the level rules judge instead of the last reading: the lowest one still fresh; null = none, or the last
     * reading is fresh and as low (a held number never makes its alert milder).
     */
    private fun heldLow(s: AlertSettings, now: Long): AlertReading? =
        held
            .filter { (last?.t ?: 0) <= it.t && Rules.levelOf(it, s, now)?.isLowSide == true }
            .minByOrNull { it.mgdl }
            ?.takeUnless { h -> last.let { it != null && Rules.fresh(it, now) && it.mgdl <= h.mgdl } }

    /**
     * The low the source still shows though it is as old as a reading may be (SPEC §1 "A low that lasts"): its alert goes on;
     * null = none. Nothing newer is known then: a newer reading or held number ends what the source said of it.
     */
    private fun lastingLow(s: AlertSettings, now: Long): AlertReading? {
        val m = sameNumber?.takeIf { now < it.until && now - it.t >= Rules.FRESH_S } ?: return null
        val r = last?.takeIf { m.shown != ShownNumber.HELD } ?: AlertReading(m.t, m.mgdl)
        return r.takeIf { Rules.kindOf(it, s)?.isLowSide == true }
    }

    /**
     * The low the rules judge now that isn't a reading of now, whether its alert is up or quiet (muted, carbs), and whether it is
     * [lastingLow]'s; null = none.
     */
    fun doubtedLow(settings: AlertSettings, now: Long): Pair<AlertReading, Boolean>? {
        val s = inForce(settings, now)
        return lastingLow(s, now)?.let { it to true } ?: heldLow(s, now)?.let { it to false }
    }

    /** The last reading's time once its sensor's end was said, 0 = it wasn't: [shownUntil] counts no more for it. */
    private var endSaid = 0L

    /**
     * What the sensor is doing, as this device says it: once it has *ended* with the last reading as its newest, only a newer one takes
     * that back, never the word that its number shows (again). Told before each word, so an end is never missed between two.
     */
    fun sensorIs(phase: SensorPhase?) {
        when (phase) {
            SensorPhase.ENDED -> endSaid = last?.t ?: 0
            SensorPhase.ACTIVE, SensorPhase.WARMING -> endSaid = 0
            SensorPhase.PAST_END, null -> Unit
        }
    }

    /**
     * Until when (epoch s) *Sensor ended* waits because the source still shows the last reading's number (SPEC §10 "While the app still
     * shows the number"), as no data waits before the end: for as long as the source is believed, and no longer after the reading than
     * no data; null = nothing waits, also once the end was said ([sensorIs]). A low that lasts waits as long: its own alert rings. Never a
     * reading, and nothing here judges by it.
     */
    fun shownUntil(settings: AlertSettings, now: Long): Long? {
        val m = sameNumber?.takeIf { it.shown != ShownNumber.HELD } ?: return null
        val r = last?.takeIf { it.t != endSaid } ?: return null
        val s = inForce(settings, now)
        val low = Rules.kindOf(r, s)?.isLowSide == true
        val steady = m.shown == ShownNumber.STEADY
        val wait =
            when {
                s.waitForSameNumber && (low || (steady && Rules.canStaySame(r, s))) -> Rules.sameNumberRings(0.0)
                steady -> Rules.FRESH_S + Rules.SAME_NUMBER_GRACE_S
                else -> return null
            }
        return minOf(m.until, r.t + wait)
    }

    /** No data only says so without sound for now: the same number may be a steady glucose. [wait] (s) = since the last reading. */
    private fun waits(wait: Long, min: Double, s: AlertSettings): Boolean =
        s.waitForSameNumber && wait < Rules.sameNumberRings(min) && episodes[AlertGroup.NO_DATA]?.firedAt == null &&
            last?.let { Rules.canStaySame(it, s) } == true

    /** Since when no data counts: the newer of the last reading and the source's start; null = nothing to count from. */
    fun noDataSince(): Long? = (if (sourceDelivered) last?.t ?: 0 else maxOf(last?.t ?: 0, sourceStart)).takeIf { it > 0 }

    private fun sensorSilent(now: Long) = sensor?.with(last?.t)?.silent(last?.t, now) ?: false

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
            sameNumber = same,
            held = held,
            endSaid = endSaid,
        )

    /**
     * Back to [m] (episodes over by [now] dropped, an expired Mute all off). Returns the firings whose notification was
     * up: the runtime shows them again without sound. The next [evaluate] goes on from there.
     */
    fun restore(m: AlertMemory, settings: AlertSettings, now: Long): List<Firing> {
        val s = inForce(settings, now)
        episodes.clear()
        snoozes.clear()
        snoozes.putAll(m.snoozes.filterValues { !it.isEmpty })
        muteAllUntil = m.muteAllUntil.takeIf { it > now } ?: 0
        sourceStart = m.sourceStart
        sourceDelivered = m.sourceDelivered
        same = m.sameNumber
        held = m.held
        endSaid = m.endSaid
        recent = m.recent.sortedBy { it.t }
        seed(m.last)
        for ((g, e) in m.episodes) if (e.kind.group == g && now - e.lastIn < hold(e, s)) episodes[g] = e.copy()
        return episodes.values.mapNotNull { it.shown }
    }

    // region this device's actions (SPEC §2 "Notification actions", "States and exits")

    /** *Mute…* [kind]'s side for [min] minutes (on a muted side: Change). */
    fun mute(kind: AlertKind, min: Int, s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        if (min <= 0) return emptyList()
        snoozes[kind.side] = (snoozes[kind.side] ?: Snooze()).copy(until = now + min * 60L, backSince = 0)
        return evaluate(s, d, now)
    }

    /** *Remind less* on [kind]'s side: repeats every `relaxMin` at least. */
    fun relax(kind: AlertKind, s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        snoozes[kind.side] = (snoozes[kind.side] ?: Snooze()).copy(relaxMin = s.actions.relaxMin, backSince = 0)
        return evaluate(s, d, now)
    }

    /**
     * *Unmute* / *Alert me anyway*: the side's Mute ends and what quiets its episode now (treatments so far, the
     * falling mute) is lifted for the rest of the episode; still matching → alerts at once. Nothing quiet → nothing.
     */
    fun unmute(kind: AlertKind, settings: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        val s = inForce(settings, now)
        val side = kind.side
        val sn = snoozes[side]
        val muted = sn != null && sn.until > now
        val e = episodes[kind.group]?.takeIf { it.side == side }
        val quiet = e != null && (e.quiet != null || Rules.coveringDose(e.kind, s, d, now, e.lifted) != null)
        if (!muted && !quiet) return emptyList()
        if (sn != null) putSnooze(side, sn.copy(until = 0))
        e?.let {
            it.lifted = now
            it.liftPending = true
        }
        return evaluate(s, d, now)
    }

    /** *Remind as usual*: the kind's own interval again (a repeat already due alerts at once). */
    fun unrelax(kind: AlertKind, s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        val sn = snoozes[kind.side]?.takeIf { it.relaxMin > 0 } ?: return emptyList()
        putSnooze(kind.side, sn.copy(relaxMin = 0))
        return evaluate(s, d, now)
    }

    /** *Mute all* until [until] ([Rules.NEVER] = until turned back on; a later call changes it). */
    fun muteAll(until: Long, s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        if (until <= now) return emptyList()
        muteAllUntil = until
        return evaluate(s, d, now)
    }

    /**
     * *Unmute* (Mute all): whatever matches and isn't muted otherwise alerts at once, however recent its last alert
     * (every episode was quiet under Mute all, as when it ends at its time).
     */
    fun unmuteAll(s: AlertSettings, d: Doses, now: Long): List<RuleAction> {
        if (muteAllUntil <= now) return emptyList()
        muteAllUntil = 0
        episodes.values.forEach { it.liftPending = true }
        return evaluate(s, d, now)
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
     * A new reading (an older one than [last] only re-evaluates), then [evaluate]. [last] sent again with another value
     * (a corrected one: MiniMed's value from before, then the new one, at one time) is judged at once unless it would
     * alert less ([milder]: the next reading clears it); the episodes, their repeats and the Mutes go on. A reading dated after [now] (a sensor or phone clock ahead) counts as
     * taken now: otherwise it would hide every reading until the clock caught up. [delivered], [sameUntil]: [AlertInput.Reading].
     */
    fun reading(
        r: AlertReading,
        s: AlertSettings,
        d: Doses,
        now: Long,
        delivered: Boolean = true,
        sameUntil: Long = 0,
    ): List<RuleAction> {
        val at = r.notAfter(now)
        // an older one (a late or backfilled reading) still fills the trend's window
        recent = Recent.keep(recent, at)
        val was = last
        if (was != null && was.t == at.t && was.mgdl != at.mgdl && !milder(at, was, inForce(s, now), now)) last = at else seed(at)
        if (delivered) sourceDelivered = true
        if (sameUntil > 0 && last?.t == at.t) same = repeated(sameUntil)
        return evaluate(s, d, now)
    }

    /** [r] would alert less than [was], taken at the same time: no level kind, or a milder one of the same side. */
    private fun milder(r: AlertReading, was: AlertReading, s: AlertSettings, now: Long): Boolean {
        val had = Rules.levelOf(was, s, now) ?: return false
        val has = Rules.levelOf(r, s, now) ?: return true
        return has.side == had.side && has.severity < had.severity
    }

    /** The reading source started at [at] (null = none any more; the start already known changes nothing), then [evaluate]. */
    fun sourceStarted(
        at: Long?,
        s: AlertSettings,
        d: Doses,
        now: Long,
        sameUntil: Long = 0,
    ): List<RuleAction> {
        if ((at ?: 0) != sourceStart) {
            sourceStart = at ?: 0
            sourceDelivered = false
            same = repeated(sameUntil)
            held = emptyList()
        }
        return evaluate(s, d, now)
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
        same = same?.let { it.copy(until = it.until.shiftedBack(delta), t = it.t - delta) }
        held = held.map { it.copy(t = it.t - delta) }
        endSaid = endSaid.shiftedBack(delta)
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
     * night set applies inside its window.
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
        val since = noDataSince()
        // the same number (SPEC §1): a minute for the next reading to arrive, and no sound yet. Without it: as ever
        val repeats = now < sameNumberUntil
        val grace = if (repeats && episodes[AlertGroup.NO_DATA]?.on != true) Rules.SAME_NUMBER_GRACE_S else 0
        val due =
            since != null && noDataRule.on && !sensorSilent(now) &&
                now - since >= noDataRule.threshold * 60 + grace
        val waiting = due && repeats && waits(now - since, noDataRule.threshold, s)
        val noData = due && !waiting
        // a low the source still shows, however old; else a number of unknown age that is one
        val lasting = lastingLow(s, now)
        val unsure = lasting ?: heldLow(s, now)
        val doubt =
            Doubt(unsure = if (lasting != null) sameNumber?.shown == ShownNumber.HELD else unsure != null, still = lasting != null)
        // once no data holds, the last reading is no longer now: the level and rate alerts go (no data's own alert
        // says the last value and its time; SPEC §1 "Showing an alert")
        val level =
            if (unsure != null) {
                Rules.kindOf(unsure, s)
            } else if (noData) {
                null
            } else {
                Rules.levelOf(r, s, now)
            }
        val rateKind = if (noData) null else Rules.rateOf(r, s, now)
        for (side in snoozes.keys.toList()) {
            val sn = snoozes.getValue(side)
            if (sn.until in 1..now) {
                // the Mute's time is over: an alert of its side from before it comes at once (SPEC §2), also when the
                // repeat is later (`due` can't read the end once it is cleared)
                episodes.values.forEach { e -> if (e.side == side && (e.firedAt ?: Long.MAX_VALUE) < sn.until) e.liftPending = true }
                putSnooze(side, sn.copy(until = 0))
            }
            val cur = snoozes[side] ?: continue
            if (!fresh && side != Side.NO_DATA) continue // nothing new to judge the margin by
            val back =
                when (side) {
                    Side.LOW, Side.HIGH -> !(side == Side.LOW && unsure != null) && r != null && Rules.backBy(side, r, s) == true
                    Side.NO_DATA -> !due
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
        step(AlertGroup.LEVEL, level, s, d, now, out, holding, number = unsure, doubt = doubt)
        // a fresh reading without a held trend is no sign the fast change stopped: the rate episode stays (its repeat
        // due, its hold not running down, a Mute holds). One without any trend (a LO / HI) also takes its notification
        // away: at a LO the very low is the message, a "falling 3 mg/dL/min" left up beside it misleads (#127, SPEC §1)
        when {
            !fresh || noData || r?.held != null -> step(AlertGroup.RATE, rateKind, s, d, now, out)
            r?.rate == null -> episodes[AlertGroup.RATE]?.let { hide(it, now, out) }
            else -> Unit // a trend not held for 5 min yet (after a gap or a LO / HI): nothing changes
        }
        step(AlertGroup.NO_DATA, if (due) AlertKind.NO_DATA else null, s, d, now, out, waiting = waiting)
        return out
    }

    /** When a timer check is next useful (no-data deadline, a repeat, a window or mute ending, the margin), or null. */
    fun nextCheckAt(settings: AlertSettings, now: Long): Long? {
        if (!settings.on) return null
        val s = inForce(settings, now)
        val c = mutableListOf<Long>()
        settings.night.nextSwitch(now, zone())?.let { c += it } // the rules switch: what matches changes
        val r = last
        val nd = s.rule(AlertKind.NO_DATA)
        val since = noDataSince()
        if (since != null && nd.on && episodes[AlertGroup.NO_DATA]?.on != true) c += since + (nd.threshold * 60).toLong()
        if (since != null && nd.on && sameNumberUntil > now) {
            c += since + (nd.threshold * 60).toLong() + Rules.SAME_NUMBER_GRACE_S
            c += since + Rules.sameNumberRings(nd.threshold)
            c += sameNumberUntil
        }
        for (h in held) c += h.t + Rules.FRESH_S + 1
        sameNumber?.takeIf { it.until > now }?.let {
            // a low it still shows is said as an old number from then on, and goes when the source isn't believed any more
            c += it.t + Rules.FRESH_S
            c += it.until
        }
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
        /** The number judged instead of the last reading (SPEC §1), and what isn't known of it. */
        number: AlertReading? = null,
        doubt: Doubt = Doubt(),
        waiting: Boolean = false,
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

                // its trend isn't known
                number != null -> null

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
        val waitUntil = ep.outSince + s.persistence.waitMin(want, number ?: last) * 60L
        if (ep.firedAt == null && now < waitUntil) {
            ep.next = waitUntil
            return
        }
        if (waiting) {
            // said once without sound; it rings when the wait ends (its first alert)
            ep.next = Long.MAX_VALUE
            if (ep.shown == null) {
                val f = Firing(want, newId(), 0, last, s.rule(want).threshold, now, waiting = true)
                ep.shown = f
                out += RuleAction.Show(f)
            }
            return
        }
        ep.next = due(ep, want, s, d, now)
        if (now < ep.next) {
            // between its alerts the episode's alert stays on screen: after a reading back in range for a moment or a
            // change to a milder kind it is shown again at once, without sound (its sound waits for the repeat), and
            // so it is when its number turns too old to be said as now's, or a new one comes after such a one
            val otherWords = ep.shown.let { it != null && it.still != doubt.still }
            if ((ep.shown == null && ep.firedAt != null) || otherWords) {
                val f = firing(ep, want, number, doubt, s, d, now)
                ep.shown = f
                out += RuleAction.Show(f)
            }
            return
        }
        ep.n++
        ep.firedAt = now
        ep.firedKind = want
        ep.liftPending = false
        val firing = firing(ep, want, number, doubt, s, d, now)
        ep.shown = firing
        ep.next = due(ep, want, s, d, now)
        out += RuleAction.Fire(firing)
    }

    /** What the words of an alert can't be sure of: its number is of unknown age ([unsure]), or old and still shown ([still]). */
    private data class Doubt(val unsure: Boolean = false, val still: Boolean = false)

    /** [e]'s alert as [want] now: from the last reading, or from [number], one judged instead of it. */
    private fun firing(
        e: Episode,
        want: AlertKind,
        number: AlertReading?,
        doubt: Doubt,
        s: AlertSettings,
        d: Doses,
        now: Long,
    ): Firing =
        Firing(
            want,
            newId(),
            e.n,
            number ?: last,
            s.rule(want).threshold,
            now,
            treated(e, want, s, d, now),
            unsure = doubt.unsure,
            still = doubt.still,
        )

    /**
     * The rise back into range holds [want] in [e] (SPEC §2 `muteRisingLow`, #193): any low alert; a very low only once a
     * very low has alerted in the episode (never its first alert, nor the escalation from low to very low).
     */
    private fun risingHolds(e: Episode, want: AlertKind, s: AlertSettings, now: Long): Boolean =
        (want != AlertKind.VERY_LOW || (e.firedAt != null && e.firedKind == AlertKind.VERY_LOW)) &&
            Rules.risingBackIntoRange(want, recent, s, now)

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
