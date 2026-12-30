// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min

/** How the glucose stands on a car's screen ([CarPane]). */
enum class PaneLook(
    val key: String,
) {
    /** Sukrara's whole card, as its widget and its first page show it: number, metrics, graph. */
    CARD("card"),

    /** The number as large as it goes, the last 3 hours under it. */
    TRACE("trace"),

    /** [TRACE] on the range's own colour, as Sukrara's coloured notification: read from the corner of the eye. */
    COLOUR("colour"),

    /** Only the number, its arrow and its time. */
    NUMBER("number"),
    ;

    companion object {
        fun of(key: String?): PaneLook? = entries.firstOrNull { it.key == key }
    }
}

/**
 * The glucose on a piece of a car's screen of any size (#419, #420; a prototype). The value, its colour, arrow, freshness steps and the
 * graphs are the card's own (`GlucoseCard`, [MiniGraph]); here is only where each stands and how large, so that it is read from 75 cm.
 *
 * The reading's clock time is always there, a fresh one's too (as on a song's cover): a car may keep the last picture of a phone that is
 * gone, and then only the time tells.
 */
object CarPane {
    /**
     * Draws into the whole surface, [w] × [h] px; everything to read stands in [free] (what the car leaves uncovered), and on the right not
     * above [button] px from the top (where the car draws the template's round button; 0 = none). [ground]: the colour under it, null = the
     * card's own. [mark]: a word after the time ("demo").
     */
    fun draw(
        cv: Canvas,
        w: Float,
        h: Float,
        free: RectF,
        button: Float,
        model: CardModel,
        config: GraphConfig,
        look: PaneLook,
        dark: Boolean,
        ground: Int? = null,
        mark: String? = null,
    ): CardLayout = PaneFace(cv, w, h, free, button, model, config, look, dark, ground, mark).draw()
}

