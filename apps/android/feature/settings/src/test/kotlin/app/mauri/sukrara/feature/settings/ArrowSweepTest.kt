// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import app.mauri.sukrara.core.model.TrendRate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The *Arrow style* previews' sweep (#295): one continuous rate, its band the card's. The Mac's ArrowSweepTests. */
class ArrowSweepTest {
    private val n = ArrowSweep.READINGS
    private val phases = (0 until n).map { it.toDouble() / n }

    @Test fun `the rate sweeps continuously from steady to very fast and back, both ways`() {
        assertEquals(0.0, ArrowSweep.rate(0.0), 1e-9)
        assertEquals(ArrowSweep.PEAK, ArrowSweep.rate(0.25), 1e-9)
        assertEquals(-ArrowSweep.PEAK, ArrowSweep.rate(0.75), 1e-9)
        assertEquals(ArrowSweep.rate(0.1), ArrowSweep.rate(1.1), 1e-9)
        // never jumps: at 60 frames a second it moves less than 0.05 mg/dL/min a frame
        val frame = 1.0 / (ArrowSweep.PERIOD_MS / 1000.0 * 60)
        assertTrue((0 until 600).all { k -> abs(ArrowSweep.rate((k + 1) * frame) - ArrowSweep.rate(k * frame)) < 0.05 })
        // opening starts where reduced motion stays
        assertEquals(ArrowSweep.STILL, ArrowSweep.rate(ArrowSweep.START.toDouble()), 1e-5)
    }

    @Test fun `the band goes through every band once each way, one step at a time`() {
        val runs = phases.map(ArrowSweep::band).fold(listOf<Int>()) { acc, b -> if (acc.lastOrNull() == b) acc else acc + b }
        assertEquals(listOf(0, 1, 2, 3, 2, 1, 0, -1, -2, -3, -2, -1, 0), runs)
    }

    @Test fun `the band changes where the card's would, with its hysteresis and hold`() {
        val bands = phases.map(ArrowSweep::band)
        val rates = phases.map(ArrowSweep::rate)

        fun firstAt(band: Int) = bands.indexOfFirst { it == band }
        // ↗ only 0.2 past 1, ↑ only 0.2 past 2; ⇈ once at least 3 for 2 min (5 readings 24 s apart)
        for ((band, edge) in listOf(1 to 1.2, 2 to 2.2, -1 to -1.2, -2 to -2.2)) {
            val i = firstAt(band)
            assertTrue("band $band entered at ${rates[i]}", abs(rates[i]) >= abs(edge))
            assertTrue("band $band entered late", abs(rates[i - 1]) < abs(edge))
        }
        for (band in listOf(3, -3)) {
            val i = firstAt(band)
            assertTrue((i - 5..i).all { abs(rates[it]) >= TrendRate.FULL_SCALE })
            assertTrue(abs(rates[i - 6]) < TrendRate.FULL_SCALE)
        }
        // on the way back each band is left only 0.2 past its edge: 3 below 2.8, 2 below 1.8, 1 below 0.8
        val peak = n / 4
        for ((band, edge) in listOf(3 to 2.8, 2 to 1.8, 1 to 0.8)) {
            val last = (peak until n / 2).last { bands[it] == band }
            assertTrue("band $band left at ${rates[last + 1]}", rates[last] >= edge - 1e-9 && rates[last + 1] < edge)
        }
    }

    @Test fun `every band stays long enough to read`() {
        val bands = phases.map(ArrowSweep::band)
        val start = bands.indexOfFirst { it != 0 }
        val loop = bands.drop(start) + bands.take(start)
        val edges = listOf(0) + (1 until n).filter { loop[it] != loop[it - 1] } + n
        val ms = edges.zipWithNext { a, b -> b - a }.min() * ArrowSweep.PERIOD_MS / n
        assertTrue("the shortest band shows $ms ms", ms >= 350)
    }
}
