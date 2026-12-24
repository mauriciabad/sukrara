// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.text.DateFormat
import java.util.Date
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * A small redraw of Sukrara's card for this lab: the rounded number in its range's colour, the turned arrow, the mini
 * graph. In Sukrara the one renderer (SukraraGraph) draws every place.
 *
 * Every picture carries the reading's time, a fresh one too: the car may keep a picture for longer than we know. A
 * made-up value has a colour that no real one has, and says *demo*.
 */
class Draw(
    private val face: Typeface,
) {
    private fun paint(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun text(
        color: Int,
        px: Float,
    ) = paint(color).apply {
        typeface = face
        textSize = px
    }

    /** The number and its arrow in one line, as large as [box] allows. Returns the right edge. */
    fun value(
        cv: Canvas,
        box: RectF,
        s: Snap,
        at: Long,
        center: Boolean = false,
        color: Int = ink(s, at),
    ): Float {
        val old = s.old(at)
        val p = text(color, 100f)
        // as wide as the widest value with its arrow, so that the size doesn't jump and nothing leaves the box
        val wide = p.measureText(WIDEST) + 100 * (GAP + MARK)
        p.textSize = min(box.height() / CAP, box.width() / wide * 100)
        val px = p.textSize
        val number = s.number(at)
        val arrow = s.trend.takeIf { !old }
        val w = p.measureText(number) + if (arrow != null) px * (GAP + MARK) else 0f
        val x = if (center) box.centerX() - w / 2 else box.left
        val base = box.centerY() + px * CAP / 2
        number(cv, number, x, base, p, old && !s.gone(at))
        if (arrow != null) arrow(cv, x + p.measureText(number) + px * (GAP + MARK / 2), base - px * CAP / 2, px * MARK * 1.05f, arrow, p)
        return x + w
    }

    private fun number(
        cv: Canvas,
        number: String,
        x: Float,
        base: Float,
        p: Paint,
        struck: Boolean,
    ) {
        cv.drawText(number, x, base, p)
        if (struck) cv.drawRect(x, base - p.textSize * .40f, x + p.measureText(number), base - p.textSize * .32f, p)
    }

    /** Sukrara's arrow (ValueGlyphs.kt), turned. */
    private fun arrow(
        cv: Canvas,
        cx: Float,
        cy: Float,
        k: Float,
        trend: Trend,
        p: Paint,
    ) {
        cv.save()
        cv.translate(cx, cy)
        cv.rotate(trend.deg)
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
        cv.restore()
    }

    /** The lines under or beside the value: when its reading was taken, always, and "demo" for a made-up one. */
    fun notes(s: Snap) = listOfNotNull(s.now?.let { clock(it.t) } ?: "no reading", "demo".takeIf { s.demo })

    /** The taskbar's own piece of the bar: one line in a bar along the bottom, number over arrow in one at the side. */
    fun bar(
        cv: Canvas,
        w: Float,
        h: Float,
        s: Snap,
        at: Long,
    ) {
        val thick = min(w, h)
        val m = thick * .06f
        val r = RectF(m, m, w - m, h - m)
        cv.drawRoundRect(r, thick * .2f, thick * .2f, paint(GROUND))
        val wide = w > h * 1.25f
        val notes = if (wide) listOf(notes(s).joinToString(" · ")) else notes(s)
        val small = thick * .19f
        val below = notes.size * small * LINE
        val pad = thick * .12f
        if (wide) {
            value(cv, RectF(r.left + pad, r.top + pad, r.right - pad, r.bottom - pad - below), s, at, center = true)
        } else {
            val p = text(ink(s, at), 100f)
            val number = s.number(at)
            val rows = r.height() - 2 * pad - below
            p.textSize = min((r.width() - pad) / p.measureText(WIDEST) * 100, rows * .58f / CAP)
            val px = p.textSize
            val arrow = s.trend.takeIf { !s.old(at) }
            val base = r.top + pad + px * CAP + if (arrow == null) (rows - px * CAP) / 2 else 0f
            number(cv, number, w / 2 - p.measureText(number) / 2, base, p, s.old(at) && !s.gone(at))
            if (arrow != null) arrow(cv, w / 2, (base + r.top + pad + rows) / 2 + px * .04f, min(px * .8f, rows * .42f), arrow, p)
        }
        lines(cv, notes, w / 2, r.bottom - pad * .7f - below, small, r.width() - pad, Paint.Align.CENTER)
    }

    /** [of] one under the other, from [top] down. */
    private fun lines(
        cv: Canvas,
        of: List<String>,
        x: Float,
        top: Float,
        px: Float,
        room: Float,
        align: Paint.Align,
    ) = of.forEachIndexed { i, line -> small(cv, line, x, top + px * (.9f + i * LINE), px, room, align) }

    private fun small(
        cv: Canvas,
        text: String,
        x: Float,
        base: Float,
        px: Float,
        room: Float,
        align: Paint.Align,
        color: Int = SOFT,
    ) {
        val p = text(color, px).apply { textAlign = align }
        val w = p.measureText(text)
        if (w > room) p.textSize = px * room / w
        cv.drawText(text, x, base, p)
    }

    /** The floating card: value, time and "demo" above, the mini graph below. */
    fun card(
        cv: Canvas,
        w: Float,
        h: Float,
        s: Snap,
        at: Long,
    ) {
        cv.drawRoundRect(RectF(0f, 0f, w, h), h * .16f, h * .16f, paint(GROUND))
        val m = h * .11f
        val head = h * .40f
        val end = value(cv, RectF(m, m, w * .66f, m + head), s, at)
        lines(cv, notes(s), w - m, m, h * .13f, w - m - end - m * .5f, Paint.Align.RIGHT)
        chart(cv, RectF(m, m + head + h * .08f, w - m, h - m), s, at)
    }

    /**
     * Sukrara's mini graph, redrawn: the last three hours in white on a logarithmic time axis that ends now (the last
     * hour takes two thirds of it), 70 to 180 behind it, the newest reading as a dot in its colour.
     */
    private fun chart(
        cv: Canvas,
        box: RectF,
        s: Snap,
        at: Long,
    ) {
        val pts = s.points
        if (pts.isEmpty() || box.width() <= 0 || box.height() <= 0) return
        val stroke = max(2f, box.height() * .06f)
        // the line's round ends and the dot stay inside the box
        val left = box.left + stroke * .5f
        val right = box.right - stroke * 1.4f
        val hi = ln(max(200, pts.maxOf { it.mgdl } + 10).toFloat())
        val lo = ln(min(60, pts.minOf { it.mgdl } - 4).toFloat())
        val from = at - Snap.KEEP_MS

        fun y(v: Float) = box.bottom - (ln(v) - lo) / (hi - lo) * box.height()

        fun x(t: Long) = right - ln(1 + max(0L, at - t) / 600_000f) / ln(19f) * (right - left)
        cv.drawRect(left, y(180f), right, y(70f), paint(BAND))
        val dash =
            paint(SOFT).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, stroke * .3f)
                pathEffect = DashPathEffect(floatArrayOf(strokeWidth * 3, strokeWidth * 3), 0f)
            }
        for (v in listOf(70f, 180f)) cv.drawLine(left, y(v), right, y(v), dash)
        val old = s.old(at)
        val line =
            paint(if (old) SOFT else WHITE).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
            }
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            if (a.t < from || b.t - a.t > 20 * 60_000L) continue
            cv.drawLine(x(a.t), y(a.mgdl.toFloat()), x(b.t), y(b.mgdl.toFloat()), line)
        }
        val last = pts.last()
        if (last.t >= from) cv.drawCircle(x(last.t), y(last.mgdl.toFloat()), stroke * 1.3f, paint(ink(s, at)))
    }

    /**
     * A player's cover with the glucose on it: the owner's look B, the mini graph under the number. All of it stays in
     * [SAFE] and in the upper two thirds, because of what the bench measured on the dashboard's music card
     * (bench/RESULTS.md): it shows only the middle 59 % of a square cover, with its own title and buttons over the lowest
     * quarter. A number cut there is a wrong number.
     *
     * The card also lays a veil over the cover that leaves about 27 % of it. The dark red of a very low value would come
     * out at 1.3 to 1 (layout/LAYOUT.md), so here the number and the time are white; the dot of the mini graph keeps the colour.
     *
     * No [cover] (not loaded, or the song has none): the same on a dark ground.
     */
    fun cover(
        cover: Bitmap?,
        s: Snap,
        at: Long,
        size: Int = 600,
    ): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val k = size.toFloat()
        val left = k * (1 - SAFE) / 2
        val right = k - left
        cv.drawColor(OPAQUE)
        if (cover != null) {
            picture(cv, cover, k)
            cv.drawColor(DIM)
        }
        val color = if (s.demo || s.old(at)) ink(s, at) else WHITE
        value(cv, RectF(left, k * .11f, right, k * .31f), s, at, center = true, color = color)
        small(cv, notes(s).joinToString(" · "), k / 2, k * .405f, k * .07f, right - left, Paint.Align.CENTER, WHITE)
        chart(cv, RectF(left, k * .45f, right, k * .64f), s, at)
        return out
    }

    private fun picture(
        cv: Canvas,
        b: Bitmap,
        to: Float,
    ) {
        val soft = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        val side = min(soft.width, soft.height)
        val x = (soft.width - side) / 2
        val y = (soft.height - side) / 2
        cv.drawBitmap(soft, Rect(x, y, x + side, y + side), RectF(0f, 0f, to, to), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun ink(
        s: Snap,
        at: Long,
    ) = when {
        s.demo -> DEMO
        s.old(at) -> SOFT
        else -> range(s.now!!.mgdl)
    }

    companion object {
        private const val GROUND = 0xE6101012.toInt()
        private const val OPAQUE = 0xFF1C1C1E.toInt()
        private const val DIM = 0xB8101012.toInt()
        private const val SOFT = 0xFFA3A3A8.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val BAND = 0x293DD47A

        /** Made-up values, and nothing else in Sukrara: violet. */
        const val DEMO = 0xFFC9A0FF.toInt()

        /** How much of a cover's width the glucose may use, in its middle. */
        const val SAFE = .54f

        /** The widest number of Sukrara's font from 40 to 400. */
        private const val WIDEST = "400"

        /** From one small line to the next. */
        private const val LINE = 1.15f

        /** ValueGlyphs' measures, in the number's text size. */
        private const val CAP = .72f
        private const val GAP = .08f
        private const val MARK = .62f

        /** CardStyle.kt's range colours, dark. */
        private fun range(v: Int) =
            when {
                v < 54 -> 0xFFC2413B
                v < 70 -> 0xFFF0524F
                v <= 140 -> 0xFF3DD47A
                v <= 180 -> 0xFF8CC63F
                v <= 250 -> 0xFFF5A524
                else -> 0xFFFF7A45
            }.toInt()

        fun clock(t: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t))

        /** With the font in this app's APK, also from inside Android Auto; the phone's own bold one if that fails. */
        fun of(context: Context): Draw {
            val face =
                runCatching {
                    val lab = if (context.packageName == LAB) context else context.createPackageContext(LAB, 0)
                    Typeface.createFromAsset(lab.assets, "fonts/GoogleSansFlexRounded-700.ttf")
                }.getOrDefault(Typeface.DEFAULT_BOLD)
            return Draw(face)
        }
    }
}

/**
 * A place on the car's screen, with the reading of now; nothing when there is nothing to show ([snap] null). It draws
 * itself again every few seconds for as long as it is on the screen: whatever else of ours fails, a value turns old by
 * itself. A failure here would be one in Android Auto's own drawing, so it ends here. It takes no touches: they go to
 * what is behind it.
 */
open class GlucoseView(
    context: Context,
    private val snap: () -> Snap?,
    private val paint: (Canvas, Float, Float, Snap, Long) -> Unit,
) : View(context) {
    private val again = Runnable { invalidate() }

    override fun onDraw(canvas: Canvas) {
        removeCallbacks(again)
        postDelayed(again, Session.TICK_MS)
        runCatching { snap()?.let { paint(canvas, width.toFloat(), height.toFloat(), it, System.currentTimeMillis()) } }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(again)
        super.onDetachedFromWindow()
    }
}
