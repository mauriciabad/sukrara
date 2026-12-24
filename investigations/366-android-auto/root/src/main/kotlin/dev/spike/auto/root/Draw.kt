// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto.root

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import java.text.DateFormat
import java.util.Date
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * A small redraw of Sukrara's card for this lab: the rounded number in its range's colour, the turned arrow, the line
 * on a logarithmic scale. In Sukrara the one renderer (SukraraGraph) draws every place.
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
    ): Float {
        val old = s.old(at)
        val p = text(ink(s, at), 100f)
        // as wide as a three-digit value with its arrow, so that the size doesn't jump
        val wide = p.measureText("388") + 100 * (GAP + MARK)
        p.textSize = min(box.height() / CAP, box.width() / wide * 100)
        val px = p.textSize
        val number = s.now?.mgdl?.toString() ?: "–"
        val arrow = s.trend.takeIf { !old }
        val w = p.measureText(number) + if (arrow != null) px * (GAP + MARK) else 0f
        val x = if (center) box.centerX() - w / 2 else box.left
        val base = box.centerY() + px * CAP / 2
        number(cv, number, x, base, p, old && s.now != null)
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

    /** What goes under or beside the value: the time of an old reading, "demo" for a made-up one, else nothing. */
    private fun note(
        s: Snap,
        at: Long,
    ) = listOfNotNull(
        if (s.old(at)) s.now?.let { clock(it.t) } ?: "no reading" else null,
        "demo".takeIf { s.demo },
    ).joinToString(" · ")

    /** The taskbar's own piece of the bar: one line in a bar along the bottom, number over arrow in one at the side. */
    fun bar(
        cv: Canvas,
        w: Float,
        h: Float,
        s: Snap,
        at: Long,
    ) {
        val m = min(w, h) * .06f
        val r = RectF(m, m, w - m, h - m)
        cv.drawRoundRect(r, min(w, h) * .2f, min(w, h) * .2f, paint(GROUND))
        val note = note(s, at)
        val small = min(w, h) * .15f
        val below = if (note.isEmpty()) 0f else small * 1.15f
        val pad = min(w, h) * .12f
        if (w > h * 1.25f) {
            value(cv, RectF(r.left + pad, r.top + pad, r.right - pad, r.bottom - pad - below), s, at, center = true)
        } else {
            val p = text(ink(s, at), 100f)
            val number = s.now?.mgdl?.toString() ?: "–"
            val rows = r.height() - 2 * pad - below
            p.textSize = min((r.width() - pad) / p.measureText("388") * 100, rows * .58f / CAP)
            val px = p.textSize
            val arrow = s.trend.takeIf { !s.old(at) }
            val base = r.top + pad + px * CAP + if (arrow == null) (rows - px * CAP) / 2 else 0f
            number(cv, number, w / 2 - p.measureText(number) / 2, base, p, s.old(at) && s.now != null)
            if (arrow != null) arrow(cv, w / 2, (base + r.top + pad + rows) / 2 + px * .04f, min(px * .8f, rows * .42f), arrow, p)
        }
        if (note.isNotEmpty()) small(cv, note, w / 2, r.bottom - pad * .7f, small, r.width() - pad, Paint.Align.CENTER)
    }

    private fun small(
        cv: Canvas,
        text: String,
        x: Float,
        base: Float,
        px: Float,
        room: Float,
        align: Paint.Align,
    ) {
        val p = text(SOFT, px).apply { textAlign = align }
        val w = p.measureText(text)
        if (w > room) p.textSize = px * room / w
        cv.drawText(text, x, base, p)
    }

    /** The floating card: value and note above, the last three hours below. */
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
        val note = note(s, at)
        if (note.isNotEmpty()) small(cv, note, w - m, m + h * .12f, h * .11f, w - m - end - m * .5f, Paint.Align.RIGHT)
        chart(cv, RectF(m, m + head + h * .08f, w - m, h - m), s, at)
    }

    /** The line, logarithmic, with 70 and 180 as dashed lines. */
    private fun chart(
        cv: Canvas,
        box: RectF,
        s: Snap,
        at: Long,
    ) {
        val pts = s.points
        if (pts.isEmpty() || box.width() <= 0 || box.height() <= 0) return
        val stroke = max(2f, box.height() * .06f)
        val right = box.right - stroke * 1.4f
        val hi = ln(max(200, pts.maxOf { it.mgdl } + 10).toFloat())
        val lo = ln(min(60, pts.minOf { it.mgdl } - 4).toFloat())
        val from = at - Snap.KEEP_MS
        val dash =
            paint(SOFT).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, stroke * .3f)
                pathEffect = DashPathEffect(floatArrayOf(strokeWidth * 3, strokeWidth * 3), 0f)
            }

        fun y(v: Float) = box.bottom - (ln(v) - lo) / (hi - lo) * box.height()

        fun x(t: Long) = box.left + (t - from).toFloat() / Snap.KEEP_MS * (right - box.left)
        for (v in listOf(70f, 180f)) cv.drawLine(box.left, y(v), right, y(v), dash)
        val line =
            paint(0).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
            }
        val old = s.old(at)
        for (i in 1 until pts.size) {
            val a = pts[i - 1]
            val b = pts[i]
            if (a.t < from || b.t - a.t > 20 * 60_000L) continue
            line.color = if (old) SOFT else range((a.mgdl + b.mgdl) / 2)
            cv.drawLine(x(a.t), y(a.mgdl.toFloat()), x(b.t), y(b.mgdl.toFloat()), line)
        }
        val last = pts.last()
        if (last.t >= from) cv.drawCircle(x(last.t), y(last.mgdl.toFloat()), stroke * 1.3f, paint(if (old) SOFT else range(last.mgdl)))
    }

    /**
     * A player's cover with the glucose on it. The car crops, rounds and dims covers, so everything that matters stays
     * off the outer 8 %. No [cover] (not loaded, or the song has none): the same on a dark ground.
     */
    fun cover(
        cover: Bitmap?,
        s: Snap,
        at: Long,
        look: CoverLook,
        size: Int = 600,
    ): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val k = size.toFloat()
        val m = k * .08f
        cv.drawColor(OPAQUE)
        if (cover != null) picture(cv, cover, k)
        val note = note(s, at)
        when (look) {
            CoverLook.FULL -> {
                if (cover != null) cv.drawColor(DIM)
                value(cv, RectF(m, m, k - m, k * .46f), s, at, center = true)
                if (note.isNotEmpty()) small(cv, note, k / 2, k * .555f, k * .07f, k - 2 * m, Paint.Align.CENTER)
                chart(cv, RectF(m, k * .60f, k - m, k - m), s, at)
            }

            CoverLook.BAND -> {
                val shade = LinearGradient(0f, k * .40f, 0f, k * .62f, 0x00101012, GROUND, Shader.TileMode.CLAMP)
                cv.drawRect(RectF(0f, k * .40f, k, k), Paint().apply { shader = shade })
                val end = value(cv, RectF(m, k * .56f, k * .70f, k * .78f), s, at)
                if (note.isNotEmpty()) small(cv, note, k - m, k * .70f, k * .055f, k - m - end - k * .02f, Paint.Align.RIGHT)
                chart(cv, RectF(m, k * .81f, k - m, k - m), s, at)
            }
        }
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
    ) = if (s.old(at)) SOFT else range(s.now!!.mgdl)

    companion object {
        private const val GROUND = 0xE6101012.toInt()
        private const val OPAQUE = 0xFF1C1C1E.toInt()
        private const val DIM = 0xB8101012.toInt()
        private const val SOFT = 0xFFA3A3A8.toInt()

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

/** Fills a place with the reading of now. Whatever goes wrong here goes wrong in Android Auto's own drawing: better nothing drawn. */
class Painter(
    private val snap: () -> Snap,
    private val paint: (Canvas, Float, Float, Snap, Long) -> Unit,
) {
    fun draw(
        canvas: Canvas,
        w: Int,
        h: Int,
    ) {
        runCatching { paint(canvas, w.toFloat(), h.toFloat(), snap(), System.currentTimeMillis()) }
    }
}

/** A place on the screen that takes no touches: they go to what is behind it. */
class GlucoseView(
    context: Context,
    snap: () -> Snap,
    paint: (Canvas, Float, Float, Snap, Long) -> Unit,
) : View(context) {
    private val painter = Painter(snap, paint)

    override fun onDraw(canvas: Canvas) = painter.draw(canvas, width, height)
}
