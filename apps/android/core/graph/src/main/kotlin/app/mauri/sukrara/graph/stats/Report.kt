// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph.stats

import app.mauri.sukrara.settings.SettingsSpec

/**
 * THE glucose report's periods and window (contracts/graph/report/report.json; the Mac's `GlucoseReport` the same): 1,
 * 7, 14, 30 or 90 days (the schema's `reportPeriod`; 90 = what Import history brings back), opening on [OPENS] like the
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
    fun lowCoverage(m: GlucoseMetrics): Boolean = note(m) != CoverageNote.NONE

    /** How loudly the report says its period lacks data: the lower the coverage, the more it stands out. */
    fun note(m: GlucoseMetrics): CoverageNote =
        when {
            m.empty || m.tir.coverage >= Goal.MIN_COVERAGE -> CoverageNote.NONE
            m.tir.coverage >= CoverageNote.QUIET.from -> CoverageNote.QUIET
            m.tir.coverage >= CoverageNote.CLEAR.from -> CoverageNote.CLEAR
            else -> CoverageNote.STRONG
        }
}

/**
 * The report's coverage note by the share of its period with data (contracts/graph/report/report.json `notes`, the
 * reasons there): none from 70 % (the consensus), [QUIET] from 50 %, [CLEAR] from 25 %, [STRONG] under a quarter (a
 * metric beside the value isn't even drawn then: the goals get no verdict).
 */
enum class CoverageNote(
    val from: Double,
) {
    NONE(Goal.MIN_COVERAGE),
    QUIET(0.5),
    CLEAR(0.25),
    STRONG(0.0),
}
