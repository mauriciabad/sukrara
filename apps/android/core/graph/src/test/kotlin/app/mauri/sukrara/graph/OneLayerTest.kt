// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.PathParser
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.graph.stats.GlucoseMetrics
import app.mauri.sukrara.graph.stats.TimeInRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A translucent element reads as one even layer: drawn on a transparent canvas, no pixel is more opaque than the
 * element's own strength (where two of its pieces overlap they would add up to a darker patch: double opacity). And
 * icons sit centred by their ink, not their box. (Mac: OneLayerTests.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class OneLayerTest {
    private val w = Scenes.words()

    private fun canvas(
        width: Int,
        height: Int,
    ) = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.TRANSPARENT) }

    private fun maxAlpha(b: Bitmap): Int {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return px.maxOf { it ushr 24 }
    }

    /** At most [a] (0–255) plus rounding. */
    private fun limit(a: Int) = a + 2

    private fun metrics(tir: Double) =
        GlucoseMetrics(TimeInRange(0.0, 0.0, tir * 0.6, tir * 0.4, 1 - tir, 0.0, 1.0), mean = 150.0, sd = 75.0, readings = 2000)

    @Test
    fun fadedGaugeIsOneLayer() {
        for (dark in listOf(false, true)) {
            val b = canvas(360, 360)
            MetricGauge.draw(
                Canvas(b),
                180f,
                180f,
                120f,
                metrics(0.7),
                RingSpec(14 * 86_400L, kind = SlotKind.CV),
                GraphPalette.of(dark),
                0.55f,
                3f,
                w,
                GlucoseUnit.MGDL,
            )
            // the arc over the track, the goal tick over both
            assertTrue("dark $dark: ${maxAlpha(b)}", maxAlpha(b) <= limit((255 * 0.55f).toInt()))
        }
    }

    @Test
    fun fadedLaurelsAndFlowersAreOneLayer() {
        val r = 90f
        val spec = RingSpec(14 * 86_400L)
        for (dark in listOf(false, true)) {
            // laurels alone; a flower (the centre piece); lavender
            for (tir in listOf(0.92, 0.97, 0.95)) {
                val b = canvas(780, 360)
                val items = listOf(SlotItem.Metric(spec, metrics(tir), 0.55f), SlotItem.Metric(spec, metrics(tir), 0.55f))
                // two laurelled rings 2.5 r apart: their merged sides' stems touch, the leaves cross
                Slots.drawUnder(Canvas(b), items, listOf(270f, 270f + 2.5f * r), 180f, r, GraphPalette.of(dark))
                assertTrue("dark $dark tir $tir: ${maxAlpha(b)}", maxAlpha(b) <= limit((255 * 0.55f).toInt()))
            }
            // a 0.55 ring beside a 0.35 one: where they meet the stronger shows, never the two added
            val b = canvas(780, 360)
            val items = listOf(SlotItem.Metric(spec, metrics(0.97), 0.55f), SlotItem.Metric(spec, metrics(0.97), 0.35f))
            Slots.drawUnder(Canvas(b), items, listOf(270f, 270f + 2.5f * r), 180f, r, GraphPalette.of(dark))
            assertTrue("dark $dark mixed: ${maxAlpha(b)}", maxAlpha(b) <= limit((255 * 0.55f).toInt()))
        }
    }

    @Test
    fun muteLinesAreOneLayer() {
        val now = Scenes.NOW
        // two insulin mutes on one y, both still running (their chevrons on one another), a carbs mute that is over
        // (its tick crosses the insulin line's cap), all lines without the markers
        val list =
            listOf(
                Scenes.treatment("a", TreatmentKind.RapidInsulin, 2.0, 900),
                Scenes.treatment("b", TreatmentKind.RapidInsulin, 1.0, 600),
                Scenes.treatment("c", TreatmentKind.Carbs, 30.0, 950),
            )
        val show = MarkShow.KINDS.fold(MarkShow.ALL) { m, k -> m.with(k, MarkShow.POINT, false) }
        for (dark in listOf(false, true)) {
            val b = canvas(600, 120)
            TreatmentMarks.draw(
                Canvas(b),
                list,
                { t -> 30f + (t - (now - 1000)) / 1000f * 540f },
                30f,
                570f,
                90f,
                3f,
                dark,
                null,
                0f,
                0f,
                Color.BLACK,
                now,
                { t -> if (t.kind == TreatmentKind.Carbs) now - 100 else now + 600 },
                show,
            )
            assertTrue(maxAlpha(b) > 0)
            assertTrue("dark $dark: ${maxAlpha(b)}", maxAlpha(b) <= limit(TreatmentMarks.MUTE_ALPHA))
        }
    }

    @Test
    fun glucoseLineIsOneLayer() {
        val pal = GraphPalette.of(false)
        val b = canvas(360, 360)
        // a sharp peak (the round caps overlap past the dot) and a change of band (a segment over the previous one)
        GlucoseGraph.drawSegments(
            Canvas(b),
            listOf(
                GlucoseGraph.Segment(60f, 300f, 90f, 30f, pal.high),
                GlucoseGraph.Segment(90f, 30f, 120f, 300f, pal.high),
                GlucoseGraph.Segment(120f, 300f, 240f, 180f, pal.tight),
            ),
            1.6f * 3,
        )
        assertTrue("${maxAlpha(b)}", maxAlpha(b) <= limit(GlucoseGraph.LINE_ALPHA))
    }

    /** The ink's middle (bounding box of what is drawn more than about a third). */
    private fun inkCentre(b: Bitmap): Pair<Float, Float> {
        var x0 = Int.MAX_VALUE
        var x1 = -1
        var y0 = Int.MAX_VALUE
        var y1 = -1
        for (y in 0 until b.height) {
            for (x in 0 until b.width) {
                if (b.getPixel(x, y) ushr 24 > 96) {
                    x0 = minOf(x0, x)
                    x1 = maxOf(x1, x)
                    y0 = minOf(y0, y)
                    y1 = maxOf(y1, y)
                }
            }
        }
        return (x0 + x1 + 1) / 2f to (y0 + y1 + 1) / 2f
    }

    @Test
    fun iconsAreCentredByTheirInk() {
        // the "Now" pill's arrow, a mark centred on its point
        val now = canvas(180, 180)
        TreatmentMarks.marker(Canvas(now), "now", 90f, 90f, 30f, Color.BLACK)
        val (nx, ny) = inkCentre(now)
        assertEquals("now x", 90f, nx, 1.5f)
        assertEquals("now y", 90f, ny, 1.5f)
        // a symbol drawn off its 960 box's middle (ink 100…500 × -900…-500) still lands centred in its box
        val off = PathParser.createPathFromPathData("M100-900h400v400H100Z")
        for (path: Path in listOf(off, Glyphs.noReadings)) {
            val b = canvas(180, 180)
            Glyphs.drawCentred(Canvas(b), path, RectF(30f, 30f, 150f, 150f), 120f, Color.BLACK)
            val (x, y) = inkCentre(b)
            assertEquals("x", 90f, x, 1.5f)
            assertEquals("y", 90f, y, 1.5f)
        }
    }
}
