// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import app.mauri.sukrara.graph.stats.Bands
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The value's place on a card: the number + trend arrow and under it the late time and / or the status pill (a fresh
 * reading shows no time at all: the PoC's look, #181); or, instead of a value, the warm-up, "Sensor ended" with its "Replace sensor" pill (once an ended sensor's readings
 * stop; until then the value with the "Ended · Replace sensor" pill), or "No reading since" with the "no readings"
 * icon. One per [GlucoseCard.draw] call.
 */
internal class ValueFace(
    private val model: CardModel,
    private val fr: Freshness,
    private val bands: Bands,
    private val pal: GraphPalette,
    private val d: Float,
    private val sensor: SensorBadge.Look?,
    private val rec: CardLayout,
    private val motion: CardMotion?,
) {
    private val w = model.words
    private val nowS = model.nowS

    /** What the pills sit on ([CardStyle.ground]; null = the palette's surface). */
    private val ground = rec.style.ground

    companion object {
        /** The largest a warming-up sensor's words are drawn (dp): the size of "Sensor ended", never a value's. */
        const val WARMUP_TEXT_DP = 20f

        /** The stacked warm-up's disc: at most this large (dp), this share of the box's width, ≥ this many times its words. */
        const val WARMUP_RING_DP = 84f
        const val WARMUP_RING_SHARE = 0.5f
        const val WARMUP_STACK_RING = 1.6f

        /** The stacked warm-up's words never smaller than this (dp), nor in a box this many times wider than tall. */
        const val WARMUP_MIN_DP = 6f
        const val WARMUP_WIDE = 3f

        /** The row's disc spans the words and the line under them only from this many times the words' size. */
        const val WARMUP_RING_ROW = 1.6f

        /** With a pill the number keeps at least this share of its size without it (contracts/graph "The value with a pill"). */
        const val PILL_KEEP = 0.85f

        /** A row under the number only while the number's box keeps this height (dp; as before #36). */
        const val MIN_ROW_NUMBER_DP = 26f

        /** A pill row's gap under the number's baseline, in pill heights (digits have no descent). */
        const val ROW_GAP = 0.15f
    }

    /** Draw into [box] with the status pill [look] (null = none) and the value in [ink] (null = its range colour). */
    fun draw(
        cv: Canvas,
        box: RectF,
        look: StatusBadge.Look?,
        ink: Int?,
    ) {
        val small =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ink ?: pal.inkSoft
                textSize = max(11 * d, box.height() * 0.17f)
            }
        val face = GlucoseCard.face(model.latest, nowS, sensor, rec.surface, rec.style.unit, w.locale)
        when (face.state) {
            GlucoseLook.State.WARMING_UP -> {
                drawWarmup(cv, box, checkNotNull(sensor), small)
            }

            // an ended sensor says so once its last value is old, instead of "No reading since" (not an error)
            GlucoseLook.State.ENDED -> {
                drawEnded(cv, box, face.renew)
            }

            GlucoseLook.State.NO_READINGS, GlucoseLook.State.NONE -> {
                drawNone(cv, box, face, small)
            }

            // a sensor past its end that still sends, or has just ended: the value, and its pill when no alert's takes the place
            GlucoseLook.State.VALUE -> {
                drawNumber(
                    cv,
                    box,
                    face,
                    look ?: StatusBadge.sensor(face, w, verb = rec.surface == CardSurface.NOTIFICATION),
                    ink,
                    small,
                )
            }
        }
    }

    /** "Sensor ended" in the secondary colour and under it the "Replace sensor" pill (icon-only beside it when short). */
    private fun drawEnded(
        cv: Canvas,
        box: RectF,
        renew: SensorRenew,
    ) {
        val pill = StatusBadge.replaceSensor(w, renew)
        val badgeH = (box.height() * 0.24f).coerceIn(14 * d, 24 * d)
        val row = box.height() - badgeH * 1.25f >= 20 * d
        val textBox = if (row) RectF(box.left, box.top, box.right, box.bottom - badgeH * 1.25f) else box
        val p =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.inkSoft
                typeface = Typeface.create(Typeface.DEFAULT, 600, false)
                textSize = min(textBox.height() * 0.5f, 20 * d)
            }
        val iconRoom = if (row) 0f else badgeH * 1.3f

        // the checkered flag before the words: the status bar's "sensor ended" glyph
        fun flagW() = p.textSize * 1.25f
        val tw = p.measureText(w.sensorEnded) + flagW()
        if (tw > box.width() - iconRoom) p.textSize *= ((box.width() - iconRoom) / tw).coerceAtLeast(0.45f)
        val base = textBox.centerY() + p.textSize * 0.36f
        val fs = p.textSize * 1.2f
        val flagTop = base - p.textSize * 0.72f - (fs - p.textSize * 0.72f) / 2
        SensorBadge.flag(cv, RectF(box.left - fs * 0.2f, flagTop, box.left + fs * 0.8f, flagTop + fs), fs, pal.inkSoft)
        val textW = flagW() + p.measureText(w.sensorEnded)
        cv.drawText(w.sensorEnded, box.left + flagW(), base, p)
        rec.add("value.ended", RectF(box.left, textBox.top, box.left + textW, textBox.bottom))
        if (row) {
            val top = textBox.bottom + badgeH * 0.25f
            val pw = StatusBadge.draw(cv, box.left, top, badgeH, box.width(), pill, pal.dark, ground)
            rec.add("value.pill", RectF(box.left, top, box.left + pw, top + badgeH), "[row]")
        } else {
            val x = box.left + textW + badgeH * 0.3f
            if (x + badgeH <= box.right) {
                StatusBadge.draw(cv, x, box.centerY() - badgeH / 2, badgeH, badgeH, pill, pal.dark, ground)
                rec.add("value.pill", RectF(x, box.centerY() - badgeH / 2, x + badgeH, box.centerY() + badgeH / 2), "[icon]")
            } else {
                rec.add("value.pill", info = "(no room)")
            }
        }
    }

    /**
     * A new sensor warming up, labelled so it can never pass for a value (#27): the sensor's disc filling over the warm-up
     * and "Warming up · 42m" ("Almost ready" past the warm-up's end; "Warming up" alone, the disc empty, when the source
     * doesn't say until when) at the size of "Sensor ended" (at most
     * [WARMUP_TEXT_DP], never the number's), with "Ready at 19:45" / "Waiting for the first reading" under it when
     * there is room. Two layouts (#226, the owner: "left aligned … not artistic nor information hierarchy"):
     * - **stacked**, wherever it fits (every widget, the lock screen; the owner: small widgets "should center too"): the
     *   disc at least [WARMUP_STACK_RING] times the words' size, as large as the box lets it (at most [WARMUP_RING_DP],
     *   the share [WARMUP_RING_SHARE] of its width) with the words centred under it, the group centred in the box: the
     *   sensor filling up is the picture, the time left its caption;
     * - **row**, in a wide, short box (the app's card beside its rings: [WARMUP_WIDE]) or one too small to stack: the
     *   disc as tall as the words and the line under them, the lines left-aligned beside it, the group centred in the
     *   box. A box too narrow for one line puts the time left on its own line under the words, at the same size.
     */
    private fun drawWarmup(
        cv: Canvas,
        box: RectF,
        look: SensorBadge.Look,
        small: Paint,
    ) {
        val s = look.warmup ?: return
        val waiting = look.waiting(nowS)
        val title = look.warmupTitle(nowS, w)
        val line = look.warmupLine(nowS, w)
        val p =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.inkSoft
                typeface = Typeface.create(Typeface.DEFAULT, 600, false)
            }
        val sub = Paint(small).apply { textSize = min(small.textSize, 15 * d) }
        if (drawWarmupStacked(cv, box, look, s, title, line, waiting, p, sub)) return
        val subH = sub.textSize * 1.3f
        val under = line?.takeIf { box.height() - subH >= 20 * d }
        val withSub = under != null
        val textBox = if (withSub) RectF(box.left, box.top, box.right, box.bottom - subH) else box
        p.textSize = min(textBox.height() * 0.5f, WARMUP_TEXT_DP * d)

        // the disc before the words, as the flag before "Sensor ended" (its smallest: one line tall)
        fun iconW() = p.textSize * 1.3f
        val one = iconW() + p.measureText(title)
        val lines =
            if (one <= box.width() || waiting || s.isEmpty() || box.width() / one >= 0.6f) {
                if (one > box.width()) p.textSize *= (box.width() / one).coerceAtLeast(0.45f)
                listOf(title)
            } else {
                // two lines: the words, then the time left under them (never alone at a bigger size)
                p.textSize = min(textBox.height() / 2.6f, WARMUP_TEXT_DP * d)
                val widest = iconW() + max(p.measureText(w.warmingUp), p.measureText(s))
                if (widest > box.width()) p.textSize *= (box.width() / widest).coerceAtLeast(0.45f)
                listOf(w.warmingUp, s)
            }
        val lh = p.textSize * 1.25f
        val textW = lines.maxOf { p.measureText(it) }
        val gap = p.textSize * 0.3f
        // the disc as tall as the group it heads (the words and the line under them), in the room the words leave; where
        // that leaves it hardly larger than a line, the small disc beside the first line
        val groupH0 = lines.size * lh + if (withSub) sub.textSize * 1.3f else 0f
        val tall = min(groupH0 * 0.9f, box.width() - textW - gap)
        val big = tall >= p.textSize * WARMUP_RING_ROW
        val ds = if (big) tall else p.textSize * 1.05f
        val indent = if (big) ds + gap else iconW()
        val room = box.width() - indent
        if (under != null && sub.measureText(under) > room) sub.textSize *= room / sub.measureText(under)
        // the disc and its lines as one group, centred in the box (#226, the owner: small widgets "should center too")
        val groupW = indent + max(textW, if (under != null) sub.measureText(under) else 0f)
        val left = box.left + ((box.width() - groupW) / 2).coerceAtLeast(0f)
        val x = left + indent
        val groupH = lines.size * lh + if (withSub) sub.textSize * 1.3f else 0f
        val top = box.centerY() - groupH / 2
        val base = top + lh / 2 + p.textSize * 0.36f
        val discY = if (big) top + groupH / 2 - ds / 2 else base - p.textSize * 0.36f - ds / 2
        SensorBadge.disc(cv, left, discY, ds, look, pal)
        lines.forEachIndexed { i, t -> cv.drawText(t, x, base + i * lh, p) }
        rec.add("value.warmup", RectF(left, base - p.textSize, x + textW, base), s)
        rec.add("value.warmup.text", info = title)
        if (under != null) {
            cv.drawText(under, x, top + lines.size * lh + sub.textSize * 1.05f, sub)
            if (!waiting) rec.add("time.text", info = under)
        }
    }

    /**
     * The stacked warm-up ([drawWarmup]), sized to the box: the words on one line or as "Warming up" over "42m", with or
     * without the line under them, whichever keeps them largest (the line kept while the words stay at least
     * [WARMUP_MIN_DP]); the disc takes the height left. false = a wide, short box ([WARMUP_WIDE]) or no fit.
     */
    private fun drawWarmupStacked(
        cv: Canvas,
        box: RectF,
        look: SensorBadge.Look,
        s: String,
        title: String,
        line: String?,
        waiting: Boolean,
        p: Paint,
        sub: Paint,
    ): Boolean {
        if (box.width() >= box.height() * WARMUP_WIDE) return false
        val max = WARMUP_TEXT_DP * d
        p.textSize = max
        // the line under the words keeps its share of their size
        val subShare = sub.textSize / max
        val subUnit = sub.measureText(line.orEmpty()) / sub.textSize * subShare
        val options = if (waiting || s.isEmpty()) listOf(listOf(title)) else listOf(listOf(title), listOf(w.warmingUp, s))

        fun size(
            lines: List<String>,
            withSub: Boolean,
        ): Float {
            val wUnit = lines.maxOf { p.measureText(it) } / max
            val hUnit = lines.size * 1.2f + 0.5f + WARMUP_STACK_RING + if (withSub) subShare * 1.45f else 0f
            return minOf(max, box.width() / wUnit, box.height() / hUnit, if (withSub) box.width() / subUnit else Float.MAX_VALUE)
        }
        val (lines, withSub, t) =
            listOfNotNull(true.takeIf { line != null }, false)
                .firstNotNullOfOrNull { withSub ->
                    options
                        .map { Triple(it, withSub, size(it, withSub)) }
                        .maxByOrNull { it.third }
                        ?.takeIf { it.third >= WARMUP_MIN_DP * d }
                } ?: return false
        p.textSize = t
        sub.textSize = t * subShare
        val lh = t * 1.2f
        val gap = t * 0.5f
        val textH = lines.size * lh + if (withSub) sub.textSize * 1.45f else 0f
        val ring = minOf(box.height() - textH - gap, box.width() * WARMUP_RING_SHARE, WARMUP_RING_DP * d)
        val top = box.centerY() - (ring + gap + textH) / 2
        val cx = box.centerX()
        SensorBadge.disc(cv, cx - ring / 2, top, ring, look, pal)
        val base = top + ring + gap + t * 0.9f
        lines.forEachIndexed { i, l -> cv.drawText(l, cx - p.measureText(l) / 2, base + i * lh, p) }
        val titleW = p.measureText(lines.first())
        rec.add("value.warmup", RectF(cx - titleW / 2, base - t, cx + titleW / 2, base), s)
        rec.add("value.warmup.text", info = title)
        if (withSub && line != null) {
            cv.drawText(line, cx - sub.measureText(line) / 2, base + (lines.size - 1) * lh + sub.textSize * 1.45f, sub)
            if (!waiting) rec.add("time.text", info = line)
        }
        return true
    }

    /** No reading yet / none for 20 min: the "no readings" icon (only with a last reading) and the words. */
    private fun drawNone(
        cv: Canvas,
        box: RectF,
        face: GlucoseLook,
        small: Paint,
    ) {
        val r = model.latest
        val big =
            Paint(small).apply {
                textSize = min(box.height() * 0.26f, 20 * d)
                typeface =
                    Typeface.create(Typeface.DEFAULT, 600, false)
            }
        // LibreView's maintenance: what is happening and until when, instead of "No reading since" (the chart keeps the
        // last reading's time)
        val pause = model.pause?.takeIf { r != null && face.state == GlucoseLook.State.NO_READINGS }?.let(w::pauseLines)
        val line1 = pause?.first() ?: if (r == null) w.noReadingsYet else w.noReadingSince
        val line2 = if (pause != null) pause.getOrNull(1) else r?.let { Freshness.timeText(it.t, nowS) }

        fun iconW() = if (r != null) big.textSize * (2.1f + 0.35f) else 0f
        val widest = listOfNotNull(line1, line2).maxOf { big.measureText(it) }
        if (widest + iconW() > box.width() - 8 * d && widest > 0) big.textSize *= max(0.4f, (box.width() - 8 * d) / (widest + iconW()))
        val y = box.centerY() - if (line2 == null) -big.textSize / 3 else big.textSize * 0.15f
        val icon = if (r != null) big.textSize * 2.1f else 0f
        val iconTop = y - big.textSize * 0.95f
        if (r !=
            null
        ) {
            Glyphs.drawCentred(cv, Glyphs.noReadings, RectF(box.left, iconTop, box.left + icon, iconTop + icon), icon, pal.inkSoft)
        }
        val x = box.left + if (r != null) icon + big.textSize * 0.35f else 0f
        cv.drawText(line1, x, y, big)
        if (line2 != null) {
            cv.drawText(line2, x, y + big.textSize * 1.25f, big)
            if (pause == null) rec.add("time.text", info = line2)
        }
        if (pause != null) rec.add("value.pause.text", info = pause.joinToString(" · "))
        rec.add(
            "value.none",
            RectF(
                box.left,
                y - big.textSize,
                box.right,
                y + (
                    if (line2 !=
                        null
                    ) {
                        big.textSize * 1.25f
                    } else {
                        0f
                    }
                ),
            ),
            face.state.name,
        )
    }

    /**
     * The number + arrow (or the "no trend" ring), and the pill and / or the late time. A pill costs the number little
     * (contracts/graph README "The value with a pill", the owner 2026-11-14: "it's fine to decrease it a little"): the
     * number keeps [PILL_KEEP] of its size without the pill or more, in this order: a row right under the number's
     * baseline when the number keeps its whole size (the digits have no descent: the gap is [ROW_GAP] of the pill), else
     * beside the arrow when its words fit there, else the row under a number made smaller down to [PILL_KEEP], else
     * beside with its icon (the number down to [PILL_KEEP] if needed; the sensor's pill in the notification: with its word), else under a number as large as the row allows
     * (while its box keeps [MIN_ROW_NUMBER_DP]), else it is left out.
     */
    private fun drawNumber(
        cv: Canvas,
        box: RectF,
        face: GlucoseLook,
        look: StatusBadge.Look?,
        ink: Int?,
        small: Paint,
    ) {
        val r = checkNotNull(model.latest)
        // an old value is always grey: no surface ink or animation colour can make it look current
        val color = if (fr.strike) pal.inkSoft else ink ?: motion?.color ?: pal.at(bands, r.sgv)
        rec.add(
            "value.color",
            info =
                when {
                    fr.strike -> "grey"
                    r.sgv >= bands.extremelyHigh -> "EXTREMELY_HIGH"
                    else -> bands.of(r.sgv).name
                },
            exact = true,
        )
        val badgeH = (box.height() * 0.24f).coerceIn(14 * d, 24 * d)
        // the range in words under an out-of-range value, never by colour alone (#26): in the pill's row, after it;
        // not where the place around the card already says it ([CardStyle.rangeSaid]: the notification's title)
        val range = if (rec.style.rangeSaid) null else RangeState.shown(face, r.sgv, bands, look)
        val rangeText = range?.let(w::range)
        val pill = look != null || range != null
        // Android Auto puts the clock above the card at every age, including while a reading is late.
        val showTime = fr.showTime && (fr.strike || rec.surface != CardSurface.ANDROID_AUTO)
        val timeRow = if (showTime) small.textSize * 1.25f else 0f
        val num =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                typeface = RoundedFont.typeface(700)
                isStrikeThruText = fr.strike
            }
        val s = checkNotNull(face.text)

        // the number's size in a box [h] tall, fitted to the width too: number + arrow stay left of the slots
        fun sized(h: Float): Float {
            num.textSize = h * 1.18f
            repeat(3) {
                val n = num.measureText(s) + num.textSize * ValueGlyphs.MARK_BOX * 1.1f
                if (n > box.width()) num.textSize *= box.width() / n * 0.995f
            }
            return num.textSize
        }
        // as without a pill (the late time on its own row)
        val full = sized(box.height() - timeRow)
        // a row right under the baseline: the number as large as without the pill, smaller only to fit the row
        val rowSize = min(full, (box.height() - badgeH * (1 + ROW_GAP)) / ValueGlyphs.CAP)
        // what is left beside the number + arrow at [size] for the pill's icon at least
        val iconH = min((box.height() - timeRow) * 0.5f, 24 * d)

        fun besideRoom(size: Float) = box.width() - (num.apply { textSize = size }.measureText(s) + size * ValueGlyphs.MARK_BOX * 1.2f)
        val rangeNeed = rangeText?.let { RangeTag.width(it, min(iconH, 20 * d)) } ?: Float.MAX_VALUE
        // beside with words: the pill's short words (a range word alone is words)
        val wordsNeed = look?.let { StatusBadge.width(it, iconH, pal.dark, short = true) } ?: rangeNeed
        // past the sensor's end the notification's row says what to do: the number gives its word room within PILL_KEEP
        // (where the pill starts, after the arrow's gaps, is a little right of [besideRoom]'s)
        val askNeed = wordsNeed + full * (ValueGlyphs.MARK_GAP - ValueGlyphs.MARK_BOX * 0.05f).coerceAtLeast(0f) + 1f
        val asks = look?.kind == "sensor" && rec.surface == CardSurface.NOTIFICATION && besideRoom(full * PILL_KEEP) >= askNeed
        // beside: the pill's icon at least, or the range word alone
        val besideNeed =
            when {
                look == null -> rangeNeed
                asks -> askNeed
                else -> iconH
            }
        val rowFits = rowSize >= MIN_ROW_NUMBER_DP * 1.18f * d
        val mode =
            when {
                !pill -> PillMode.NONE

                // the number as without the pill: under it
                rowFits && rowSize >= full * 0.999f -> PillMode.ROW

                // the number as without the pill: beside it, with words
                besideRoom(full) >= (if (asks) askNeed else wordsNeed) -> PillMode.BESIDE

                // the number a little smaller (never under PILL_KEEP): under it
                rowFits && rowSize >= full * PILL_KEEP * 0.999f -> PillMode.ROW

                besideRoom(full) >= besideNeed -> PillMode.BESIDE

                besideRoom(full * PILL_KEEP) >= besideNeed -> PillMode.BESIDE_SMALLER

                // the last resort: under a number as large as the row allows
                rowFits -> PillMode.ROW

                else -> PillMode.NONE
            }
        val badgeRow = mode == PillMode.ROW
        num.textSize =
            when (mode) {
                PillMode.ROW -> {
                    rowSize
                }

                // as large as leaves the pill its room (text widths scale with the size)
                PillMode.BESIDE_SMALLER -> {
                    val perSize = num.apply { textSize = full }.measureText(s) / full + ValueGlyphs.MARK_BOX * 1.2f
                    ((box.width() - besideNeed) / perSize).coerceIn(full * PILL_KEEP, full)
                }

                else -> {
                    full
                }
            }
        val capH = num.textSize * ValueGlyphs.CAP
        // the number's box: the whole box but the time's own row; in a row the number and the pill as one group, centred
        val numBox =
            when (mode) {
                PillMode.ROW -> {
                    val top = box.top + (box.height() - (capH + badgeH * (1 + ROW_GAP))) / 2
                    RectF(box.left, top, box.right, top + capH)
                }

                else -> {
                    RectF(box.left, box.top, box.right, box.bottom - timeRow)
                }
            }
        val iconBadge = look != null && !badgeRow && besideRoom(num.textSize) >= iconH
        val cy = numBox.centerY()
        val baseY = cy + capH / 2
        val x0 = box.left - num.textSize * 0.04f
        val prev = motion?.prev
        if (prev != null && prev != s &&
            motion.roll < 1f
        ) {
            rollNumber(cv, s, prev, motion, x0, baseY, capH, num)
        } else {
            cv.drawText(s, x0, baseY, num)
        }
        rec.add(
            "value.number",
            RectF(box.left, cy - capH / 2, box.left + num.measureText(s), cy + capH / 2),
            if (fr.strike) "$s struck" else s,
        )
        val x = box.left + num.measureText(s) + num.textSize * ValueGlyphs.MARK_GAP
        val arrowSize = num.textSize * ValueGlyphs.MARK_BOX
        val markBox = RectF(x, cy - arrowSize / 2, x + arrowSize, cy + arrowSize / 2)
        val rate = r.rate
        val band = r.band
        if (face.trend == TrendMark.ARROW && rate != null && band != null) {
            // stacked arrows take the room there is right of the number (a pill beside it: their square), as wide as they
            // are; the number never gives way to them
            val beside = mode == PillMode.BESIDE || mode == PillMode.BESIDE_SMALLER
            val room = if (beside) arrowSize else max(arrowSize, box.right - x)
            val count = if (rec.style.arrows == ArrowStyle.STACKED) abs(motion?.stack ?: TrendAngle.stack(band).toFloat()) else 0f
            if (count > 0.01f) {
                markBox.right = x + ArrowStack.plan(count, arrowSize * ValueGlyphs.ARROW_IN_BOX, room).width
            }
            cv.save()
            cv.translate(markBox.centerX(), cy)
            ValueGlyphs.mark(
                cv,
                rate,
                band,
                rec.style.arrows,
                arrowSize,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                },
                room = room,
                deg = motion?.arrowDeg,
                stack = motion?.stack,
            )
            cv.restore()
            rec.add("value.trend", markBox, TrendAngle.layoutInfo(band, rec.style.arrows))
        } else {
            // no trend (no rate, or struck through): the hollow ring in the arrow's place
            cv.drawCircle(
                x + arrowSize / 2,
                cy,
                TrendMark.ringRadius(arrowSize),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = color
                    style = Paint.Style.STROKE
                    strokeWidth = TrendMark.ringStroke(arrowSize)
                },
            )
            rec.add("value.trend", markBox, "ring")
        }
        val time = if (showTime) Freshness.timeText(r.t, nowS) else null
        if (badgeRow) {
            val top = baseY + badgeH * ROW_GAP
            var rx = box.left
            if (look != null) {
                // the pill keeps room for the range word: its short words or its icon rather than no word
                val keep = rangeText?.let { RangeTag.width(it, badgeH) + badgeH * 0.35f } ?: 0f
                val maxW = if (box.width() - keep >= badgeH) box.width() - keep else box.width()
                val bw = StatusBadge.draw(cv, box.left, top, badgeH, maxW, look, pal.dark, ground)
                rec.add("value.status", RectF(box.left, top, box.left + bw, top + badgeH), "${look.kind} [row]")
                rx += bw + badgeH * 0.35f
            }
            if (range != null && rangeText != null) {
                if (rx + RangeTag.width(rangeText, badgeH) <= box.right) {
                    val b = RangeTag.draw(cv, rx, top, badgeH, rangeText, color, pal, ink, ground)
                    rec.add("value.range", b, "${range.key} [row]")
                    rx = b.right + badgeH * 0.35f
                } else {
                    rec.add("value.range", info = "${range.key} [row] (no room)")
                }
            }
            if (time != null) {
                // the late time shares the row
                val t = Paint(small).apply { textSize = badgeH * 0.56f }
                if (rx + t.measureText(time) <= box.right) {
                    cv.drawText(time, rx, top + badgeH / 2 + t.textSize * 0.36f, t)
                    rec.add("value.time", RectF(rx, top, rx + t.measureText(time), top + badgeH), "[badge row]")
                    rec.add("time.text", info = time)
                } else {
                    rec.add("value.time", info = "[badge row] (no room)")
                }
            }
            return
        }
        // no row: the pill (its words where they fit, else its icon), then the range word, beside the arrow
        val ih = iconH
        var ix = x + arrowSize * 1.15f
        if (iconBadge && look != null) {
            // the range word keeps its room when the pill can still say something shorter
            val keep = rangeText?.let { RangeTag.width(it, min(ih, 20 * d)) + ih * 0.3f } ?: 0f
            val room = (box.right - ix).let { if (it - keep >= ih) it - keep else it }
            val bw = StatusBadge.draw(cv, ix, cy - ih / 2, ih, room, look, pal.dark, ground)
            rec.add("value.status", RectF(ix, cy - ih / 2, ix + bw, cy + ih / 2), "${look.kind} [beside]")
            ix += bw + ih * 0.3f
        } else if (look != null) {
            rec.add("value.status", info = "${look.kind} (no room)")
        }
        if (range != null && rangeText != null) {
            val th = min(ih, 20 * d)
            if (ix + RangeTag.width(rangeText, th) <= box.right) {
                rec.add("value.range", RangeTag.draw(cv, ix, cy - th / 2, th, rangeText, color, pal, ink, ground), "${range.key} [beside]")
            } else {
                rec.add("value.range", info = "${range.key} (no room)")
            }
        }
        if (time != null) {
            cv.drawText(time, box.left, baseY + small.textSize * 1.25f, small)
            rec.add("value.time", RectF(box.left, baseY, box.left + small.measureText(time), baseY + small.textSize * 1.25f), "[own row]")
            rec.add("time.text", info = time)
        }
    }

    /** Where the pill goes ([drawNumber]). */
    private enum class PillMode { NONE, ROW, BESIDE, BESIDE_SMALLER }

    /** Each digit that changed slides out and the new one in (up for a rising value), clipped to the number's line. */
    private fun rollNumber(
        cv: Canvas,
        s: String,
        prev: String,
        m: CardMotion,
        x0: Float,
        baseY: Float,
        capH: Float,
        num: Paint,
    ) {
        val lineH = capH * 1.6f
        val dir = if (m.up) 1f else -1f
        val e = m.roll.coerceIn(0f, 1f)
        cv.save()
        cv.clipRect(x0 - capH, baseY - capH * 1.3f, x0 + num.measureText(s) + capH, baseY + capH * 0.3f)
        val old = Paint(num)
        for (i in s.indices) {
            val x = x0 + num.measureText(s, 0, i)
            val o = prev.getOrNull(prev.length - (s.length - i))
            if (o == s[i]) {
                cv.drawText(s[i].toString(), x, baseY, num)
                continue
            }
            cv.drawText(s[i].toString(), x, baseY + (1 - e) * lineH * dir, Paint(num).apply { alpha = (255 * e).toInt() })
            if (o != null) {
                old.alpha = (255 * (1 - e)).toInt()
                cv.drawText(o.toString(), x, baseY - e * lineH * dir, old)
            }
        }
        cv.restore()
    }
}
