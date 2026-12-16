// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.graph.Fixtures.bool
import app.mauri.sukrara.graph.Fixtures.double
import app.mauri.sukrara.graph.Fixtures.long
import app.mauri.sukrara.graph.Fixtures.str
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The mode bands against contracts/graph/pump/bands.json (the Mac's PumpBandsFixtureTests runs the same file): their
 * rank and defaults, every state's spans from the hub's data, the bands drawn for the switches, their place on a plot,
 * the blends' colours; and one pixel case per blend: Android's own [BlendMode] (Skia, what Compose's `BlendMode.Hue` /
 * `Saturation` draw with) gives the colour the renderer computes, within [TOLERANCE].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class PumpBandsFixtureTest {
    private val root = Fixtures.read("pump/bands.json")
    private val now = root["now"].long()!!

    private fun list(key: String) = root[key]!!.jsonArray.map { it.jsonObject }

    private fun kind(id: String?) = FloorKind.entries.first { it.id == id }

    private fun spans(a: JsonArray?) =
        a.orEmpty().map { s -> s.jsonArray.let { StateSpan(kind(it[0].str()), now + it[1].long()!!, now + it[2].long()!!) } }

    private fun rgb(s: String?) = PumpRgb.of(s!!.removePrefix("#").toInt(16))

    @Test
    fun rankAndDefaults() {
        assertEquals(root["rank"]!!.jsonArray.map { it.str() }, PumpBands.RANK.map { it.id })
        val defaults = root["defaults"]!!.jsonObject
        assertEquals(defaults.filterValues { it.bool() == true }.keys, PumpBands.DEFAULTS.map { it.id }.toSet())
        assertEquals(PumpBands.DEFAULTS, GraphStyle().pumpBands)
        for ((k, f) in root["grid"]!!.jsonObject) assertEquals(k, f.double()!!.toFloat(), PumpBands.gridFactor(kind(k)), 1e-6f)
    }

    @Test
    fun states() {
        val cases = list("states")
        assertTrue(cases.size >= 10)
        for (c in cases) {
            val h = PumpHubCase.of(c, now)
            val got = PumpFloor.decide(h.status, h.slots, h.intervals, h.modes, h.iob, now).second
            assertEquals(c["name"].str(), spans(c["expect"]?.jsonArray), got)
        }
    }

    @Test
    fun resolve() {
        for (c in list("resolve")) {
            val on = PumpBands.DEFAULTS.toMutableSet()
            for ((k, v) in c["switches"]?.jsonObject.orEmpty()) if (v.bool() == true) on += kind(k) else on -= kind(k)
            assertEquals(c["name"].str(), spans(c["expect"]?.jsonArray), PumpBands.resolve(spans(c["states"]?.jsonArray), on))
        }
    }

    @Test
    fun layout() {
        for (c in list("layout")) {
            val name = c["name"].str()!!
            val w = c["window"]!!.jsonArray
            val p = c["plot"]!!.jsonArray
            val px = c["px"].double()!!.toFloat()
            val drawn =
                PumpBands.layout(
                    spans(c["bands"]?.jsonArray),
                    now + w[0].long()!!,
                    now + w[1].long()!!,
                    p[0].double()!!.toFloat(),
                    p[1].double()!!.toFloat(),
                    1f,
                ) { (it * px).roundToInt() / px }
            val want = c["expect"]!!.jsonArray
            assertEquals("$name: $drawn", want.size, drawn.size)
            for ((d, e) in drawn.zip(want)) {
                val x = e.jsonArray
                assertEquals(name, x[0].str(), d.kind.id)
                assertEquals("$name a", x[1].double()!!.toFloat(), d.a, 0.001f)
                assertEquals("$name b", x[2].double()!!.toFloat(), d.b, 0.001f)
            }
        }
    }

    @Test
    fun blends() {
        val cases = list("blend")
        assertTrue(cases.size >= 10)
        for (c in cases) {
            val b = rgb(c["backdrop"].str())
            val s = rgb(c["source"].str())
            val a = c["alpha"].double()!!
            val got = if (c["blend"].str() == "hue") PumpBands.hue(b, s, a) else PumpBands.saturation(b, s, a)
            assertEquals("${c["blend"].str()} ${b.hex} ${s.hex}", c["expect"].str(), got.hex)
        }
    }

    @Test
    fun looks() {
        for ((theme, rows) in root["looks"]!!.jsonObject) {
            val pal = GraphPalette.of(theme == "dark")
            for ((row, kinds) in rows.jsonObject) {
                val c = PumpRgb.of(if (row == "tight") pal.tight else pal.target)
                for ((k, v) in kinds.jsonObject) {
                    val got = PumpBands.look(kind(k), c, pal.dark)
                    val want = v.takeIf { it !is JsonNull }?.jsonArray
                    assertEquals("$theme $row $k", want?.get(0)?.str(), got?.first?.hex)
                    assertEquals("$theme $row $k", want?.get(1)?.double(), got?.second)
                }
            }
        }
    }

    /** The line's colours over the card's ground (3:1 there at least), the marks over the ranges, the settings' tiles. */
    @Test
    fun lineMarksAndTiles() {
        for ((theme, want) in root["line"]!!.jsonObject) {
            val pal = GraphPalette.of(theme == "dark")
            val ground = PumpRgb.of(pal.bg)
            for ((id, hex) in want.jsonObject) {
                val got = PumpArea.colour(kind(id), pal, ground)
                assertTrue("$theme $id: ${got.argb.toUInt().toString(16)}", near(rgb(hex.str()), got))
                assertTrue("$theme $id keeps 3:1", PumpTone.contrast(got, ground) >= 3.0)
            }
        }
        assertEquals(root["marks"]!!.jsonObject["dots"].double()!!, PumpArea.DOTS_DP.toDouble(), 1e-6)
        for ((theme, want) in root["tile"]!!.jsonObject) {
            val pal = GraphPalette.of(theme == "dark")
            assertEquals(
                FloorKind.entries
                    .filter { it != FloorKind.FLOWING }
                    .map { it.id }
                    .toSet(),
                want.jsonObject.keys,
            )
            for ((id, e) in want.jsonObject) {
                val (colour, alpha) = PumpPreview.tileGround(kind(id), pal)
                assertTrue("$theme $id", near(rgb(e.jsonArray[0].str()), PumpRgb.of(colour)))
                assertEquals("$theme $id", e.jsonArray[1].long()!!.toInt(), alpha)
                assertNotEquals("never the range's green", pal.tight, colour)
            }
        }
    }

    /** A status's icon alone (Settings › Insulin pump's top) on a settings card, light and dark: 3:1 at least. */
    @Test
    fun theIconAloneIsReadOnASettingsCard() {
        for ((dark, card) in listOf(false to 0xFFFAF8FF.toInt(), true to 0xFF38393F.toInt())) {
            for (k in FloorKind.entries - FloorKind.FLOWING) {
                val ratio = PumpTone.contrast(PumpRgb.of(PumpArea.iconColour(k, GraphPalette.of(dark))), PumpRgb.of(card))
                assertTrue("$k, dark $dark: $ratio", ratio >= 3.0)
            }
        }
    }

    private fun near(
        a: PumpRgb,
        b: PumpRgb,
    ) = kotlin.math.abs(a.r - b.r) < 0.006 && kotlin.math.abs(a.g - b.g) < 0.006 && kotlin.math.abs(a.b - b.b) < 0.006

    /** [source] at [alpha] with [mode] over the opaque [backdrop], drawn by Android's canvas (Skia). */
    private fun platform(
        backdrop: PumpRgb,
        source: PumpRgb,
        alpha: Double,
        mode: BlendMode,
    ): IntArray {
        val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawColor(backdrop.argb)
        cv.drawRect(
            0f,
            0f,
            4f,
            4f,
            Paint().apply {
                color = ColorUtils.setAlphaComponent(source.argb, (alpha * 255).roundToInt())
                blendMode = mode
            },
        )
        val p = bmp.getPixel(1, 1)
        return intArrayOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF)
    }

    /** One pixel case per blend: [BlendMode.HUE] and [BlendMode.SATURATION] against the renderer's colours. */
    @Test
    fun platformBlendsMatch() {
        var worst = 0
        for (c in list("blend")) {
            val b = rgb(c["backdrop"].str())
            val s = rgb(c["source"].str())
            val a = c["alpha"].double()!!
            val got = platform(b, s, a, if (c["blend"].str() == "hue") BlendMode.HUE else BlendMode.SATURATION)
            val want = rgb(c["expect"].str()).argb.let { intArrayOf(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
            val diff = got.indices.maxOf { abs(got[it] - want[it]) }
            worst = max(worst, diff)
            assertTrue("${c["blend"].str()} ${b.hex} ${s.hex} $a: ${got.toList()} vs ${want.toList()}", diff <= TOLERANCE)
        }
        println("PumpBands: BlendMode within $worst/255 of the computed blends")
    }

    private companion object {
        /**
         * The most a channel may differ (of 255) between the platform's blend mode and the computed blend: 8-bit
         * rounding and premultiplied alpha (the Mac's test allows the same).
         */
        const val TOLERANCE = 2
    }
}
