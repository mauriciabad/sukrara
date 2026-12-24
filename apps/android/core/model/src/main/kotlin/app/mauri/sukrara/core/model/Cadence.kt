// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.platform.epochSecond

/**
 * How often a source's readings come, seen in the readings themselves (contracts/graph/freshness `stale`, #216): a
 * Libre 3 every minute, a Dexcom or a MiniMed pump every 5 min, while Nightscout, Juggluco and a Sukrara stream carry
 * whatever their sensor gives. The card turns a value old once the next reading is overdue (`Freshness.staleAfterS`),
 * never before 5 min. The Mac's `Freshness.every` is the same rule.
 */
object ReadingCadence {
    /** The shortest cadence counted, and the one of a reading with none before it. */
    const val MIN_S = 60L

    /** The longest cadence counted: a longer gap is a missed reading, not the source's pace. */
    const val MAX_S = 300L

    /** How many of the newest reading times count. */
    const val N = 6

    /**
     * The cadence at the newest of [times] (epoch s, any order): the lower middle of their newest [N] gaps; while there
     * are fewer than [N] distinct times, the source's declared [start] when it has one (sources.json `start_every_s`).
     */
    fun every(
        times: Collection<Long>,
        start: Long? = null,
    ): Long {
        val ts = times.distinct().sorted()
        return if (start != null && ts.size < N) start else everyOfSorted(ts.takeLast(N))
    }

    /**
     * [readings] sorted by time, each with its [Reading.every] from the reading times at or before it; while fewer than
     * [N] times, its source's declared cadence ([SourceKind.startEveryOf]: a MiniMed pump's 5 min right after setup).
     */
    fun annotate(readings: List<Reading>): List<Reading> {
        if (readings.isEmpty()) return readings
        val ts = readings.map { it.t.epochSecond }.distinct().sorted()
        val at = HashMap<Long, Long>(ts.size)
        val early = HashSet<Long>()
        for (i in ts.indices) {
            at[ts[i]] = everyOfSorted(ts.subList(maxOf(0, i - N + 1), i + 1))
            if (i < N - 1) early += ts[i]
        }
        return readings.sortedBy { it.t }.map {
            val t = it.t.epochSecond
            val start = if (t in early) SourceKind.startEveryOf(it.source) else null
            it.copy(every = start ?: at.getValue(t))
        }
    }

    private fun everyOfSorted(ts: List<Long>): Long {
        if (ts.size < 2) return MIN_S
        val gaps = ts.zipWithNext { a, b -> b - a }.sorted()
        return gaps[(gaps.size - 1) / 2].coerceIn(MIN_S, MAX_S)
    }
}
