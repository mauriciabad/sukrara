// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph.stats

import app.mauri.sukrara.settings.SettingsSpec

/**
 * THE glucose report's periods and window (contracts/graph/report/report.json; the Mac's `GlucoseReport` the same): 1,
 * 7, 14, 30 or 90 days (the schema's `reportPeriod`; 90 = the history the phone keeps), opening on [OPENS] like the
 * clinic's report, each ending at now rounded down to [STEP_S] so it is counted again every 5 minutes, not every frame.
 */
object Report {
    val DAYS: List<Int> = SettingsSpec.OPTIONS.getValue("reportPeriod").map(String::toInt)
    const val OPENS = 14
    const val STEP_S = 300L
    private const val DAY_S = 86_400L

    /** The longest period: the report reads this far back. */
    val LONGEST: Int = DAYS.max()

    /** Where a period counted at [nowS] ends (epoch s). */
    fun end(nowS: Long): Long = nowS / STEP_S * STEP_S

    /** The report's numbers over the [days] before [nowS] ([points] oldest first: cut by binary search). */
    fun metrics(
        points: List<GlucosePoint>,
        nowS: Long,
        days: Int,
        bands: Bands,
    ): GlucoseMetrics {
        val to = end(nowS)
        return GlucoseMetrics.of(points, to - days * DAY_S, to, bands)
    }

    /** Readings cover less of the period than a report needs (70 %): the numbers don't count yet, the report says so. */
    fun lowCoverage(m: GlucoseMetrics): Boolean = !m.empty && m.tir.coverage < Goal.MIN_COVERAGE
}
