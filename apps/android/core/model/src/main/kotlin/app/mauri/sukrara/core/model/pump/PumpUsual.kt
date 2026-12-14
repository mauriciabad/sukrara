// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import java.time.ZoneId

/**
 * Her usual, *Full at* and the average daily dose (contracts/pump/README.md "Her usual, Full at, the daily dose";
 * cases/usual.json; the Mac's PumpUsual the same).
 */
object PumpUsual {
    const val WEEK_S = 7 * 86_400L

    /** Under this much data there is no usual and no daily dose yet. */
    const val MIN_S = 86_400L

    /** Her usual in u/h: the automatic insulin of the last 7 days ÷ the hours it covers; counts what the rate counts. */
    fun uh(
        now: Long,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        corrections: Boolean,
    ): Double? {
        val (units, span) = automatic(now, slots, intervals, corrections) ?: return null
        return units * 3600.0 / span
    }

    /** *Full at*: the fixed rate, else twice her usual; null = no scale yet. */
    fun full(
        usual: Double?,
        fixed: Double?,
    ): Double? = fixed ?: usual?.let { it * 2 }

    /** The average daily dose: her boluses ([boluses]: time, units) and all automatic insulin, per covered day. */
    fun daily(
        now: Long,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        boluses: List<Pair<Long, Double>>,
    ): Double? {
        val (units, span) = automatic(now, slots, intervals, true) ?: return null
        val given = boluses.filter { it.first > now - WEEK_S && it.first <= now }.sumOf { it.second }
        return (units + given) * 86_400.0 / span
    }

    /** The automatic insulin of the last 7 days and the seconds it covers (null under [MIN_S]). */
    private fun automatic(
        now: Long,
        slots: List<AutoSlot>,
        intervals: List<DeliveryInterval>,
        corrections: Boolean,
    ): Pair<Double, Long>? {
        val from = now - WEEK_S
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
                WEEK_S,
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

    /** The median of the highest active insulin of her last 7 whole days with data, at least 2 u; 5 u before. */
    fun typical(
        iob: List<IobPoint>,
        now: Long,
        dayStartMin: Int,
        zone: ZoneId,
    ): Double {
        val today = PumpDays.dayOf(now, dayStartMin, zone)
        val highs =
            iob
                .groupBy { PumpDays.dayOf(it.t, dayStartMin, zone) }
                .filterKeys { it < today && it >= today - LOOKBACK_DAYS }
                .entries
                .sortedByDescending { it.key }
                .take(DAYS)
                .map { e -> e.value.maxOf { it.units } }
        if (highs.size < DAYS) return UNTIL_WEEK
        return maxOf(AT_LEAST, highs.sorted()[DAYS / 2])
    }
}
