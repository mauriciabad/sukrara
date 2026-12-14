// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The value's glyphs for surfaces the system lays out ([CardSurface.Kind.GLYPH]: the notification's header and small
 * icon, the Live Update chip), drawn from [GlucoseCard.face]'s decision: the number in the card's rounded face, the
 * card's arrow, the "no trend" ring.
 */
object ValueGlyphs {
    /** The value is sized for at least this wide a number, so a strip beside it doesn't change from 99 to 188. */
    const val REFERENCE = "388"

    /** The value's geometry in units of the number's text size: cap height, gap to the mark, mark box, arrow in box. */
    const val CAP = 0.72f
    const val MARK_GAP = 0.08f
    const val MARK_BOX = 0.62f
    const val ARROW_IN_BOX = 1.05f

    /** The unit arrow's outline pointing +x: the shaft's corners, then the head's (tip at 0.46). */
    private val ARROW_SHAFT = floatArrayOf(-.42f, -.07f, .25f, .07f)
    private val ARROW_HEAD = listOf(.46f to 0f, .06f to .30f, .16f to 0f, .06f to -.30f)

    /** The unit arrow pointing +x, [scale] px long, at the Mac's geometry; [double] = a double arrow. */
    fun arrow(
        cv: Canvas,
        scale: Float,
        p: Paint,
        double: Boolean,
    ) {
        fun head(shift: Float) =
            Path().apply {
                ARROW_HEAD.forEachIndexed { i, (x, y) ->
                    if (i ==
                        0
                    ) {
                        moveTo((x + shift) * scale, y * scale)
                    } else {
                        lineTo((x + shift) * scale, y * scale)
                    }
                }
                close()
            }
        val fill = Paint(p).apply { style = Paint.Style.FILL }
        cv.drawRect(ARROW_SHAFT[0] * scale, ARROW_SHAFT[1] * scale, ARROW_SHAFT[2] * scale, ARROW_SHAFT[3] * scale, fill)
        cv.drawPath(head(0f), fill)
        if (double) cv.drawPath(head(-.34f), fill)
    }

    /**
     * The stacked arrows' geometry in units of their box's height (contracts/trend `bands.json` `stack`; the Mac's
     * GlucoseCard.stack*): each arrow's length, head width and length, the head's notch (of its length), the shaft's
     * width, the pitch between arrows in a square box and at most in a wider one. Three fit a square box.
     */
    const val STACK_LENGTH = 0.92f
    const val STACK_HEAD_WIDTH = 0.30f
    const val STACK_HEAD_LENGTH = 0.36f
    const val STACK_NOTCH = 0.72f
    const val STACK_SHAFT = 0.10f
    const val STACK_PITCH = 0.35f
    const val STACK_PITCH_MAX = 0.42f

    /** The pitch between stacked arrows in a [w] × [h] box: as far apart as three fit, at most [STACK_PITCH_MAX]. */
    fun stackPitch(
        w: Float,
        h: Float,
    ): Float = min(STACK_PITCH_MAX * h, max(0f, (w - STACK_HEAD_WIDTH * h) / 2))

    /**
     * Up to three straight arrows side by side, centred at the origin in a [w] × [h] box (y-down): [count] of them
     * (signed: + up, − down; a fraction grows the last one, for motion), none at 0.
     */
    fun stacked(
        cv: Canvas,
        count: Float,
        w: Float,
        h: Float,
        p: Paint,
    ) {
        val n = min(3f, abs(count))
        if (n <= 0.01f) return
        val pitch = stackPitch(w, h)
        val span = (max(n, 1f) - 1) * pitch
        val l = STACK_LENGTH * h
        val hw = STACK_HEAD_WIDTH * h / 2
        val hl = STACK_HEAD_LENGTH * h
        val sw = STACK_SHAFT * h / 2
        val tip = -l / 2
        val notch = tip + hl * STACK_NOTCH
        val base = tip + hl
        val fill = Paint(p).apply { style = Paint.Style.FILL }
        val path =
            Path().apply {
                moveTo(0f, tip)
                lineTo(hw, base)
                lineTo(sw, notch)
                lineTo(sw, l / 2)
                lineTo(-sw, l / 2)
                lineTo(-sw, notch)
                lineTo(-hw, base)
                close()
            }
        for (i in 0 until ceil(n).toInt()) {
            val k = min(1f, n - i)
            cv.save()
            cv.translate(-span / 2 + i * pitch, 0f)
            cv.scale(k, if (count < 0) -k else k)
            cv.drawPath(path, fill)
            cv.restore()
        }
    }