private class PaneFace(
    private val cv: Canvas,
    w: Float,
    h: Float,
    free: RectF,
    private val button: Float,
    private val model: CardModel,
    config: GraphConfig,
    private val look: PaneLook,
    private val dark: Boolean,
    ground: Int?,
    private val mark: String?,
) {
    private val pal = GraphPalette.of(dark)
    private val bands = config.bands.sane()
    private val latest = model.latest
    private val face = GlucoseCard.face(latest, model.nowS, null, CardSurface.MUSIC_COVER, config.unit, model.words.locale)

    /** A value that isn't struck through. */
    private val current = face.shown && !face.strike

    /** Under everything: in [PaneLook.COLOUR] the value's range, darker by night so that it doesn't glare. */
    private val base = ground ?: pal.bg
    private val under =
        when {
            look != PaneLook.COLOUR || !face.shown || latest == null -> base
            dark -> ColorUtils.blendARGB(NotificationCard.background(face, latest.sgv, config), Color.BLACK, NIGHT)
            else -> NotificationCard.background(face, latest.sgv, config)
        }
    private val coloured = under != base
    private val ink = if (coloured) NotificationCard.ink(under) else pal.ink
    private val soft = if (coloured) ColorUtils.blendARGB(under, ink, 0.85f) else pal.inkSoft
    private val hue = if (coloured || latest == null) ink else pal.at(bands, latest.sgv)

    /** Everything is measured by it: a hundredth of the free area's width, or of its height where that is the shorter one. */
    private val u = min(free.width(), free.height() * 1.2f) / 100
    private val inner = RectF(free).apply { inset(4 * u, 3 * u) }
    private val small = 4.8f * u

    /** The card's own parts, for a card that is this wide on a phone. */
    private val style =
        config.appPanelStyle().copy(
            badge = false,
            last = null,
            sensorTime = false,
            graph =
                config
                    .graphStyle(
                        CARD_HOURS,
                        GraphPlace.APP,
                    ).copy(treatments = false, pumpArea = false, pumpLine = emptySet(), pumpParts = emptySet()),
        )
    private val rec = CardLayout(CardSurface.MUSIC_COVER, CardPart.ALL, style, w, h, u)

    fun draw(): CardLayout {
        cv.drawColor(under)
        when {
            look == PaneLook.NUMBER -> alone()

            look == PaneLook.CARD -> card()

            inner.width() > 2.1f * inner.height() -> beside()

            // on a low, wide piece the number is large enough with less of the height, and the curve needs it more
            inner.width() > 1.5f * inner.height() -> stacked(0.36f)

            else -> stacked(0.44f)
        }
        return rec
    }

    /** The line of words on top, the number and its arrow, the last hours. */
    private fun stacked(share: Float) {
        val line = max(small * 1.45f, button - inner.top)
        val number = min(inner.height() * share, number(RectF(0f, 0f, inner.width(), inner.height()), draw = false).height())
        val gap = 3 * u
        val trace = min(inner.height() - line - number - 2 * gap, inner.width() * 0.8f)
        val rest = (inner.height() - line - number - 2 * gap - trace).coerceAtLeast(0f)
        // beside the car's button the words stay in its row; else everything is in the middle
        var y = inner.top + if (button > 0) 0f else rest / 2
        words(inner.left, y + line / 2, inner.width() - if (button > 0) button else 0f)
        y += line + gap + if (button > 0) rest / 2 else 0f
        value(RectF(inner.left, y, inner.right, y + number), centred = false)
        y += number + gap
        trace(RectF(inner.left, y, inner.right, y + trace))
    }

    /** A very wide, low piece: the number on the left, the last hours on the right. */
    private fun beside() {
        val half = inner.width() * 0.48f
        val line = small * 1.45f
        val h = min(inner.height() - line - 2 * u, inner.height() * 0.72f)
        val top = inner.centerY() - (h + line) / 2
        words(inner.left, top + line / 2, half)
        value(RectF(inner.left, top + line + u, inner.left + half, top + line + h), centred = false)
        trace(RectF(inner.left + half + 4 * u, max(inner.top, button), inner.right, inner.bottom))
    }

    /** The number in the middle, its time under it. */
    private fun alone() {
        val room = RectF(inner.left, max(inner.top, button), inner.right, inner.bottom)
        val line = small * 1.6f
        val number = min(room.height() - 2 * line, number(RectF(0f, 0f, room.width(), room.height()), draw = false).height())
        val top = room.centerY() - (number + line) / 2
        value(RectF(room.left, top, room.right, top + number), centred = true)
        words(room.left, top + number + 2 * u + line / 2, room.width(), centred = true)
    }

    /** Sukrara's whole card, as large as its widget is on a phone of this width. */
    private fun card() {
        val line = max(small * 1.45f, button - inner.top)
        words(inner.left, inner.top + line / 2, inner.width() - if (button > 0) button else 0f, time = !face.fresh.showTime)
        val area = RectF(inner.left, inner.top + line + 1.5f * u, inner.right, inner.bottom)
        area.bottom = min(area.bottom, area.top + area.width() * 1.35f)
        val wide = area.width() > area.height() * 0.8f
        val d = min(area.width() / if (wide) CARD_DP else CARD_DP / 2, area.height() / CARD_LOW_DP)
        part(CardPart.ALL, area, d, if (base == pal.bg) pal else pal.copy(bg = base))
    }

    /** The range in words when it isn't the good one (never by colour alone), the reading's time, [mark]. */
    private fun words(
        x: Float,
        middle: Float,
        room: Float,
        time: Boolean = current,
        centred: Boolean = false,
    ) {
        val range = latest?.takeIf { look != PaneLook.CARD }?.let { RangeState.shown(face, it.sgv, bands, null) }?.let(model.words::range)
        val rest = listOfNotNull(latest?.takeIf { time }?.let { Freshness.timeText(it.t, model.nowS) }, mark).joinToString("  ·  ")
        val bold = text(small * 1.15f, hue, 700)
        val plain = text(small, soft, 600)
        val gap = if (range != null && rest.isNotEmpty()) small * 0.6f else 0f

        fun wide() = (range?.let(bold::measureText) ?: 0f) + gap + plain.measureText(rest)
        val fit = min(1f, room / max(1f, wide()))
        bold.textSize *= fit
        plain.textSize *= fit
        var at = if (centred) x + (room - wide()) / 2 else x
        if (range != null) {
            cv.drawText(range, at, middle + bold.textSize * CAP / 2, bold)
            rec.add("value.range", RectF(at, middle - small, at + bold.measureText(range), middle + small), range)
            at += bold.measureText(range) + gap
        }
        cv.drawText(rest, at, middle + plain.textSize * CAP / 2, plain)
        rec.add("time.text", RectF(at, middle - small, at + plain.measureText(rest), middle + small), rest)
    }

    private fun text(
        size: Float,
        colour: Int,
        weight: Int,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colour
        textSize = size
        typeface = Typeface.create(Typeface.DEFAULT, weight, false)
    }

    /** A current value large in its colour; an old one, and the words in its place, as the card's own value part has them. */
    private fun value(
        box: RectF,
        centred: Boolean,
    ) {
        if (current) {
            number(box, draw = true, centred)
            return
        }
        // the part begins at its left edge: drawn apart, to find where it ends and put it in the middle
        val w = box.width().toInt()
        val h = box.height().toInt()
        if (w < 1 || h < 1) return
        val apart = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val old = pal.copy(inkSoft = soft)
        GlucoseCard
            .draw(
                Canvas(apart),
                w.toFloat(),
                h.toFloat(),
                model,
                style,
                old,
                h / VALUE_DP,
                rec.surface,
                CardPart.VALUE,
            ).elements
            .forEach { e ->
                rec.add(e.name, e.box?.let { RectF(it).apply { offset(box.left, box.top) } }, e.info, e.exact)
            }
        val end =
            if (centred) {
                (w - 1 downTo 0).firstOrNull { x -> (0 until h step 3).any { y -> Color.alpha(apart.getPixel(x, y)) > 0 } }
                    ?: w
            } else {
                w
            }
        cv.drawBitmap(apart, box.left + (w - end) / 2, box.top, null)
        apart.recycle()
    }

    /** The number in the card's face with its arrow after it, as large as [box] lets both; returns the place they take. */
    private fun number(
        box: RectF,
        draw: Boolean,
        centred: Boolean = false,
    ): RectF {
        // the room is measured for the widest one, so that nothing moves between 99 and 188
        val text = face.text?.takeIf { draw } ?: ValueGlyphs.REFERENCE
        val paint = ValueGlyphs.numberPaint(hue, 100f)
        val digits = Rect().also { paint.getTextBounds(DIGITS, 0, DIGITS.length, it) }
        val ink = Rect()

        fun size(high: Float) {
            paint.textSize = 100f * high / digits.height()
            paint.getTextBounds(text, 0, text.length, ink)
        }

        fun wide(high: Float) = ink.width() + high * (ARROW_GAP + ARROW)
        var high = box.height()
        size(high)
        if (wide(high) > box.width()) {
            high *= box.width() / wide(high) * 0.995f
            size(high)
        }
        val wide = wide(high)
        val left = if (centred) box.left + (box.width() - wide) / 2 else box.left
        val bottom = box.centerY() + high / 2
        val place = RectF(left, bottom - high, left + wide, bottom)
        if (!draw) return place
        cv.drawText(text, left - ink.left, bottom - digits.bottom * high / digits.height(), paint)
        rec.add("value.number", RectF(left, place.top, left + ink.width(), bottom), text)
        val band = face.band.takeIf { face.trend == TrendMark.ARROW }
        val mark = high * ARROW
        cv.save()
        cv.translate(place.right - mark / 2, place.centerY())
        ValueGlyphs.mark(
            cv,
            face.rate.takeIf { band != null },
            band,
            style.arrows,
            mark,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hue },
        )
        cv.restore()
        rec.add("value.trend", RectF(place.right - mark, place.centerY() - mark / 2, place.right, place.centerY() + mark / 2))
        return place
    }

    /** The last 3 hours, the last one widest, between the range's limits. */
    private fun trace(box: RectF) {
        if (!face.fresh.showGraph || box.height() < 8 * u) return
        val words = model.words
        MiniGraph.draw(
            cv,
            box,
            model.readings,
            model.nowS,
            bands,
            old = !current,
            trend = face.trend == TrendMark.ARROW,
            MiniGraph.Inks(
                line = ink,
                limits = soft,
                band = ColorUtils.setAlphaComponent(if (coloured) ink else pal.tight, if (coloured) 0x26 else 0x29),
                dot = if (current) hue else soft,
            ),
            u / 2,
            MiniGraph.Labels(small * 0.95f, limit = { style.unit.text(it, words.locale) }, ago = { words.shortDuration(it) }),
            rec,
        )
    }

    private fun part(
        part: CardPart,
        box: RectF,
        d: Float,
        palette: GraphPalette,
    ) {
        cv.save()
        cv.translate(box.left, box.top)
        val laid = GlucoseCard.draw(cv, box.width(), box.height(), model, style, palette, d, rec.surface, part)
        cv.restore()
        for (e in laid.elements) rec.add(e.name, e.box?.let { RectF(it).apply { offset(box.left, box.top) } }, e.info, e.exact)
    }

    private companion object {
        const val DIGITS = "0123456789"
        const val CAP = 0.72f

        /** The card's own proportions, as shares of the number's height. */
        const val ARROW_GAP = ValueGlyphs.MARK_GAP / ValueGlyphs.CAP
        const val ARROW = ValueGlyphs.MARK_BOX / ValueGlyphs.CAP

        /** The card's graph shows this many hours: a drive and the meal before it. */
        const val CARD_HOURS = 6

        /** The card is drawn as one this wide on a phone (a narrow one half of it), and never lower than this. */
        const val CARD_DP = 380f
        const val CARD_LOW_DP = 200f

        /** The value part's height on a phone when its words fill it. */
        const val VALUE_DP = 90f

        /** How much black the range's colour gets by night. */
        const val NIGHT = 0.42f
    }
}
