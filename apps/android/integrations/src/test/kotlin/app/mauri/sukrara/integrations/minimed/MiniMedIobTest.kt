// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import app.mauri.sukrara.core.data.carelink.CareLinkPumpMap
import app.mauri.sukrara.core.model.pump.IobCounts
import app.mauri.sukrara.core.model.pump.IobPoint
import app.mauri.sukrara.core.model.pump.PumpFeed
import app.mauri.sukrara.core.model.pump.PumpIob
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import app.mauri.sukrara.core.model.pump.PumpUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Active insulin from MiniMed Mobile's notification beside CareLink's (#315). */
class MiniMedIobTest {
    private val t0 = 1_800_000_000L

    private fun careLink(
        t: Long,
        units: Double,
    ) = PumpUpdate(status = PumpStatus(t, iob = PumpIob(units, IobCounts.Bolus, t)), iob = listOf(IobPoint(t, units)))

    @Test
    fun `CareLink 20 minutes behind leaves no gap and no old number`() {
        val m = MiniMedPumpAlarms()
        var f = PumpFeed(CareLinkPumpMap.INFO).apply(m.careLink(careLink(t0, 2.4)), t0)
        for (i in 1..4) m.iob(IobPoint(t0 + i * 300, 2.4 - i * 0.1))?.let { f = f.apply(it, t0 + i * 300) }
        val now = t0 + 1260
        val st = PumpState.of(now, listOf(f))
        assertEquals(listOf(0L, 300L, 600L, 900L, 1200L), st.iob.map { it.t - t0 })
        assertEquals(2.0, st.status!!.iob!!.units, 1e-9)
        assertEquals(t0 + 1200, st.status!!.iob!!.t)
        // what CareLink alone says is as old as it is
        assertEquals(t0, st.status!!.t)
        assertEquals(1260L, st.now(now)!!.ageS)
    }

    @Test
    fun `one measurement is one point, whichever way it came`() {
        val m = MiniMedPumpAlarms()
        assertEquals(listOf(IobPoint(t0 + 65, 1.25)), m.iob(IobPoint(t0 + 65, 1.25))!!.iob)
        // the same number posted again (an arrow, a second post)
        assertNull(m.iob(IobPoint(t0 + 66, 1.25)))
        assertNull(m.iob(IobPoint(t0 + 60, 1.4)))
        val c = m.careLink(careLink(t0 + 10, 1.25))
        assertEquals(emptyList<IobPoint>(), c.iob)
        assertEquals(1.25, c.status!!.iob!!.units, 0.0)
        // a steady number is a point every cycle; another number is CareLink's own point
        assertEquals(1, m.iob(IobPoint(t0 + 365, 1.25))!!.iob.size)
        assertEquals(1, m.careLink(careLink(t0 + 310, 1.6)).iob.size)
    }
}
