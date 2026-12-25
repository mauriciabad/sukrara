// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * The mini graph: the last hours as one line that is read at a glance (contracts/graph/mini; the Mac's `Spark`, Sukrara
 * Aura's SPEC.md §6.5). A logarithmic time axis that ends at now (the last hour takes two thirds of the width, at most
 * 3 hours), a fixed height scale (the box is always [SPAN] mg/dL tall, so a slope always means the same speed), framed on
 * the person's range or panned on the last hour; what runs past the box is squeezed into a fading band instead of cut,
 * and a missed reading breaks the line.
 *
 * The rules speak in shares of the box: x 0 = the oldest age shown, 1 = now; y 0 = the box's top, 1 = its bottom.
 */
internal object MiniGraph {
    /** The box's height, mg/dL (70 to 180 fits with room). */
    const val SPAN = 140.0

    /** The oldest age shown and the series' step, minutes; how far a reading may be from its step. */
    const val MAX_AGE = 180.0
    const val STEP = 5.0
    const val TOLERANCE = 2.5

    /** The band past each edge that what runs over is squeezed into. */
    const val BAND = 4.0 / 14

    /** How much of that band the drawing keeps room for: what is squeezed further is almost gone. */
    private const val BAND_ROOM = 0.6f

    /** The end dot's radius, the line and the limits, as shares of the box's height, with the least they are (dp). */
    private const val DOT = 0.097f
    private const val LINE = 0.071f
    private const val LIMIT = 0.025f
    private const val DOT_DP = 3.8f
    private const val LINE_DP = 2.7f

    /** The line once the reading is old. */
    private const val OLD_ALPHA = 0.5f

    /** One step of the series: [age] minutes before now, its reading or null = missed. */
    class Step(
        val age: Double,
        val mgdl: Int?,
    )

    /** x of a reading [age] minutes old. */
    fun x(age: Double): Double = 1 - ln(1 + age / 10) / ln(1 + MAX_AGE / 10)

    /** One step every [STEP] minutes back from the newest reading, newest first, as far back as the box reaches. */
    fun series(
        readings: List<GlucosePoint>,
        nowS: Long,
    ): List<Step> {
        var latest: GlucosePoint? = null
        for (p in readings) if (latest == null || p.t > latest.t) latest = p
        val last = latest ?: return emptyList()
        val reach = ((MAX_AGE + STEP) * 60).toLong()
        val near = readings.filter { it.t >= last.t - reach }
        val a0 = max(0.0, (nowS - last.t) / 60.0)
        val out = ArrayList<Step>()
        var j = 0
        while (a0 + j * STEP <= MAX_AGE) {
            val t = last.t - (j * STEP * 60).toLong()
            var best: GlucosePoint? = null
            for (p in near) if (best == null || abs(p.t - t) < abs(best.t - t)) best = p
            out += Step(a0 + j * STEP, best?.takeIf { abs(it.t - t) <= TOLERANCE * 60 }?.sgv)
            j++
        }
        return out
    }

    /**
     * The glucose at the box's middle: framed on the last hour and the range [low]–[high] when both fit, else the hour's
     * middle, kept within 0.4 of the box from the newest value. Null = no reading in reach.
     */
    fun mid(
        series: List<Step>,
        low: Int,
        high: Int,
    ): Double? {
        val first = series.firstOrNull() ?: return null
        val last = first.mgdl ?: return null
        var least = last
        var most = last
        // the last hour's steps, counted (its age would miss the sixtieth minute by a rounding)
        for (s in series.take((60 / STEP).toInt() + 1)) {
            val v = s.mgdl ?: continue
            least = min(least, v)
            most = max(most, v)
        }
        val top = max(most, high)
        val bottom = min(least, low)
        if (top - bottom <= SPAN) return (top + bottom) / 2.0
        return ((least + most) / 2.0).coerceIn(last - 0.4 * SPAN, last + 0.4 * SPAN)
    }

    /** y of [mgdl], not squeezed. */
    fun y(
        mgdl: Double,
        mid: Double,
    ): Double = 0.5 - (mgdl - mid) / SPAN

    /** [y] squeezed into the band past the edge it crossed. */
    fun squeeze(y: Double): Double =
        when {
            y < 0 -> -BAND * (1 - exp(y / BAND))
            y > 1 -> 1 + BAND * (1 - exp((1 - y) / BAND))
            else -> y
        }

