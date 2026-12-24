// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/**
 * A small redraw of Sukrara's card (docs/16-graph.md): the rounded number in its range's colour, the turned arrow, the
 * tinted ranges, the line coloured by level and the dot at its end. The colours and the arrow are CardStyle.kt's and
 * ValueGlyphs.kt's.
 */
class Draw(
    context: Context,
) {
    class Look(
        val dark: Boolean,
    ) {
        val bg = if (dark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
        val ink = if (dark) 0xFFF2F2F2.toInt() else 0xFF1C1C1E.toInt()
        val soft = if (dark) 0xFFA3A3A8.toInt() else 0xFF6B6B70.toInt()
        val grid = if (dark) 0xFF3A3A3E.toInt() else 0xFFDADADF.toInt()
        val insulin = if (dark) 0xFF8AB4FF.toInt() else 0xFF1A62D6.toInt()
        val tight = if (dark) 0xFF3DD47A.toInt() else 0xFF17A34A.toInt()
        val target = if (dark) 0xFF8CC63F.toInt() else 0xFF6E9E1E.toInt()

        fun of(v: Int) =
            when {
                v < 54 -> if (dark) 0xFFC2413B else 0xFFB3261E
                v < 70 -> if (dark) 0xFFF0524F else 0xFFD92D2A
                v <= 140 -> if (dark) 0xFF3DD47A else 0xFF17A34A
                v <= 180 -> if (dark) 0xFF8CC63F else 0xFF6E9E1E
                v <= 250 -> if (dark) 0xFFF5A524 else 0xFFD97706
                else -> if (dark) 0xFFFF7A45 else 0xFFC2410C
            }.toInt()

        fun of(s: Snap) = if (s.old) soft else of(s.now!!.mgdl)
    }

    private val bold = Typeface.createFromAsset(context.assets, "fonts/GoogleSansFlexRounded-700.ttf")

    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun text(
        color: Int,
        px: Float,
    ) = paint(color).apply {
        typeface = bold
        textSize = px
    }

    /** The value and its arrow, as tall as [box] or as wide as a three-digit value allows; returns the right edge. */
    fun value(
        cv: Canvas,
        box: RectF,
        s: Snap,
        look: Look,
        center: Boolean = false,
    ): Float {
        val p = text(look.of(s), 100f)
        val wide = p.measureText("388") + 100 * (GAP + MARK)
        p.textSize = min(box.height() / CAP, box.width() / wide * 100)
        val px = p.textSize
        val number = s.now?.mgdl?.toString() ?: "–"
        val arrow = !s.old && s.trend != null
        val w = p.measureText(number) + if (arrow) px * (GAP + MARK) else 0f
        val x = if (center) box.centerX() - w / 2 else box.left
        val base = box.centerY() + px * CAP / 2
        cv.drawText(number, x, base, p)
        val end = x + p.measureText(number)
        if (s.old && s.now != null) cv.drawRect(x, base - px * .40f, end, base - px * .32f, p)
        if (arrow) {
            cv.save()
            cv.translate(end + px * (GAP + MARK / 2), base - px * CAP / 2)
            cv.rotate(s.trend!!.deg)
            arrow(cv, px * MARK * 1.05f, p)
            cv.restore()
        }
        return x + w
    }

    private fun arrow(
        cv: Canvas,
        k: Float,
        p: Paint,
    ) {
        cv.drawRect(-.42f * k, -.07f * k, .25f * k, .07f * k, p)
        cv.drawPath(
            Path().apply {
                moveTo(.46f * k, 0f)
                lineTo(.06f * k, .30f * k)
                lineTo(.16f * k, 0f)
                lineTo(.06f * k, -.30f * k)
                close()
            },
            p,
        )
    }

    /** The drop and the amount, [h] tall, from [x]; nothing when the insulin isn't known. Returns the right edge. */
    fun insulin(
        cv: Canvas,
        x: Float,
        cy: Float,
        h: Float,
        s: Snap,
        look: Look,
    ): Float {
        val label = s.iobText ?: return x
        val p = text(look.insulin, h / CAP)
        val r = h * .34f
        val top = cy - h * .55f
        val c = cy + h * .18f
        cv.drawPath(
            Path().apply {
                moveTo(x + r, top)
                cubicTo(x + r * 1.35f, top + r * .6f, x + 2 * r, c - r * .5f, x + 2 * r, c)
                arcTo(RectF(x, c - r, x + 2 * r, c + r), 0f, 180f)
                cubicTo(x, c - r * .5f, x + r * .65f, top + r * .6f, x + r, top)
                close()
            },
            p,
        )
        val tx = x + 2 * r + h * .3f
        cv.drawText(label, tx, cy + h / 2, p)
        return tx + p.measureText(label)
    }

    /** The line over the tinted ranges; [axis]: the limits on the right. */
    fun chart(
        cv: Canvas,
        box: RectF,
        s: Snap,
        look: Look,
        axis: Boolean = true,
        fill: Boolean = true,
    ) {
        val pts = s.history
        if (pts.isEmpty() || box.width() <= 0 || box.height() <= 0) return
        val label = (box.height() * .11f).coerceIn(12f, 40f)
        val ap = text(look.soft, label)
        val stroke = max(3f, box.height() * .045f)
        val gap = stroke * 1.35f + label * .4f
        val right = if (axis) box.right - ap.measureText("180") - gap else box.right - box.height() * .05f
        val hi = max(200, pts.maxOf { it.mgdl } + 10).toFloat()
        val lo = min(54, pts.minOf { it.mgdl } - 6).toFloat()
        val span = max(1L, pts.last().t - pts.first().t).toFloat()

        fun y(v: Float) = box.bottom - (v - lo) / (hi - lo) * box.height()

        fun x(t: Long) = if (pts.size == 1) right else box.left + (t - pts.first().t) / span * (right - box.left)
        if (fill) {
            cv.drawRect(box.left, y(140f), right, y(70f), paint(look.tight).apply { alpha = 46 })
            cv.drawRect(box.left, y(180f), right, y(140f), paint(look.target).apply { alpha = 30 })
        } else {
            val dash =
                paint(look.soft).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.5f, box.height() * .012f)
                    pathEffect = DashPathEffect(floatArrayOf(strokeWidth * 3, strokeWidth * 3), 0f)
                }
            for (v in listOf(70f, 180f)) cv.drawLine(box.left, y(v), right, y(v), dash)
        }
        if (axis) for (v in listOf(70, 180)) cv.drawText("$v", right + gap, y(v.toFloat()) + label * CAP / 2, ap)
        val line =
            paint(0).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
            }
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            if (b.t - a.t > 20 * 60_000L) continue
            line.color = if (s.old) look.soft else look.of((a.mgdl + b.mgdl) / 2)
            cv.drawLine(x(a.t), y(a.mgdl.toFloat()), x(b.t), y(b.mgdl.toFloat()), line)
        }
        cv.drawCircle(x(pts.last().t), y(pts.last().mgdl.toFloat()), stroke * 1.35f, paint(look.of(s)))
    }

    /** A small "demo" wherever a picture shows a made-up value. */
    private fun demo(
        cv: Canvas,
        right: Float,
        top: Float,
        h: Float,
        s: Snap,
        look: Look,
    ) {
        if (!s.demo) return
        val p = text(look.soft, h).apply { textAlign = Paint.Align.RIGHT }
        cv.drawText("demo", right, top + h, p)
    }

    /** The reading's time, once it is old. */
    private fun since(
        cv: Canvas,
        x: Float,
        cy: Float,
        h: Float,
        s: Snap,
        look: Look,
    ) {
        if (s.old) cv.drawText(s.now?.let { Snap.clock(it.t) } ?: "no reading", x, cy + h / 2, text(look.soft, h / CAP))
    }

    /** Value, insulin and chart in [area] on the look's own ground: the car's surface, the widget, the pane's picture. */
    fun card(
        cv: Canvas,
        area: RectF,
        s: Snap,
        look: Look,
    ) {
        val pad = min(area.width(), area.height()) * .07f
        val a = RectF(area.left + pad, area.top + pad, area.right - pad, area.bottom - pad)
        demo(cv, a.right, a.top, (a.height() * .06f).coerceIn(12f, 34f), s, look)
        if (a.width() > a.height() * 3.2f) {
            // a low strip: the value on the left, the chart beside it
            val v = RectF(a.left, a.top, a.left + a.width() * .38f, a.bottom)
            value(cv, v, s, look)
            chart(cv, RectF(v.right + pad, a.top, a.right, a.bottom), s, look)
            return
        }
        val head = min(a.height() * .36f, a.width() * .30f)
        val end = value(cv, RectF(a.left, a.top, a.left + a.width() * .62f, a.top + head), s, look)
        val h = head * .34f
        insulin(cv, end + pad, a.top + head - h * .6f, h, s, look)
        since(cv, end + pad, a.top + head - h * .6f, h * .8f, s, look)
        chart(cv, RectF(a.left, a.top + head + pad, a.right, a.bottom), s, look)
    }

    fun cardBitmap(
        w: Int,
        h: Int,
        s: Snap,
        look: Look,
        ground: Boolean = true,
        corner: Float = 0f,
    ): Bitmap =
        bitmap(w, h) { cv ->
            val r = RectF(0f, 0f, w.toFloat(), h.toFloat())
            if (ground) cv.drawRoundRect(r, corner, corner, paint(look.bg))
            card(cv, r, s, look)
        }

    /** The value alone, for a small square: a list row, a large icon, a person's picture. */
    fun badge(
        size: Int,
        s: Snap,
        look: Look,
        ground: Boolean = true,
    ): Bitmap =
        bitmap(size, size) { cv ->
            val k = size.toFloat()
            if (ground) cv.drawRoundRect(RectF(0f, 0f, k, k), k * .18f, k * .18f, paint(look.bg))
            value(cv, RectF(k * .08f, k * .12f, k * .92f, k * (if (s.iobText != null) .66f else .88f)), s, look, center = true)
            val h = k * .16f
            s.iobText?.let { insulin(cv, k * .26f, k * .80f, h, s, look) }
        }

    fun chartBitmap(
        w: Int,
        h: Int,
        s: Snap,
        look: Look,
    ): Bitmap = bitmap(w, h) { cv -> chart(cv, RectF(w * .03f, h * .06f, w * .97f, h * .94f), s, look) }

    /**
     * The album art's looks: the whole card, a band across the cover's bottom, a badge in its corner; everything inside
     * what Android Auto's narrow card shows of a square cover; a measuring grid with known colours.
     */
    enum class Art { FULL, BAND, CORNER, CARD, TEST }

    /** What lies under the measuring grid: the other cover, or one plain colour; CLEAR = see-through. */
    enum class Ground { COVER, GREY, BLACK, WHITE, CLEAR }

    /**
     * Album art. [cover] = the other player's, null for our own. The car crops, rounds and dims covers, so everything
     * that matters stays off the outer 8 %; [Art.CARD] stays inside the card's crop. [Art.CARD] and [Art.TEST] may have
     * any shape, the others are squares.
     */
    fun art(
        w: Int,
        h: Int,
        s: Snap,
        cover: Bitmap?,
        kind: Art,
        ground: Ground = Ground.COVER,
    ): Bitmap =
        when (kind) {
            Art.CARD -> bitmap(w, h) { cv -> narrow(cv, w.toFloat(), h.toFloat(), s, cover) }
            Art.TEST -> bitmap(w, h) { cv -> grid(cv, w.toFloat(), h.toFloat(), cover, ground) }
            else -> square(min(w, h), s, cover, kind)
        }

    /** Android Auto's card is 410x700 with texts over its lower quarter: the value, insulin and chart above them. */
    private fun narrow(
        cv: Canvas,
        w: Float,
        h: Float,
        s: Snap,
        cover: Bitmap?,
    ) {
        val look = Look(dark = true)
        cv.drawColor(look.bg)
        if (cover != null) {
            cover(cv, cover, RectF(0f, 0f, w, h))
            cv.drawColor(0xA0101012.toInt())
        }
        val seen = min(w, h * CARD) * .88f
        val a = RectF(w / 2 - seen / 2, h * .11f, w / 2 + seen / 2, h * .70f)
        val head = a.top + a.height() * .34f
        value(cv, RectF(a.left, a.top, a.right, head), s, look, center = true)
        val line = h * .075f
        insulin(cv, a.left, head + line * 1.1f, line, s, look)
        since(cv, a.left, head + line * 1.1f, line * .8f, s, look)
        demo(cv, a.right, head + line * .8f, h * .035f, s, look)
        chart(cv, RectF(a.left, head + line * 2.1f, a.right, a.bottom), s, look, axis = false, fill = cover == null)
    }

    /** Lines at every tenth, and squares of known colours in the middle: what does the car cut, and how much does it dim? */
    private fun grid(
        cv: Canvas,
        w: Float,
        h: Float,
        cover: Bitmap?,
        ground: Ground,
    ) {
        when (ground) {
            Ground.COVER -> if (cover != null) cover(cv, cover, RectF(0f, 0f, w, h)) else cv.drawColor(0xFF1C1C1E.toInt())
            Ground.GREY -> cv.drawColor(0xFF808080.toInt())
            Ground.BLACK -> cv.drawColor(0xFF000000.toInt())
            Ground.WHITE -> cv.drawColor(0xFFFFFFFF.toInt())
            Ground.CLEAR -> Unit
        }
        val p = text(0xFFFF00FF.toInt(), h * .035f)
        p.strokeWidth = h * .004f
        for (i in 0..10) {
            val x = w * i / 10
            val y = h * i / 10
            cv.drawLine(x, 0f, x, h, p)
            cv.drawLine(0f, y, w, y, p)
            cv.drawText("${i * 10}", x + w * .01f, h * .545f, p)
            cv.drawText("${i * 10}", w * .51f, y - h * .01f, p)
        }
        val side = min(w, h) * .09f
        listOf(0xFFFFFFFF, 0xFF3DD47A, 0xFF808080, 0xFF000000).forEachIndexed { i, c ->
            val x = w / 2 + (i - 2) * side * 1.05f
            cv.drawRect(RectF(x, h * .32f, x + side, h * .32f + side), paint(c.toInt()))
        }
    }

    private fun square(
        size: Int,
        s: Snap,
        cover: Bitmap?,
        kind: Art,
    ): Bitmap =
        bitmap(size, size) { cv ->
            val look = Look(dark = true)
            val k = size.toFloat()
            val all = RectF(0f, 0f, k, k)
            val m = k * .08f
            cv.drawRect(all, paint(look.bg))
            if (cover != null) cover(cv, cover, all)
            when (if (cover == null) Art.FULL else kind) {
                Art.FULL -> {
                    if (cover != null) cv.drawRect(all, paint(0xB8101012.toInt()))
                    value(cv, RectF(m, m, k - m, k * .42f), s, look, center = true)
                    val h = k * .10f
                    insulin(cv, m, k * .52f, h, s, look)
                    since(cv, m, k * .52f, h * .8f, s, look)
                    demo(cv, k - m, k * .485f, k * .05f, s, look)
                    chart(cv, RectF(m, k * .62f, k - m, k - m), s, look, axis = false, fill = cover == null)
                }

                Art.BAND -> {
                    val top = k * .56f
                    cv.drawRect(
                        RectF(0f, k * .40f, k, k),
                        Paint().apply {
                            shader = LinearGradient(0f, k * .40f, 0f, top + k * .08f, 0x00101012, 0xE6101012.toInt(), Shader.TileMode.CLAMP)
                        },
                    )
                    val end = value(cv, RectF(m, top, k * .66f, k * .76f), s, look)
                    insulin(cv, end + k * .04f, k * .71f, k * .075f, s, look)
                    since(cv, end + k * .04f, k * .71f, k * .06f, s, look)
                    demo(cv, k - m, k * .56f, k * .045f, s, look)
                    chart(cv, RectF(m, k * .80f, k - m, k - m), s, look, axis = false, fill = false)
                }

                Art.CORNER -> {
                    val box = RectF(m, k * .66f, k * .70f, k - m)
                    cv.drawRoundRect(box, k * .06f, k * .06f, paint(0xE6101012.toInt()))
                    value(cv, RectF(box.left + k * .04f, box.top + k * .04f, box.right - k * .04f, box.bottom - k * .04f), s, look, center = true)
                    if (s.demo) cv.drawRoundRect(RectF(k * .73f, k * .84f, k - m, k - m), k * .03f, k * .03f, paint(0xE6101012.toInt()))
                    demo(cv, k * .905f, k * .855f, k * .04f, s, look)
                }

                else -> {}
            }
        }

    private fun cover(
        cv: Canvas,
        b: Bitmap,
        to: RectF,
    ) {
        val soft = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        val k = min(soft.width / to.width(), soft.height / to.height())
        val w = (to.width() * k).toInt()
        val h = (to.height() * k).toInt()
        val x = (soft.width - w) / 2
        val y = (soft.height - h) / 2
        cv.drawBitmap(soft, android.graphics.Rect(x, y, x + w, y + h), to, Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private inline fun bitmap(
        w: Int,
        h: Int,
        draw: (Canvas) -> Unit,
    ): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private companion object {
        /** ValueGlyphs' measures, in the number's text size. */
        const val CAP = .72f
        const val GAP = .08f
        const val MARK = .62f

        /** Width by height of Android Auto's media card on a wide screen (410x700). */
        const val CARD = .586f
    }
}
