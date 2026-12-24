// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingHistory
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.graph.CardModel
import app.mauri.sukrara.graph.CardSurface
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.CoverShape
import app.mauri.sukrara.graph.GlucoseCover
import app.mauri.sukrara.graph.GraphPalette
import app.mauri.sukrara.graph.PumpCard
import app.mauri.sukrara.graph.cardModelOf
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.MetricsCache
import app.mauri.sukrara.graph.stats.toPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** [CoverPainter] with THE card's renderer ([GlucoseCover]). [one] runs one drawing at a time. */
internal class GlucosePainter(
    private val context: Context,
    private val clock: Clock,
    private val one: CoroutineDispatcher,
) : CoverPainter {
    /** The last request's days as points: a song skipped doesn't count them again. On [one] only. */
    private var counted: Counted? = null

    private class Counted(
        val stored: List<Reading>,
        val live: List<Reading>,
        val points: List<GlucosePoint>,
    )

    private fun points(r: CoverRequest): List<GlucosePoint> {
        counted?.let { if (it.stored === r.stored && it.live === r.glucose.recent) return it.points }
        val points = ReadingHistory.join(r.stored, r.glucose.recent).map { it.toPoint() }
        counted = Counted(r.stored, r.glucose.recent, points)
        return points
    }

    @Suppress("TooGenericExceptionCaught") // out of memory too: no cover is worth the alerts beside it
    override suspend fun paint(request: CoverRequest): Covers? =
        withContext(one) {
            try {
                draw(request)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Survived.report("car cover", e)
                null
            }
        }

    private fun draw(r: CoverRequest): Covers {
        r.letter?.let { l -> return letter(l).let { Covers(it, it, accent = null) } }
        val own = r.song?.cover ?: DARK
        if (!r.hasGlucose) return Covers(own, own, accent = null)
        val model = model(r)

        fun glucose(shape: CoverShape) = image(r, model, shape)
        val address = if (r.faces.address == Face.Glucose) glucose(r.cover.shape) else own
        val bitmap =
            when {
                r.faces.bitmap == Face.Plain -> own

                // the car's own screens show it whole
                r.cover.shape == CoverShape.WHOLE && r.faces.address == Face.Glucose -> address

                else -> glucose(CoverShape.WHOLE)
            }
        val accent = if (r.faces.address == Face.Glucose) GlucoseCover.accent(model, r.config) else null
        return Covers(address, bitmap, accent)
    }

    private fun image(
        r: CoverRequest,
        model: CardModel,
        shape: CoverShape,
    ): Bitmap = GlucoseCover.image(r.song?.cover, model, r.config, r.cover.options, shape, surface = CardSurface.MUSIC_COVER)

    private fun model(r: CoverRequest): CardModel {
        val now = clock.now()
        val s = now.epochSecond
        return cardModelOf(
            r.glucose,
            r.treatments,
            now,
            CardWords.of(context.resources),
            if (r.cover.options.metrics > 0) MetricsCache(points(r), s, r.older) else null,
            PumpCard.forCard(r.pump, s, r.treatments, r.config.pumpParams()),
        )
    }

    /** The parked check's picture: one large letter, nothing that could be taken for glucose. */
    private fun letter(l: Char): Bitmap {
        val px = GlucoseCover.WIDTH
        val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
                textSize = px * LETTER
            }
        Canvas(bmp).run {
            drawColor(GraphPalette.DARK.bg)
            drawText(l.toString(), px / 2f, px / 2f - (paint.ascent() + paint.descent()) / 2, paint)
        }
        return bmp
    }

    private companion object {
        /** The letter's size, of the cover's height. */
        const val LETTER = 0.6f
    }
}
