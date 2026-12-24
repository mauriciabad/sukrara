// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.platform.ZoneId

/**
 * Her usual and the average daily dose (contracts/pump/README.md "Her usual, the daily dose"; cases/usual.json; the
 * Mac's PumpUsual the same).
 */
object PumpUsual {
    const val WEEK_DAYS = 7
    private const val DAY_S = 86_400L
    const val WEEK_S = WEEK_DAYS * DAY_S

    /** Under this much data there is no usual and no daily dose yet. */
    const val MIN_S = 86_400L

    /** Her usual in u/h: the automatic insulin of the last [days] ÷ the hours it covers; counts what the rate counts. */
    fun uh(
        now: Long,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        corrections: Boolean,
        days: Int = WEEK_DAYS,
    ): Double? {
        val (units, span) = automatic(now, slots, intervals, corrections, days * DAY_S) ?: return null
        return units * 3600.0 / span
    }

    /** The average daily dose: her boluses ([boluses]: time, units) and all automatic insulin, per covered day. */
    fun daily(
        now: Long,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        boluses: List<Pair<Long, Double>>,
    ): Double? {
        val (units, span) = automatic(now, slots, intervals, true, WEEK_S) ?: return null
        val given = boluses.filter { it.first > now - WEEK_S && it.first <= now }.sumOf { it.second }
        return (units + given) * 86_400.0 / span
    }

    /** The automatic insulin of the last [lengthS] and the seconds it covers (null under [MIN_S]). */
    private fun automatic(
        now: Long,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        corrections: Boolean,
        lengthS: Long,
    ): Pair<Double, Long>? {
        val from = now - lengthS
        val ss = slots.filter { it.start > from && it.start <= now }
        val ivs = intervals.filter { it.start < now && (it.end ?: now) > from }
        var units = ss.sumOf { it.basal + if (corrections) it.bolus else 0.0 }
        for (iv in ivs) {
            if (iv.kind == DeliveryKind.Suspended || iv.kind == DeliveryKind.Unknown) continue
            val a = maxOf(iv.start, from)
            val b = minOf(iv.end ?: now, now)
            if (b <= a) continue
            val whole = (iv.end ?: now) - iv.start
            units +=
                iv.units?.let { if (whole > 0) it * (b - a) / whole else 0.0 }
                    ?: ((iv.rate ?: 0.0) * (b - a) / 3600.0)
        }
        val span =
            minOf(
                lengthS,
                maxOf(
                    ss.maxOfOrNull { now - it.start + PumpRate.SLOT_S } ?: 0L,
                    ivs.maxOfOrNull { now - maxOf(it.start, from) } ?: 0L,
                ),
            )
        if (span < MIN_S) return null
        return units to span
    }
}

/** Her typical peak (contracts/pump/README.md "Her typical peak"; cases/peak.json; the Mac's PumpPeak the same). */
object PumpPeak {
    const val UNTIL_WEEK = 5.0
    const val AT_LEAST = 2.0
    const val DAYS = 7
    const val LOOKBACK_DAYS = 14

    /**
     * The median of the highest active insulin of her last [days] whole days with data, at least 2 u; 5 u until there
     * are that many, or a week of them.
     */
    fun typical(
        iob: List<IobPoint>,
        now: Long,
        dayStartMin: Int,
        zone: ZoneId,
        days: Int = DAYS,
    ): Double {
        val today = PumpDays.dayOf(now, dayStartMin, zone)
        val highs =
            iob
                .groupBy { PumpDays.dayOf(it.t, dayStartMin, zone) }
                .filterKeys { it < today && it >= today - LOOKBACK_DAYS }
                .entries
                .sortedByDescending { it.key }
                .take(days)
                .map { e -> e.value.maxOf { it.units } }
        if (highs.size < minOf(days, DAYS)) return UNTIL_WEEK
        val sorted = highs.sorted()
        val n = sorted.size
        return maxOf(AT_LEAST, if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2)
    }
}

/**
 * The scale of the active insulin shape (contracts/pump/README.md "The scale"; cases/scale.json; the Mac's PumpScale the
 * same): the active insulin of the darkest colour and the rate of the longest tip (the cookie's deepest waves), each a
 * multiplier of what is typical for her over some days plus an extra. [auto]: the values below as they start.
 */
data class PumpScale(
    val auto: Boolean = true,
    val colourTimes: Double = 2.5,
    val colourDays: Int = PumpPeak.DAYS,
    val colourExtra: Double = 0.0,
    val tipTimes: Double = 2.0,
    val tipDays: Int = PumpUsual.WEEK_DAYS,
    val tipExtra: Double = 0.0,
) {
    /** The values that count now. */
    val used: PumpScale get() = if (auto) AUTOMATIC else this

    /** The active insulin of the darkest colour, u, for her [typical] daily peak ([PumpPeak.typical]). */
    fun colour(typical: Double): Double = maxOf(COLOUR_LEAST, used.colourTimes * typical + used.colourExtra)

    /** The peak the fill works from ([PEAK_TIMES] of it is the darkest colour). */
    fun peak(typical: Double): Double = colour(typical) / PEAK_TIMES

    /** The rate of the longest tip, u/h, for her [usual] ([PumpUsual.uh]); null = no scale yet. */
    fun tip(usual: Double?): Double? {
        val u = used
        if (u.tipTimes <= 0) return u.tipExtra.takeIf { it > 0 }?.let { maxOf(TIP_LEAST, it) }
        return usual?.let { maxOf(TIP_LEAST, u.tipTimes * it + u.tipExtra) }
    }

    companion object {
        val AUTOMATIC = PumpScale()

        /** The least the two highest values can be. */
        const val COLOUR_LEAST = 0.5
        const val TIP_LEAST = 0.05

        private const val PEAK_TIMES = 2.5
    }
}
