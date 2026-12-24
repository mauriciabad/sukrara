// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * A dose of the log and what is known of its age (SPEC §1 "The clock"): [t] its time in the log (epoch s), [back] how far the
 * clock was set back since it came (s, negative = put forward). So by the clock as it is now it was taken at `t − back`, however
 * often the clock changed. Where that isn't sure it has two answers, and **insulin counts as the younger, carbs as the older**:
 * the mistakes to avoid are *Take insulin* on top of a dose just taken, and a low quiet for carbs eaten long before.
 */
@Serializable
data class KnownDose(
    val t: Long,
    val back: Long = 0,
    /** False: set back by at least [back], nobody knows by how much. */
    val sure: Boolean = true,
    /**
     * How far this clock may be from the one that dated it (s): how far from now it was dated when it came, and the time nobody
     * watched the clock since. 0 = it came as it was logged, so it was dated by this clock or by one that agreed with it.
     */
    val late: Long = 0,
    /** Insulin: the last change may have put right the clock it came [late] by, so it counts by the log. */
    val byLog: Boolean = false,
) {
    /** When the rules count it as [kind]; null = not at all. */
    fun at(kind: TreatmentKind): Long? =
        when {
            kind == TreatmentKind.RAPID -> if (byLog) t - minOf(0, back) else t - back
            !sure -> null
            late > 0 -> t - maxOf(0, back)
            else -> t - back
        }

    /** The clock was set back [by] s and says [now]; [measured] on the monotonic clock, else by at least that. */
    fun setBack(by: Long, measured: Boolean, now: Long): KnownDose =
        copy(back = back + by, sure = sure && measured, byLog = by <= late + Rules.CLOCK_BACK_TOLERANCE_S && t <= now)

    /**
     * The clock was put forward [by] s. One that isn't sure goes by the log again once the clock is forward by as much as it is
     * known to have been behind.
     */
    fun putForward(by: Long): KnownDose {
        val right = !sure && back > Rules.CLOCK_BACK_TOLERANCE_S && back - by <= Rules.CLOCK_BACK_TOLERANCE_S
        return if (right) KnownDose(t) else copy(back = back - by)
    }

    /** Nobody watched the clock for [gap] s: that was time passing, or the clock put forward, right again when it was behind by less. */
    fun away(gap: Long): KnownDose = copy(late = late + gap, byLog = byLog || back <= gap + Rules.CLOCK_BACK_TOLERANCE_S)

    companion object {
        /** How far two clocks that agree may be apart (s): dated up to this ahead a dose counts, from its time on. */
        const val AGREE_S = 300L

        /** A dose that comes as it is logged is dated at most this far from now (s): the time to type it in and to get here. */
        const val LIVE_S = 120L

        /** The dose [t] of the log, come at [now]. One dated after it was taken nobody knows how long before. */
        fun come(t: Long, now: Long): KnownDose =
            when {
                t > now + AGREE_S -> KnownDose(t, back = t - now, sure = false)
                abs(now - t) > LIVE_S -> KnownDose(t, late = abs(now - t))
                else -> KnownDose(t)
            }
    }
}

/**
 * The doses of the last two days as the rules count them (#359): a change of the clock leaves each as old as it is. It goes by the
 * dose and not by whose phone this is: one that comes as it is logged was dated by a clock that agrees with this one. The log
 * keeps its times; a dose is known again by them. Saved with the alert state, as the log may come later than the clock is looked
 * at (before the first unlock, at a launch).
 */
@Serializable
data class KnownDoses(
    val carbs: List<KnownDose> = emptyList(),
    val rapid: List<KnownDose> = emptyList(),
) {
    /** With the log as it is at [now]. */
    fun with(log: Doses, now: Long): KnownDoses =
        KnownDoses(
            carbs.adding(log.carbs) { KnownDose.come(it, now) }.recent(now),
            rapid.adding(log.rapid) { KnownDose.come(it, now) }.recent(now),
        )

    /**
     * The clock was set back ([KnownDose.setBack]). Every dose of the [log] was logged before. What is old by the new clock goes only
     * after the move: with the date a day back, yesterday's dinner would pass for just eaten.
     */
    fun setBack(log: Doses, by: Long, measured: Boolean, now: Long): KnownDoses =
        KnownDoses(
            carbs.adding(log.carbs) { KnownDose.come(it, now + by) }.map { it.setBack(by, measured, now) }.recent(now),
            rapid.adding(log.rapid) { KnownDose.come(it, now + by) }.map { it.setBack(by, measured, now) }.recent(now),
        )

    /** The clock was put forward [by] s: right again, or only nearer, so carbs whose age isn't known stay so. */
    fun putForward(by: Long): KnownDoses =
        KnownDoses(carbs.map { if (it.sure) it.putForward(by) else it }, rapid.map { it.putForward(by) })

    /** Nobody watched the clock for [gap] s ([KnownDose.away]): up to what clocks differ by it says nothing. */
    fun away(gap: Long): KnownDoses =
        if (gap <= KnownDose.AGREE_S) this else KnownDoses(carbs.map { it.away(gap) }, rapid.map { it.away(gap) })

    /** The [log] at the times the rules count it at [now], without the doses whose age isn't known. */
    fun counted(log: Doses, now: Long): Doses =
        Doses(carbs.counted(TreatmentKind.CARBS, log.carbs, now), rapid.counted(TreatmentKind.RAPID, log.rapid, now))

    /** The time in the log of the [kind] counted [at]: what is shown names a dose by it. */
    fun loggedAt(kind: TreatmentKind, at: Long): Long =
        (if (kind == TreatmentKind.CARBS) carbs else rapid).firstOrNull { it.at(kind) == at }?.t ?: at

    private fun List<KnownDose>.adding(times: List<Long>, new: (Long) -> KnownDose): List<KnownDose> {
        val has = mapTo(HashSet()) { it.t }
        return this + times.filter { has.add(it) }.map(new)
    }

    private fun List<KnownDose>.recent(now: Long) = filter { maxOf(it.t, it.t - it.back) > now - KEEP_S }

    private fun List<KnownDose>.counted(kind: TreatmentKind, times: List<Long>, now: Long): List<Long> {
        val known = associateBy { it.t }
        // the log is asked for by the clock: with the date ahead it no longer has the doses of just before
        val pushedOut = known.keys.filter { it <= now - LOG_S } - times.toSet()
        return (times + pushedOut).mapNotNull { t -> known[t].let { if (it == null) t else it.at(kind) } }
    }

    private companion object {
        /** No rule looks further back than some hours; a day more, for the date set back by one (s). */
        const val KEEP_S = 2 * 86_400L

        /** As far back as the log always reaches by the clock (s; `AppGraph.recentTreatments` asks for a little more). */
        const val LOG_S = 86_400L
    }
}
