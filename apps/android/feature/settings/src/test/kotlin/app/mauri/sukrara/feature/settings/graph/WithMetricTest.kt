// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.wholeHours
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphText
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.SlotKind
import app.mauri.sukrara.settings.SettingsSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Choosing what a metric shows, and how long a treatment does, in words (#315): always three, active insulin one of them once at most. */
class WithMetricTest {
    private val pump = GraphConfig().metrics(sendsIob = true)

    private fun text(all: List<RingSpec>) = GraphText.slotsText(all)

    @Test
    fun `active insulin chosen where another metric has it swaps the two`() {
        assertEquals("TIR:604800:0,IOB:0:0,TIR:2592000:1", text(withMetric(pump, 1, RingSpec.INSULIN)))
        assertEquals("TIR:2592000:1,TIR:604800:0,IOB:0:0", text(withMetric(pump, 2, ofKind(pump, 2, SlotKind.IOB))))
        // where it already is: nothing moves
        assertEquals(text(pump), text(withMetric(pump, 0, RingSpec.INSULIN)))
    }

    @Test
    fun `whole hours have no decimal`() {
        assertEquals("4", wholeHours(SettingsSpec.RAPID_HOURS, 4.0))
        assertEquals(null, wholeHours(SettingsSpec.RAPID_HOURS, 2.5))
        assertEquals(null, wholeHours(SettingsSpec.BAND_LOW, 70.0))
    }

    @Test
    fun `another kind takes the place of one, and active insulin gives a period back`() {
        assertEquals("CV:86400:0,TIR:604800:0,TIR:2592000:1", text(withMetric(pump, 0, ofKind(pump, 0, SlotKind.CV))))
        assertEquals("GMI:1209600:0,TIR:604800:0,TIR:2592000:1", text(withMetric(pump, 0, ofKind(pump, 0, SlotKind.GMI))))
        // a GMI needs a week at least: the day the third counts becomes two
        val pen = GraphConfig.DEFAULT_SLOTS
        assertEquals("TIR:604800:0,TIR:2592000:1,GMI:1209600:1", text(withMetric(pen, 2, ofKind(pen, 2, SlotKind.GMI))))
    }

    @Test
    fun `a period another metric of the kind shows is never chosen twice`() {
        // time in range over a week and a month are taken: the day
        assertEquals("TIR:86400:0,TIR:604800:0,TIR:2592000:1", text(withMetric(pump, 0, ofKind(pump, 0, SlotKind.TIR))))
        assertEquals(MetricSlot.Third, shownBy(pump, 1, 30 * 86_400L))
        assertNull(shownBy(pump, 1, 7 * 86_400L))
        assertNull(shownBy(pump, 1, 14 * 86_400L))
        // another kind over the same days is another number
        val gmi = withMetric(pump, 1, ofKind(pump, 1, SlotKind.GMI))
        assertNull(shownBy(gmi, 1, 30 * 86_400L))
    }

    @Test
    fun `the ring's page and its rows say whose it is, from the three metrics`() {
        assertEquals(R.string.st_ring_by_second_third, ringUsers(pump))
        assertEquals(R.string.st_ring_row_third, ringRow(MetricSlot.Second, pump))
        val pen = GraphConfig.DEFAULT_SLOTS
        assertEquals(R.string.st_ring_by_all, ringUsers(pen))
        assertEquals(R.string.st_ring_row_all, ringRow(MetricSlot.Main, pen))
        val one = withMetric(pump, 2, ofKind(pump, 2, SlotKind.CV))
        assertEquals(R.string.st_ring_by_second, ringUsers(one))
        assertEquals(R.string.st_ring_row, ringRow(MetricSlot.Second, one))
        val none = withMetric(one, 1, ofKind(one, 1, SlotKind.GMI))
        assertEquals(R.string.st_ring_by_none, ringUsers(none))
    }
}
