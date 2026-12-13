// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.Report
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportCardTest {
    private val now = 1_800_000_000L
    private val bands = Bands()

    /** Every 5 min for [days] days ending [endAgoS] before now, at [mg]. */
    private fun steady(
        days: Int,
        mg: Int,
        endAgoS: Long = 0,
    ) = (0 until days * 288).map { GlucosePoint(now - endAgoS - (days * 288 - 1 - it) * 300L, mg, null) }

    @Test fun countsOnlyThePeriod() {
        // a week at 250 then the last day at 120: 1 day is all in range, 14 days mostly above
        val history = steady(7, 250, endAgoS = 86_400) + steady(1, 120)
        val day = Report.metrics(history, now, 1, bands)
        assertTrue(day.tir.inRange > 0.99)
        assertEquals(120.0, day.mean, 1.0)
        val twoWeeks = Report.metrics(history, now, 14, bands)
        assertTrue(twoWeeks.tir.above > 0.8)
        // 8 of 14 days have data: under the 70 % the report needs
        assertTrue(twoWeeks.tir.coverage < 0.6)
    }

    @Test fun noReadingsInThePeriodIsEmpty() {
        val old = steady(2, 120, endAgoS = 3 * 86_400L)
        assertTrue(Report.metrics(old, now, 1, bands).empty)
        assertFalse(Report.metrics(old, now, 7, bands).empty)
    }

    @Test fun periodsAndDefault() {
        assertEquals(listOf(1, 7, 14, 30, 90), Report.DAYS)
        assertTrue(Report.OPENS in Report.DAYS)
    }

    /** 90 days of 1-minute readings (129,600) are counted in milliseconds: off the main thread, once per 5 minutes. */
    @Test fun ninetyDaysOfMinuteReadingsAreCheap() {
        val minutes = (0 until 90 * 1440).map { GlucosePoint(now - (90 * 1440 - 1 - it) * 60L, 100 + it % 120, null) }
        val times =
            LongArray(7) {
                val t0 = System.nanoTime()
                assertFalse(Report.metrics(minutes, now, 90, bands).empty)
                System.nanoTime() - t0
            }.sorted()
        val median = times[times.size / 2] / 1e6
        println("90-day report over ${minutes.size} readings: median %.1f ms".format(java.util.Locale.US, median))
        assertTrue("a 90-day count takes %.0f ms".format(java.util.Locale.US, median), median < 500)
    }

    @Test fun ninetyDaysCountTheQuarterAndSayWhenItIsThin() {
        // a month at 250 then two at 120: 90 days are a third high; 30 days all in range
        val history = steady(30, 250, endAgoS = 60 * 86_400L) + steady(60, 120)
        val quarter = Report.metrics(history, now, 90, bands)
        assertEquals(1.0 / 3, quarter.tir.above, 0.01)
        assertFalse(Report.lowCoverage(quarter))
        assertTrue(Report.metrics(history, now, 30, bands).tir.inRange > 0.99)
        // only the month home scrolls through: a third of the quarter, the report says the numbers don't count yet
        assertTrue(Report.lowCoverage(Report.metrics(steady(31, 120), now, 90, bands)))
    }
}
