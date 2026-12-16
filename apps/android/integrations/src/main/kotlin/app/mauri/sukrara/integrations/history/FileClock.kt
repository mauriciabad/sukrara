// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingRank
import app.mauri.sukrara.core.model.storage.ImportEntry
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

/**
 * The time zone a file's local times were written in (#315). LibreView's file says the Libre phone's wall clock and no
 * zone, so it is read in this phone's; the days written on a trip are then hours off, and every dose of them would stand
 * beside the one Sukrara has. Each day's readings are lined up with the ones [stored] (the sensor's, another service's, the
 * same file's from an import at home): when they agree a whole number of quarter hours away, and not where they are, the
 * day moves there with its entries. A day with nothing
 * to compare stays as read: nothing stored there can double.
 */
internal class FileClock(
    /** What is stored in [from, to), any source. */
    private val stored: suspend (from: Instant, to: Instant) -> List<Reading>,
) {
    /** Days (epoch day as read) that move, by how much (s). */
    private val shifts = HashMap<Long, Long>()

    /** [readings] (a part of the file) at their right times. */
    suspend fun place(readings: List<Reading>): List<Reading> {
        if (readings.isEmpty()) return readings
        val reach = Duration.ofSeconds(MAX_SHIFT_S)
        val here = stored(readings.minOf { it.t } - reach, readings.maxOf { it.t } + reach)
        if (here.size < MIN_AGREE) return readings
        val byValue = here.groupBy({ it.mgdl }, { it.t.epochSecond })
        for ((day, rs) in readings.groupBy { day(it.t) }) {
            if (day !in shifts) shift(rs, byValue)?.let { shifts[day] = it }
        }
        return readings.map { r -> shifts[day(r.t)]?.let { r.copy(t = r.t.plusSeconds(it)) } ?: r }
    }

    /** [entries] at their right times (after their days' readings). */
    fun entries(entries: List<ImportEntry>): List<ImportEntry> =
        entries.map { e ->
            val s = shifts[day(e.treatment.at)] ?: return@map e
            val at = e.treatment.at.plusSeconds(s)
            e.copy(record = e.record.copy(treatment = e.treatment.copy(at = at, modifiedAt = at)))
        }

    /** How far [day]'s readings are from the stored ones of the same value, in quarter hours; null: where they should be. */
    private fun shift(
        day: List<Reading>,
        byValue: Map<Int, List<Long>>,
    ): Long? {
        val votes = HashMap<Long, Int>()
        for (r in day) {
            byValue[r.mgdl]
                .orEmpty()
                .mapNotNull { s ->
                    val d = s - r.t.epochSecond
                    val quarter = Math.floorDiv(d + QUARTER_S / 2, QUARTER_S)
                    quarter.takeIf { abs(d) <= MAX_SHIFT_S && abs(d - it * QUARTER_S) <= ReadingRank.WINDOW.seconds }
                }.distinct()
                .forEach { votes.merge(it, 1, Int::plus) }
        }
        val best = votes.maxByOrNull { it.value } ?: return null
        val other = votes.filterKeys { it != best.key }.values.maxOrNull() ?: 0
        return (best.key * QUARTER_S).takeIf { best.key != 0L && best.value >= MIN_AGREE && best.value >= 2 * other }
    }

    private fun day(t: Instant) = Math.floorDiv(t.epochSecond, 86_400L)

    private companion object {
        const val QUARTER_S = 900L

        /** No two places are further apart than this. */
        const val MAX_SHIFT_S = 26 * 3600L

        /** A day's readings that must agree on another zone before it moves. */
        const val MIN_AGREE = 12
    }
}
