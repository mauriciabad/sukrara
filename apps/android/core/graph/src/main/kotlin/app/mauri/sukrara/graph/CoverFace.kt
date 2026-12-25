// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min

/**
 * Where each piece of the glucose stands on a cover ([GlucoseCover]), one per drawing. Everything is laid out in units of a
 * hundredth of a square frame's side: the whole cover, the middle square of the tall one, or the part of the square that
 * survives every crop. A current value is drawn as large as the look allows, in the text, ink and arrow that
 * `GlucoseCard.face` decides, with its reading's time; one that is old, and whatever stands in its place, is the card's own
 * value part, smaller, so that it never is the biggest thing on the cover.
 */
internal class CoverFace(
    private val cv: Canvas,
    private val w: Float,
    private val h: Float,
    model: CardModel,
    private val style: CardStyle,
    private val options: CoverOptions,
    private val shape: CoverShape,
    private val surface: CardSurface,
) {
    /** Without the rate under active insulin: too small to read in a car. */
    private val model = model.copy(pump = model.pump?.copy(rate = null))
    private val nowS = model.nowS
    private val latest = model.latest
    private val veiled = shape.veiled

    /** The frame: px per unit and its top left corner. */
    private val u = w * (if (shape == CoverShape.CROPPED) CROP else 1f) / 100
    private val left = if (shape == CoverShape.CROPPED) w * (1 - CROP) / 2 else 0f
    private val top =
        when (shape) {
            CoverShape.WHOLE -> 0f
            CoverShape.TALL -> (h - w) / 2
            CoverShape.CROPPED -> h * CROP_TOP
        }

    /** Px per dp of the pieces: the frame is a card [SIDE_DP] wide. */
    private val d = u * 100 / SIDE_DP

    /** What was laid out, in px of the whole cover. */
    val rec = CardLayout(surface, CardPart.ALL, style, w, h, w / SIDE_DP)

    private val look =
        GlucoseCard.face(
            latest,
            nowS,
            SensorBadge.look(model.sensor, nowS, latest?.t, model.words),
            surface,
            style.unit,
            model.words.locale,
        )
    private val bands = style.bands.sane()

    /** A value that isn't struck through: large and in its colour. */
    private val current = look.shown && !look.strike

    /** The reading's time, a fresh one's too (an old one's is in the card's own value part). */
    private val time = latest?.takeIf { current }?.let { Freshness.timeText(it.t, nowS) }

    private val slots = GlucoseCard.arranged(style, this.model, null, style.maxSlots, false, PALETTE).items

    /** The colour of the newest value's range: the number's, its arrow's and the newest dot's. */
    private val hue = if (current && latest != null) (if (veiled) VEILED else PALETTE).at(bands, latest.sgv) else OLD.inkSoft
    private val soft = if (veiled) Color.WHITE else PALETTE.inkSoft

    /** Draws it, after [darken] made the cover dark where it says. */
    fun draw(darken: (CoverShade) -> Unit) {
        val look = options.look
        when {
            shape == CoverShape.TALL -> {
                darken(veil(if (look == CoverLook.CORNER) TOP_ROWS else TALL_END))
                tall(look)
            }

            look == CoverLook.NUMBER -> {
                darken(if (veiled) veil(98f) else all())
                if (slots.size > 1) numberAndTwo() else number()
            }

            look == CoverLook.HALF && !veiled -> {
                darken(CoverShade(y(HALF_TOP - 1), h + u, 10 * u))
                half()
            }

            look == CoverLook.CORNER && !veiled -> {
                corner()
            }

            // the square that may be cropped and veiled: the lower half and the corner would stand under the car's title
            else -> {
                darken(if (veiled) veil(if (look == CoverLook.CORNER) TOP_ROWS else 97f) else all())
                rows(look)
            }
        }
    }

    private fun all() = CoverShade(-u, h + u, u)

    /** Dark from the cover's top to [end] units of the frame; the player's picture stays under them. */
    private fun veil(end: Float) = CoverShade(-u, y(end), 0.18f * w)

    private fun y(units: Float) = top + units * u

    /** A box of the frame, in px of the cover. */
    private fun box(
        x: Float,
        y: Float,
        w: Float,
        h: Float,
    ) = RectF(left + x * u, top + y * u, left + (x + w) * u, top + (y + h) * u)

    /** The number with its arrow and time on top; under them the mini graph or the graph, the metrics beside it. */
    private fun rows(look: CoverLook) {
        value(box(4f, 4f, 92f, if (current) 30f else OLD_H), arrow = 24f)
        time?.let { write(it, 4f, 44f, 8.5f, 63f) }
        if (look == CoverLook.CORNER) return
        val n = slots.size
        for (i in 0 until n) metric(i, box(71f, if (n == 1) 56f else 41f + 29 * i, 25f, 25f))
        chart(look, box(4f, CHART_TOP, if (n == 0) 92f else 63f, 95 - CHART_TOP))
    }

    /** The number alone on its row, as wide as the cover; under it the arrow, the mini graph and the metric. */
    private fun number() {
        time?.let { write(it, 6f, 17f, 12f, 88f) }
        val alone = slots.isEmpty()
        metric(0, box(69f, 70.5f, 26f, 26f))
        if (current) {
            value(box(4f, 25f, 92f, 41f))
            arrow(box(4.5f, 70f, 27f, 27f))
            mini(box(35f, 71f, if (alone) 60f else 30f, 25f))
        } else {
            value(box(6f, 26f, 88f, 36f))
            mini(box(6f, 71f, if (alone) 88f else 59f, 25f))
        }
    }

    /** With two metrics the arrow and the main one move over the number. */
    private fun numberAndTwo() {
        metric(0, box(if (current) 31f else 5f, 2.5f, 22f, 22f))
        metric(1, box(73f, 74f, 22f, 22f))
        time?.let { write(it, 57f, 17f, 8.5f, 38f, end = true) }
        if (current) {
            arrow(box(5f, 2.5f, 22f, 22f))
            value(box(4f, 28f, 92f, 41f))
        } else {
            value(box(6f, 32f, 88f, 34f))
        }
        mini(box(5f, 74f, 64f, 22f))
    }

    /** The lower half: the number, its arrow and time, the main metric beside them and the mini graph under them. */
    private fun half() {
        val room = if (slots.isEmpty()) 88f else 61.5f
        metric(0, box(70.5f, HALF_TOP + 3, 23.5f, 23.5f))
        value(box(6f, HALF_TOP + 1, room, if (current) 20f else 29f), arrow = 17f)
        time?.let { write(it, 6f, HALF_TOP + 29, 7f, room) }
        mini(box(6f, HALF_TOP + 32, 88f, 97 - (HALF_TOP + 32)))
    }

    /** The number, its arrow and time on a dark panel in the lower left corner, as wide as they are. */
    private fun corner() {
        val room = 82f
        val number = if (current) fitted(box(0f, 0f, room - CORNER_ARROW - ARROW_GAP, 22f)) else null
        val wide =
            when {
                number != null -> max(number.width / u + ARROW_GAP + CORNER_ARROW, 42f)
                look.shown -> 60f
                else -> room
            }
        val panel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PANEL }
        cv.drawRoundRect(box(4f, 56f, wide + 10, 40f), 9 * u, 9 * u, panel)
        value(box(9f, 60f, if (current) room else wide, if (current) 22f else 32f), arrow = CORNER_ARROW)
        time?.let { write(it, 9f, 91f, 7.5f, wide) }
    }

    /** The older card's: everything in the frame's upper [TALL_END] units, over the card's title. */
    private fun tall(look: CoverLook) {
        // the number has the row for itself, its arrow comes down beside the mini graph
        val big = look == CoverLook.NUMBER && current
        val number = if (big) 34f else 30f
        value(box(4f, 4f, 92f, if (current) number else OLD_H + 2), arrow = if (big) 0f else 24f)
        time?.let { write(it, 4f, number + 12.5f, 8f, 92f) }
        if (look == CoverLook.CORNER) return
        val from = number + 15.5f
        val high = TALL_END - 1 - from
        if (big) arrow(box(4f, from, high, high))
        val start = if (big) 4 + high + 3 else 4f
        // the app's graph needs its width more than a second metric does
        val n = if (look == CoverLook.GRAPH) min(slots.size, 1) else slots.size
        for (i in 0 until n) metric(i, box(96 - (n - i) * high - (n - 1 - i), from, high, high))
        val end = if (n == 0) 96f else 96 - n * high - (n - 1) - 3
        chart(look, box(start, from, end - start, high))
    }

    /** The value in [box]: a current one large, its [arrow] (units; 0 = it stands elsewhere) after it; else the card's part. */
    private fun value(
        box: RectF,
        arrow: Float = 0f,
    ) {
        if (!current) {
            // an old number in the card's own quieter grey; the words that take its place are read under the veil too
            part(CardPart.VALUE, box, model, if (look.shown) OLD else PALETTE.copy(inkSoft = soft))
            return
        }
        val room = if (arrow > 0) box.width() - (arrow + ARROW_GAP) * u else box.width()
        val n = fitted(RectF(box.left, box.top, box.left + room, box.bottom))
        val bottom = box.centerY() + n.height / 2
        cv.drawText(n.text, box.left - n.lead, bottom - n.under, n.paint)
        rec.add("value.number", RectF(box.left, bottom - n.height, box.left + n.width, bottom), n.text)
        if (arrow <= 0) return
        val x = box.left + n.width + ARROW_GAP * u
        val half = arrow * u / 2
        arrow(RectF(x, box.centerY() - half, x + 2 * half, box.centerY() + half))
    }

    /**
     * A number as it is written: its ink's [width] and its digits' [height], the paint's own space before the first one
     * ([lead]) and how far they reach under the baseline ([under]).
     */
    private class Number(
        val text: String,
        val paint: Paint,
        val width: Float,
        val height: Float,
        val lead: Float,
        val under: Float,
    )

    /**
     * The number as tall as [box], in the card's face. What is too wide for it ("288", "10.4") gets narrower digits first,
     * down to [NARROWEST] of theirs (still wider than half their height, as ISO 15008 asks of a car's display), then
     * smaller ones: no digit is ever cut.
     */
    private fun fitted(box: RectF): Number {
        val text = look.text.orEmpty()
        val paint = ValueGlyphs.numberPaint(hue, box.height() / ValueGlyphs.CAP)
        val digits = Rect().also { paint.getTextBounds(DIGITS, 0, DIGITS.length, it) }
        paint.textSize *= box.height() / digits.height()
        val r = Rect()

        fun measured(): Float {
            paint.getTextBounds(text, 0, text.length, r)
            return r.width().toFloat()
        }
        val fit = box.width() / max(1f, measured())
        if (fit < 1) {
            paint.textScaleX = max(NARROWEST, fit)
            if (fit < NARROWEST) paint.textSize *= fit / NARROWEST
            // rounding to whole pixels: never wider than its room
            while (measured() > box.width() && paint.textSize > 1) paint.textSize *= 0.99f
        }
        paint.getTextBounds(DIGITS, 0, DIGITS.length, digits)
        return Number(text, paint, r.width().toFloat(), digits.height().toFloat(), r.left.toFloat(), digits.bottom.toFloat())
    }

    /** The trend in [box], as the card draws it: the arrow in the person's style, or the "no trend" ring. */
    private fun arrow(box: RectF) {
        val band = look.band.takeIf { look.trend == TrendMark.ARROW }
        val rate = look.rate.takeIf { band != null }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hue }
        cv.save()
        cv.translate(box.centerX(), box.centerY())
        ValueGlyphs.mark(cv, rate, band, style.arrows, box.width(), paint)
        cv.restore()
        rec.add("value.trend", box, if (band != null) TrendAngle.layoutInfo(band, style.arrows) else "ring")
    }

    /** [text] from [x], or to the end of its [room] ([end]), its baseline at [y]: [size] tall, smaller if it doesn't fit (units). */
    private fun write(
        text: String,
        x: Float,
        y: Float,
        size: Float,
        room: Float,
        end: Boolean = false,
    ) {
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = soft
                textSize = size * u
                typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            }
        paint.textSize *= min(1f, room * u / paint.measureText(text))
        val wide = paint.measureText(text)
        val at = left + x * u + if (end) room * u - wide else 0f
        val base = top + y * u
        cv.drawText(text, at, base, paint)
        rec.add("value.time", RectF(at, base - paint.textSize * ValueGlyphs.CAP, at + wide, base))
        rec.add("time.text", info = text)
    }

    /** The [i]th metric as the card's slot; nothing when there are fewer. */
    private fun metric(
        i: Int,
        box: RectF,
    ) {
        val item = slots.getOrNull(i) ?: return
        Slots.draw(cv, item, box.centerX(), box.centerY(), box.width() / 2, nowS, PALETTE, d, model.words, null, rec)
        rec.add("slot", box, Slots.describe(item, i == Slots.mainIndex(slots), null), exact = true)
    }

    /** The app's graph, or the mini graph, in [box]. Under the veil the graph has no labels to read. */
    private fun chart(
        look: CoverLook,
        box: RectF,
    ) {
        if (look != CoverLook.GRAPH) {
            mini(box)
            return
        }
        // without the labels' column its newest dot needs room of its own
        if (veiled) box.right -= DOT_ROOM_DP * d
        val dim = if (current) 1f else Freshness.AgeMark.DIM_ALPHA
        cv.oneLayer((255 * dim).toInt()) {
            part(
                CardPart.GRAPH,
                box,
                model.copy(pump = null),
                PALETTE,
                style.copy(graph = style.graph?.copy(axisLabels = !veiled)),
            )
        }
    }

    private fun mini(box: RectF) {
        if (!look.fresh.showGraph) return
        val words = model.words
        val labels =
            MiniGraph.Labels(
                LABEL_DP * d,
                limit = { style.unit.text(it, words.locale) },
                ago = { words.shortDuration(it) },
            )
        MiniGraph.draw(
            cv,
            box,
            model.readings,
            nowS,
            bands,
            old = !current,
            trend = look.trend == TrendMark.ARROW,
            MiniGraph.Inks(
                line = if (veiled) Color.WHITE else PALETTE.ink,
                limits = soft,
                band = ColorUtils.setAlphaComponent(PALETTE.tight, if (veiled) 0x73 else 0x29),
                dot = hue,
            ),
            d,
            labels.takeIf { options.labels && !veiled },
            rec,
        )
    }

    /** One [part] of the card in [box]; what it laid out goes into [rec] where it stands on the cover. */
    private fun part(
        part: CardPart,
        box: RectF,
        model: CardModel,
        palette: GraphPalette,
        style: CardStyle = this.style,
    ) {
        cv.save()
        cv.translate(box.left, box.top)
        val laid = GlucoseCard.draw(cv, box.width(), box.height(), model, style, palette, d, surface, part)
        cv.restore()
        for (e in laid.elements) {
            val at = e.box?.let { RectF(it).apply { offset(box.left, box.top) } }
            rec.add(e.name, at, e.info, e.exact)
        }
    }

    companion object {
        /** The frame is a card this wide, dp: what the card's own parts are sized by. */
        const val SIDE_DP = 140f

        /** [CoverShape.CROPPED]'s frame: the share of the width that every crop leaves, and where it starts down the height. */
        private const val CROP = 0.54f
        private const val CROP_TOP = 0.05f

        /** Units of the frame: where the lower half begins, and where [CoverShape.TALL]'s glucose, or its number alone, ends. */
        private const val HALF_TOP = 45f
        private const val TALL_END = 65f
        private const val TOP_ROWS = 46f

        /** The place of an old value with its time, and the top of the chart under it. */
        private const val OLD_H = 37f
        private const val CHART_TOP = 47f

        private const val ARROW_GAP = 3f
        private const val CORNER_ARROW = 17f

        /** Every digit: what a number's height is measured on, so that it doesn't change with the value. */
        private const val DIGITS = "0123456789"

        /** The narrowest a number's digits get, as a share of their own width. */
        private const val NARROWEST = 0.8f

        /** The axis labels' size, the graph's own, and the room its newest dot needs past an unlabelled plot. */
        private const val LABEL_DP = 10f
        private const val DOT_ROOM_DP = 5f

        /** The corner's panel: every range's colour keeps 3:1 on it, over a white cover too. */
        private const val PANEL = 0xF20F0F12.toInt()

        /**
         * The card's dark palette over a cover: no ground of its own, and stronger greys (the Mac's *Increase contrast*), since
         * the cover shows through. [OLD]: an old value's, in the card's own quieter grey.
         */
        internal val PALETTE = GraphPalette.DARK.copy(bg = 0, inkSoft = 0xFFD8D8DC.toInt(), grid = 0xFF7C7C82.toInt())
        internal val OLD = PALETTE.copy(inkSoft = GraphPalette.DARK.inkSoft)

        /**
         * The ranges' colours under the older card's veil, which leaves white 2.9:1 on black and the app's own very low 1.5.
         * The reds, the orange and the magenta are lightened until they are read as well as the app's green and amber (2.1:1
         * and more), not further: a lighter red is no longer red there. Very low stays the deeper red, low is the lighter one.
         */
        internal val VEILED =
            PALETTE.copy(
                veryLow = 0xFFFF9DA5.toInt(),
                low = 0xFFFFB0AF.toInt(),
                veryHigh = 0xFFFF9A5A.toInt(),
                extremelyHigh = 0xFFF78FEA.toInt(),
            )

        /** Where [rows] puts the parts the card itself draws, on a square cover [w] px wide with an old reading and two metrics. */
        fun cardBoxes(w: Float): List<Pair<CardPart, RectF>> {
            val u = w / 100
            return listOf(
                CardPart.VALUE to RectF(4 * u, 4 * u, 96 * u, (4 + OLD_H) * u),
                CardPart.GRAPH to RectF(4 * u, CHART_TOP * u, 67 * u, 95 * u),
            )
        }
    }
}