    /**
     * THE drawn trend, centred at the origin in a [box] square (the card's mark box): in [arrows] Sukrara's arrow turned
     * to [TrendAngle.deg] of [rate] (in steps: to [band]'s angle; or [deg] while it turns) and doubled with [band] ±3, or
     * the band's stacked arrows
     * ([stack]: the signed count while it changes); the "no trend" ring when [rate] or [band] is null. [w] = a wider box
     * the stacked arrows may spread in (a status icon's strip); the turning arrow is [length] long.
     */
    fun mark(
        cv: Canvas,
        rate: Double?,
        band: Int?,
        arrows: ArrowStyle,
        box: Float,
        p: Paint,
        w: Float = box,
        length: Float = box * ARROW_IN_BOX,
        deg: Float? = null,
        stack: Float? = null,
    ) {
        if (rate == null || band == null) {
            cv.drawCircle(
                0f,
                0f,
                TrendMark.ringRadius(box),
                Paint(p).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = TrendMark.ringStroke(box)
                },
            )
            return
        }
        when (arrows) {
            ArrowStyle.TURNING, ArrowStyle.STEPPED, ArrowStyle.PUMP -> {
                cv.save()
                cv.rotate(deg ?: TrendAngle.markDeg(rate, band, arrows))
                arrow(cv, length, p, TrendAngle.isDouble(band))
                cv.restore()
            }

            ArrowStyle.STACKED -> {
                stacked(cv, stack ?: TrendAngle.stack(band).toFloat(), w, box, p)
            }
        }
    }

    /**
     * The trend alone in a [size] px square in [arrows]' style: [rate] turns it, [band] doubles or stacks it (both only
     * when the look's trend is the arrow), three stacked arrows fit the square; an alpha mask without [color].
     */
    fun trendIcon(
        rate: Double?,
        band: Int?,
        arrows: ArrowStyle,
        size: Int = 96,
        color: Int? = null,
    ): Bitmap =
        Bitmap.createBitmap(size, size, if (color == null) Bitmap.Config.ALPHA_8 else Bitmap.Config.ARGB_8888).also {
            val cv = Canvas(it)
            cv.translate(size / 2f, size / 2f)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { if (color != null) this.color = color }
            mark(cv, rate, band, arrows, size.toFloat(), p, length = size * 1.02f)
        }

    /** The number paint in the card's rounded face at [px]. */
    fun numberPaint(
        color: Int,
        px: Float,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = px
        typeface = RoundedFont.typeface(700)
    }

    /** [s] (the look's text) in the rounded face at [px], struck when [strike], cropped to the digits' height. */
    fun number(
        s: String,
        color: Int,
        px: Float,
        strike: Boolean = false,
    ): Bitmap {
        val p = numberPaint(color, px).apply { isStrikeThruText = strike }
        val b = Rect().also { p.getTextBounds("0123456789", 0, 10, it) }
        val pad = (px * 0.06f).toInt() + 1
        return Bitmap.createBitmap(ceil(p.measureText(s)).toInt() + 2, b.height() + 2 * pad, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawText(s, 0f, (pad - b.top).toFloat(), p)
        }
    }

    /**
     * Alpha-mask small icon: the number fills the width, the arrow (or ring) underneath in [arrows]' style (three
     * stacked arrows spread along the strip under the number); struck at half strength. [trend] false: the number
     * alone, centred (*Notification icon › Value*).
     */
    fun icon(
        look: GlucoseLook,
        arrows: ArrowStyle,
        size: Int = 96,
        trend: Boolean = true,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8)
        val text = look.text ?: return bmp
        val cv = Canvas(bmp)
        val p =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
        if (look.strike) cv.saveLayerAlpha(null, 128)
        if (!trend) {
            // the digits' cap height at most 72 % of the square, centred; as wide as the square allows
            p.textSize = size * 0.72f / 0.72f
            p.textSize *= min(1f, size / p.measureText(text))
            val cap = p.textSize * 0.72f
            val base = (size + cap) / 2f
            cv.drawText(text, size / 2f, base, p)
            if (look.strike) cv.drawRect(0f, base - cap * 0.55f, size.toFloat(), base - cap * 0.55f + size * 0.07f, p)
            if (look.strike) cv.restore()
            return bmp
        }
        val numberH = size * 0.62f
        p.textSize = numberH / 0.72f
        p.textSize *= min(1f, size / p.measureText(text))
        cv.drawText(text, size / 2f, numberH, p)
        if (look.strike) cv.drawRect(0f, numberH * 0.45f, size.toFloat(), numberH * 0.45f + size * 0.07f, p)
        val arrowBox = size - numberH - size * 0.04f
        cv.save()
        cv.translate(size / 2f, size - arrowBox / 2)
        val shows = look.trend == TrendMark.ARROW
        mark(cv, look.rate.takeIf { shows }, look.band.takeIf { shows }, arrows, arrowBox, p, w = size * 0.9f, length = arrowBox * 1.15f)
        cv.restore()
        if (look.strike) cv.restore()
        return bmp
    }
}
