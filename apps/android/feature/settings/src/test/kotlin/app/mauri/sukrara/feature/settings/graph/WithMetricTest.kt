// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.graph

import app.mauri.sukrara.feature.settings.wholeHours
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphText
import app.mauri.sukrara.graph.RingSpec
import app.mauri.sukrara.graph.SlotKind
import app.mauri.sukrara.settings.SettingsSpec
import org.junit.Assert.assertEquals
import org.junit.Test

/** Choosing what a metric shows, and how long a treatment does, in words (#315): always three, active insulin one of them once at most. */
class WithMetricTest {
    private val pump = GraphConfig().metrics(sendsIob = true)

    private fun text(all: List<RingSpec>) = GraphText.slotsText(all)

    @Test
    fun `active insulin chosen where another metric has it swaps the two`() {
        assertEquals("TIR:604800:0,IOB:0:0,TIR:2592000:1", text(withMetric(pump, 1, RingSpec.INSULIN)))
        assertEquals("TIR:2592000:1,TIR:604800:0,IOB:0:0", text(withMetric(pump, 2, pump[2].withKind(SlotKind.IOB))))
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
        assertEquals("CV:86400:0,TIR:604800:0,TIR:2592000:1", text(withMetric(pump, 0, pump[0].withKind(SlotKind.CV))))
        assertEquals("GMI:1209600:0,TIR:604800:0,TIR:2592000:1", text(withMetric(pump, 0, pump[0].withKind(SlotKind.GMI))))
    }
}
