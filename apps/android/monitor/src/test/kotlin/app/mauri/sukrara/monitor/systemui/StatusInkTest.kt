// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.systemui

import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.StatusInk
import app.mauri.sukrara.graph.stats.Bands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #284: the root value's range colours read wherever the status bar's own ink reads. */
class StatusInkTest {
    private val white = 0xFFFFFFFF.toInt()
    private val dark = 0xFF1F1F1F.toInt()

    private fun Int.hex() = "#%06X".format(this and 0xFFFFFF)

    private fun StatusInk.Tones.all() = listOf(low, high, veryHigh, extremelyHigh)

    @Test fun `every tone is close to its ink, so it keeps about half the ink's contrast on any ground`() {
        for ((ink, tones) in listOf(white to StatusInk.ON_LIGHT_INK, dark to StatusInk.ON_DARK_INK)) {
            tones.all().forEach { c ->
                val toInk = StatusInk.contrast(c, ink)
                assertTrue("${c.hex()} on ink ${ink.hex()}: $toInk", toInk <= StatusInk.MAX_TO_INK)
            }
        }
    }

    @Test fun `white icons on the owner's green wallpaper, the very low red was unreadable, the new one reads`() {
        val green = 0xFF3D824B.toInt() // the ground in #284's screenshot
        val before = StatusInk.contrast(GraphPalette.DARK.veryLow, green)
        val now = StatusInk.contrast(checkNotNull(StatusInk.of(53, Bands(), white)), green)
        val ink = StatusInk.contrast(white, green)
        assertTrue("before $before", before < 1.2)
        assertTrue("now $now, white $ink", now >= ink / StatusInk.MAX_TO_INK - 0.01 && now > 2.2)
    }

    @Test fun `the tones follow the ink, not the theme`() {
        assertEquals(StatusInk.ON_LIGHT_INK, StatusInk.tonesFor(white))
        assertEquals(StatusInk.ON_LIGHT_INK, StatusInk.tonesFor(0xFFE0E0E0.toInt()))
        assertEquals(StatusInk.ON_DARK_INK, StatusInk.tonesFor(dark))
        assertEquals(StatusInk.ON_DARK_INK, StatusInk.tonesFor(0x99000000.toInt()))
    }

    @Test fun `each range keeps its hue, in range takes the ink`() {
        val b = Bands()
        assertNull(StatusInk.of(120, b, white))
        assertEquals(StatusInk.ON_LIGHT_INK.low, StatusInk.of(b.veryLow, b, white))
        assertEquals(StatusInk.ON_LIGHT_INK.low, StatusInk.of(b.low - 1, b, white))
        assertEquals(StatusInk.ON_LIGHT_INK.high, StatusInk.of(b.high, b, white))
        assertEquals(StatusInk.ON_DARK_INK.veryHigh, StatusInk.of(b.veryHigh, b, dark))
        assertEquals(StatusInk.ON_DARK_INK.extremelyHigh, StatusInk.of(b.extremelyHigh, b, dark))
        // four different hues on each ink
        for (t in listOf(StatusInk.ON_LIGHT_INK, StatusInk.ON_DARK_INK)) {
            val hues = t.all().map { hue(it) }
            for (i in hues.indices) {
                for (j in i + 1 until hues.size) {
                    val d = Math.abs(hues[i] - hues[j]).let { minOf(it, 360f - it) }
                    assertTrue("hues ${t.all().map { it.hex() }}", d >= 10f)
                }
            }
        }
    }

    private fun hue(c: Int): Float {
        val r = (c shr 16 and 0xFF) / 255f
        val g = (c shr 8 and 0xFF) / 255f
        val bl = (c and 0xFF) / 255f
        val max = maxOf(r, g, bl)
        val min = minOf(r, g, bl)
        val d = max - min
        if (d == 0f) return 0f
        val h =
            when (max) {
                r -> ((g - bl) / d).mod(6f)
                g -> (bl - r) / d + 2
                else -> (r - g) / d + 4
            }
        return h * 60f
    }
}
