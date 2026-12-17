// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.guide

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.stats.Band
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow

/** A cover's ground: one colour running into another from corner to corner, deeper in the dark theme. */
internal enum class CoverGround(
    private val light: Pair<Color, Color>,
    private val dark: Pair<Color, Color>,
) {
    GREEN_TO_BLUE(Color(0xFF0F8F6A) to Color(0xFF1B5FC4), Color(0xFF0E4A3F) to Color(0xFF15305C)),
    ;

    fun brush(dark: Boolean): Brush = (if (dark) this.dark else light).let { (from, to) -> Brush.linearGradient(listOf(from, to)) }
}

/**
 * What a cover shows: one thing of the app drawn large, as an illustration, in a box of [WIDTH] × [HEIGHT] that the cover's
 * edges crop. Never a number: a person could take it for theirs. Its colours are the graph's for the dark, which stand out
 * on every [CoverGround].
 */
internal fun interface CoverMotif {
    fun draw(
        cv: Canvas,
        colours: GraphPalette,
    )

    companion object {
        const val WIDTH = 380f
        const val HEIGHT = 200f
    }
}

/**
 * The cover of a guide, the whole width of its place: a [motif] on a [ground]. A next guide's is one more of each, or the
 * same ground again. A picture only: TalkBack reads the guide's title.
 */
@Composable
internal fun GuideCover(
    ground: CoverGround,
    motif: CoverMotif,
    modifier: Modifier = Modifier,
) {
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    Canvas(modifier.fillMaxWidth().height(CoverMotif.HEIGHT.dp)) {
        drawRect(ground.brush(dark))
        val scale = max(size.width / CoverMotif.WIDTH, size.height / CoverMotif.HEIGHT)
        drawIntoCanvas {
            val cv = it.nativeCanvas
            cv.save()
            cv.clipRect(0f, 0f, size.width, size.height)
            cv.translate((size.width - CoverMotif.WIDTH * scale) / 2, (size.height - CoverMotif.HEIGHT * scale) / 2)
            cv.scale(scale, scale)
            motif.draw(cv, GraphPalette.of(true))
            cv.restore()
        }
    }
}

/** The time-in-range ring with the readings running through it, larger the nearer they come, over two soft hills. */
internal val ReadingsThroughRing =
    CoverMotif { cv, colours ->
        for (hill in HILLS) cv.drawPath(hill, fill(WHITE, HILL_ALPHA))
        val (behind, before) = READINGS.partition { it.x < CoverMotif.WIDTH / 2 }
        for (r in behind) cv.drawCircle(r.x, r.y, r.radius, fill(WHITE))
        val arc = { band: Band, paint: Paint ->
            val (from, sweep) = RING.getValue(band)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = RING_WIDTH
            cv.drawArc(RING_X - RING_R, RING_Y - RING_R, RING_X + RING_R, RING_Y + RING_R, from, sweep, false, paint)
        }
        cv.save()
        cv.translate(0f, 5f)
        for (band in RING.keys) arc(band, shadow(9f))
        cv.restore()
        for (band in RING.keys) arc(band, fill(colours.of(band)))
        for (r in before) cv.drawCircle(r.x, r.y + 4f, r.radius, shadow(5f))
        for (r in before) cv.drawCircle(r.x, r.y, r.radius, fill(WHITE))
    }

private const val WHITE = 0xFFFFFFFF.toInt()
private const val HILL_ALPHA = 30

private fun fill(
    colour: Int,
    alpha: Int = 255,
) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = colour
    this.alpha = alpha
}

private fun shadow(blur: Float) =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        alpha = 80
        maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
    }

private const val RING_X = 262f
private const val RING_Y = 120f
private const val RING_R = 124f
private const val RING_WIDTH = 38f

/** Each range's arc, degrees: where it starts and how far it goes, in the ring's own order from 12 o'clock. */
private val RING =
    mapOf(
        Band.TIGHT to (-90f to 190f),
        Band.TARGET to (107f to 107f),
        Band.LOW to (221f to 12f),
        Band.HIGH to (240f to 23f),
    )

private val HILLS =
    listOf(0f, 52f).map { down ->
        Path().apply {
            moveTo(0f, 124f + down)
            cubicTo(76f, 40f + down, 129f, 60f + down, 190f, 124f + down)
            cubicTo(251f, 188f + down, 304f, 200f + down, CoverMotif.WIDTH, 110f + down)
            lineTo(CoverMotif.WIDTH, CoverMotif.HEIGHT)
            lineTo(0f, CoverMotif.HEIGHT)
            close()
        }
    }

private class Reading(
    val x: Float,
    val y: Float,
    val radius: Float,
)

/** The readings along their curve, each as far from the one before as its size asks for. */
private val READINGS: List<Reading> =
    buildList {
        val curve = listOf(-38f, 160f, 46f, 204f, 76f, 40f, 152f, 68f, 220f, 92f, 236f, 184f, 304f, 124f, 342f, 90f, 353f, 60f, 392f, 12f)
        var lastX = curve[0]
        var lastY = curve[1]
        var gone = 0f
        for (part in 0 until 3) {
            for (step in 0 until STEPS) {
                val t = step / STEPS.toFloat()
                val x = bezier(curve, part * 6, t)
                val y = bezier(curve, part * 6 + 1, t)
                gone += hypot(x - lastX, y - lastY)
                lastX = x
                lastY = y
                if (gone >= (lastOrNull()?.radius ?: 0f) * 2.75f) {
                    add(Reading(x, y, 2.6f + 11f * (x / CoverMotif.WIDTH).coerceIn(0f, 1f).pow(1.5f)))
                    gone = 0f
                }
            }
        }
    }

private const val STEPS = 400

/** One coordinate of the cubic whose four points start at [i] of [curve] (x and y in turns). */
private fun bezier(
    curve: List<Float>,
    i: Int,
    t: Float,
): Float {
    val u = 1 - t
    return u * u * u * curve[i] + 3 * u * u * t * curve[i + 2] + 3 * u * t * t * curve[i + 4] + t * t * t * curve[i + 6]
}
