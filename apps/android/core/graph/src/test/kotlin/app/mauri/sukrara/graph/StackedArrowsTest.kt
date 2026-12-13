// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Color
import app.mauri.sukrara.graph.Fixtures.double
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * *Arrow style › Stacked arrows* (#295, contracts/trend `bands.json` `stack`; Mac: GraphTests StackedArrowsTests): the
 * band's count and the geometry, and that the drawn arrows stay apart and inside their box on the smallest surfaces
 * that draw them (the status bar's icon, the Live Update chip, the hook's text arrow): three arrows, three shapes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StackedArrowsTest {
    private val doc = Fixtures.read("../trend/bands.json")

    @Test fun `each band's stacked arrows are the contract's`() {
        (doc["arrows"] as JsonArray).map { it.jsonObject }.forEach { a ->
            val band = a["band"].takeIf { it != JsonNull }?.jsonPrimitive?.int ?: return@forEach
            assertEquals("band $band", a["stack"]!!.jsonPrimitive.int, TrendAngle.stack(band))
        }
        assertEquals("stacked 0", TrendAngle.layoutInfo(0, ArrowStyle.STACKED))
        assertEquals("stacked 3 down", TrendAngle.layoutInfo(-3, ArrowStyle.STACKED))
        assertEquals("arrow double", TrendAngle.layoutInfo(3, ArrowStyle.TURNING))
    }

    @Test fun `the geometry and the pitch are the contract's`() {
        val g = doc["stack"]!!.jsonObject
        assertEquals(g["length"].double()!!, ValueGlyphs.STACK_LENGTH.toDouble(), 1e-6)
        assertEquals(g["headWidth"].double()!!, ValueGlyphs.STACK_HEAD_WIDTH.toDouble(), 1e-6)
        assertEquals(g["headLength"].double()!!, ValueGlyphs.STACK_HEAD_LENGTH.toDouble(), 1e-6)
        assertEquals(g["notch"].double()!!, ValueGlyphs.STACK_NOTCH.toDouble(), 1e-6)
        assertEquals(g["shaft"].double()!!, ValueGlyphs.STACK_SHAFT.toDouble(), 1e-6)
        assertEquals(g["pitch"].double()!!, ValueGlyphs.STACK_PITCH.toDouble(), 1e-6)
        assertEquals(g["pitchMax"].double()!!, ValueGlyphs.STACK_PITCH_MAX.toDouble(), 1e-6)
        (doc["stackFits"] as JsonArray).map { it.jsonObject }.forEach { f: JsonObject ->
            val w = f["w"].double()!!.toFloat()
            val h = f["h"].double()!!.toFloat()
            assertEquals("$w x $h", f["pitch"].double()!!, ValueGlyphs.stackPitch(w, h).toDouble(), 1e-4)
        }
        // three fit a square box: the outer heads reach its edges, no further
        assertEquals(1f, 2 * ValueGlyphs.stackPitch(1f, 1f) + ValueGlyphs.STACK_HEAD_WIDTH, 1e-5f)
    }

    /** The separate shapes along x (runs of columns with ink) and whether any ink is outside [box] (px, centred). */
    private fun shapes(
        b: Bitmap,
        boxW: Int = b.width,
        boxH: Int = b.height,
    ): Pair<Int, Boolean> {
        val x0 = (b.width - boxW) / 2
        val y0 = (b.height - boxH) / 2
        var runs = 0
        var inRun = false
        var outside = false
        for (x in 0 until b.width) {
            var ink = false
            for (y in 0 until b.height) {
                val a = Color.alpha(b.getPixel(x, y))
                if (a > 96) {
                    ink = true
                    if (x < x0 || x >= x0 + boxW || y < y0 || y >= y0 + boxH) outside = true
                }
            }
            if (ink && !inRun) runs++
            inRun = ink
        }
        return runs to outside
    }

    @Test fun `the chip's and the hook's square draw n arrows apart and inside`() {
        // the Live Update chip / notification icon (24 dp at 2.625 and 3.5 px per dp), the hook's ~13 sp arrow
        for (size in listOf(36, 63, 84)) {
            for (band in -3..3) {
                val (runs, outside) = shapes(ValueGlyphs.trendIcon(2.0, band, ArrowStyle.STACKED, size))
                assertEquals("$size px, band $band", kotlin.math.abs(band), runs)
                assertTrue("$size px, band $band: drawn outside", !outside)
            }
        }
    }

    @Test fun `the status bar icon's strip draws n arrows under the number`() {
        val look = Freshness.look(sgv = 128, t = 0, rate = 3.4, nowS = 30, band = 3)
        for (size in listOf(48, 66, 96)) {
            for (band in listOf(-3, -2, -1, 1, 2, 3)) {
                val icon = ValueGlyphs.icon(look.copy(band = band), ArrowStyle.STACKED, size)
                // the strip under the number: its bottom third
                val strip = Bitmap.createBitmap(icon, 0, (size * 0.66f).toInt(), size, size - (size * 0.66f).toInt())
                assertEquals("$size px, band $band", kotlin.math.abs(band), shapes(strip).first)
            }
        }
        // steady: no arrow under the number
        val steady = ValueGlyphs.icon(look.copy(band = 0, rate = 0.2), ArrowStyle.STACKED, 66)
        assertEquals(0, shapes(Bitmap.createBitmap(steady, 0, 44, 66, 22)).first)
    }

    @Test fun `the turning style is unchanged, one shape`() {
        assertEquals(1, shapes(ValueGlyphs.trendIcon(1.5, 1, ArrowStyle.TURNING, 63)).first)
    }
}
