// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import app.mauri.sukrara.graph.Fixtures.double
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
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
 * *Arrow style › Arrow in steps* (contracts/trend `bands.json` `step`; Mac: GraphTests SteppedArrowTests): each band's
 * angle is the contract's, and the drawn mark is Sukrara's arrow at that angle whatever the rate inside the band.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SteppedArrowTest {
    private val doc = Fixtures.read("../trend/bands.json")

    @Test fun `each band's angle is the contract's`() {
        (doc["arrows"] as JsonArray).map { it.jsonObject }.forEach { a ->
            val band = a["band"].takeIf { it != JsonNull }?.jsonPrimitive?.int ?: return@forEach
            assertEquals("band $band", a["step"].double()!!, TrendAngle.bandDeg(band).toDouble(), 1e-6)
            assertEquals("band $band", TrendAngle.bandDeg(band), TrendAngle.markDeg(band * 0.7, band, ArrowStyle.STEPPED))
        }
        assertEquals("stepped -45", TrendAngle.layoutInfo(1, ArrowStyle.STEPPED))
        assertEquals("stepped 0", TrendAngle.layoutInfo(0, ArrowStyle.STEPPED))
        assertEquals("stepped 90 double", TrendAngle.layoutInfo(-3, ArrowStyle.STEPPED))
        assertEquals(TrendAngle.deg(1.1), TrendAngle.markDeg(1.1, 1, ArrowStyle.TURNING))
    }

    private fun same(
        a: Bitmap,
        b: Bitmap,
    ) = a.width == b.width && (0 until a.width).all { x -> (0 until a.height).all { y -> a.getPixel(x, y) == b.getPixel(x, y) } }

    @Test fun `the drawn arrow is the turning one at the band's angle`() {
        // the rate where the turning arrow sits at each band's step: 0, 1.5 (45°), 3 (90°)
        val at = mapOf(-3 to -3.0, -2 to -3.0, -1 to -1.5, 0 to 0.0, 1 to 1.5, 2 to 3.0, 3 to 3.0)
        for (size in listOf(36, 63)) {
            for ((band, rate) in at) {
                for (inside in listOf(band * 0.7, band * 0.95)) {
                    val stepped = ValueGlyphs.trendIcon(inside, band, ArrowStyle.STEPPED, size)
                    val turning = ValueGlyphs.trendIcon(rate, band, ArrowStyle.TURNING, size)
                    assertTrue("$size px, band $band at $inside", same(stepped, turning))
                }
            }
        }
        // the turning arrow between the steps is not the stepped one
        val between = ValueGlyphs.trendIcon(1.1, 1, ArrowStyle.TURNING, 63)
        assertTrue(!same(between, ValueGlyphs.trendIcon(1.1, 1, ArrowStyle.STEPPED, 63)))
    }
}