    /** The strength of what is drawn at the squeezed [y]: 1 inside the box, 0.45 halfway into the band, 0.15 at its end. */
    fun strength(y: Double): Double {
        val out = maxOf(-y, y - 1, 0.0) / BAND
        return max(0.15, if (out <= 0.5) 1 - 1.1 * out else 0.45 - 0.6 * (out - 0.5))
    }

    /** The colours: the [line], the range's [limits] and the labels, the range's own [band] and the newest reading's [dot]. */
    class Inks(
        val line: Int,
        val limits: Int,
        val band: Int,
        val dot: Int,
    )

    /** The axis labels, [size] px tall: the range's limits as [limit] writes them, and how long ago as [ago] writes it (s). */
    class Labels(
        val size: Float,
        val limit: (Int) -> String,
        val ago: (Long) -> String,
    )

    /**
     * Draws the mini graph of [readings] up to [nowS] in [area] ([d] px per dp): the range of [bands] between its dotted
     * limits, the line and the newest reading's dot, hollow without a [trend] and once [old], when the line dims too.
     * What it drew goes into [rec] (`mini`, `mini.dot`, `mini.label`); nothing without a reading in the last 3 hours.
     */
    fun draw(
        cv: Canvas,
        area: RectF,
        readings: List<GlucosePoint>,
        nowS: Long,
        bands: Bands,
        old: Boolean,
        trend: Boolean,
        inks: Inks,
        d: Float,
        labels: Labels?,
        rec: CardLayout,
    ) {
        val b = bands.sane()
        val series = series(readings, nowS)
        val mid = mid(series, b.low, b.high) ?: return
        val text = labels?.let { labelPaint(it.size, inks.limits) }
        val limits = listOf(b.high, b.low)
        val room = if (labels != null && text != null) limits.maxOf { text.measureText(labels.limit(it)) } + labels.size * 0.35f else 0f
        val row = if (labels != null) labels.size * 1.25f else 0f

        // the box in the area: the band's room over and under it, the dot's right of now, the labels' beside and under it
        val band = BAND.toFloat()
        val h = (area.height() - row) / (1 + 2 * band * BAND_ROOM)
        val dotR = max(DOT * h, DOT_DP * d)
        val stroke = max(LINE * h, LINE_DP * d)
        val box = RectF(area.left + stroke / 2, 0f, area.right - room - dotR, 0f)
        box.top = area.top + band * BAND_ROOM * h
        box.bottom = box.top + h
        if (h <= 0 || box.width() <= 0) return

        fun px(age: Double) = box.left + box.width() * x(age).toFloat()

        fun raw(v: Int) = y(v.toDouble(), mid)

        fun py(y: Double) = box.top + h * squeeze(y).toFloat()

        drawRange(cv, box, limits.map(::raw), inks)
        val end = drawLine(cv, box, series, ::px, { py(raw(it)) }, stroke, dotR, if (old) OLD_ALPHA else 1f, inks.line)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = inks.dot }
        if (trend && !old) {
            cv.drawCircle(end.first, end.second, dotR, dot)
        } else {
            dot.style = Paint.Style.STROKE
            dot.strokeWidth = dotR * 0.5f
            cv.drawCircle(end.first, end.second, dotR * 0.75f, dot)
        }
        rec.add("mini", area, "${MAX_AGE.toInt() / 60}h", exact = true)
        rec.add(
            "mini.dot",
            RectF(end.first - dotR, end.second - dotR, end.first + dotR, end.second + dotR),
            if (trend && !old) "filled" else "hollow",
        )
        if (labels != null && text != null) drawLabels(cv, area, box, limits.map { it to raw(it) }, labels, text, rec, ::px)
    }

    /** The range between its limits, inside the box only, and the limits as dotted lines, faded where they are squeezed. */
    private fun drawRange(
        cv: Canvas,
        box: RectF,
        limits: List<Double>,
        inks: Inks,
    ) {
        val h = box.height()
        val (high, low) = limits.map { it.coerceIn(0.0, 1.0).toFloat() }
        if (low > high) cv.drawRect(box.left, box.top + h * high, box.right, box.top + h * low, Paint().apply { color = inks.band })
        val line =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = LIMIT * h
                strokeCap = Paint.Cap.ROUND
                pathEffect = DashPathEffect(floatArrayOf(LIMIT * h * 1.15f, LIMIT * h * 3.15f), 0f)
            }
        for (raw in limits) {
            val y = squeeze(raw)
            line.color = ColorUtils.setAlphaComponent(inks.limits, (Color.alpha(inks.limits) * strength(y)).toInt())
            val at = box.top + h * y.toFloat()
            cv.drawLine(box.left, at, box.right, at, line)
        }
    }

    /**
     * The line, oldest to newest, broken at a missed reading (a lone one between two is a dot). It is drawn opaque in one
     * layer that fades at once, by height past the box and to [alpha], so no joint adds up to a darker spot; the end dot's
     * place is cut out of it. Returns where it ends.
     */
    private fun drawLine(
        cv: Canvas,
        box: RectF,
        series: List<Step>,
        px: (Double) -> Float,
        py: (Int) -> Float,
        stroke: Float,
        dotR: Float,
        alpha: Float,
        color: Int,
    ): Pair<Float, Float> {
        val path = Path()
        val lone = ArrayList<Pair<Float, Float>>()
        for (i in series.indices.reversed()) {
            val v = series[i].mgdl ?: continue
            val x = px(series[i].age)
            val y = py(v)
            val before = series.getOrNull(i + 1)?.mgdl != null
            val after = series.getOrNull(i - 1)?.mgdl != null
            when {
                before -> path.lineTo(x, y)
                after -> path.moveTo(x, y)
                else -> lone += x to y
            }
        }
        val end = px(series.first().age) to py(checkNotNull(series.first().mgdl))
        val h = box.height()
        val over = h * BAND.toFloat()
        val layer = RectF(box.left - stroke, box.top - over - stroke, box.right + dotR, box.bottom + over + stroke)
        val ink =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
        val saved = cv.saveLayerAlpha(layer, (255 * alpha).toInt())
        cv.drawPath(path, ink)
        ink.style = Paint.Style.FILL
        for ((x, y) in lone) cv.drawCircle(x, y, stroke / 2, ink)
        cv.drawCircle(end.first, end.second, dotR, Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT })
        val mask =
            Paint().apply {
                blendMode = BlendMode.DST_IN
                shader = fade(box.top - over, box.bottom + over)
            }
        cv.drawRect(layer, mask)
        cv.restoreToCount(saved)
        return end
    }

    /** [strength] by height from [top] to [bottom], the ends of the bands, as a mask. */
    private fun fade(
        top: Float,
        bottom: Float,
    ): Shader {
        val whole = 1 + 2 * BAND
        val stops = doubleArrayOf(-BAND, -BAND / 2, 0.0, 1.0, 1 + BAND / 2, 1 + BAND)
        return LinearGradient(
            0f,
            top,
            0f,
            bottom,
            IntArray(stops.size) { ColorUtils.setAlphaComponent(Color.BLACK, (255 * strength(stops[it])).toInt()) },
            FloatArray(stops.size) { ((stops[it] + BAND) / whole).toFloat() },
            Shader.TileMode.CLAMP,
        )
    }

    /** The limits beside their lines (one whose line has run out of the box is left out), and how long ago under it. */
    private fun drawLabels(
        cv: Canvas,
        area: RectF,
        box: RectF,
        limits: List<Pair<Int, Double>>,
        labels: Labels,
        text: Paint,
        rec: CardLayout,
        px: (Double) -> Float,
    ) {
        val size = labels.size

        fun write(
            s: String,
            x: Float,
            base: Float,
        ) {
            cv.drawText(s, x, base, text)
            rec.add("mini.label", RectF(x, base - size * 0.72f, x + text.measureText(s), base), s)
        }
        var above = Float.NEGATIVE_INFINITY
        for ((v, y) in limits) {
            val at = box.top + box.height() * y.toFloat()
            if (y < -0.04 || y > 1.04 || at - above < size * 1.1f) continue
            val s = labels.limit(v)
            write(s, area.right - text.measureText(s), at + size * 0.36f)
            above = at
        }
        val tick =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = ColorUtils.setAlphaComponent(text.color, 0x59)
                strokeWidth = LIMIT * box.height() * 0.85f
            }
        var after = Float.NEGATIVE_INFINITY
        for (age in listOf(MAX_AGE, 60.0, 10.0)) {
            val x = px(age)
            val s = labels.ago((age * 60).toLong())
            if (age < MAX_AGE) cv.drawLine(x, box.top, x, box.bottom, tick)
            // under its line, never into its neighbour nor past the area
            val left = (x - if (age < MAX_AGE) text.measureText(s) * 0.15f else 0f).coerceAtMost(area.right - text.measureText(s))
            if (left < after + size * 0.4f) continue
            write(s, left, area.bottom - size * 0.08f)
            after = left + text.measureText(s)
        }
    }

    private fun labelPaint(
        size: Float,
        color: Int,
    ) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
    }
}
