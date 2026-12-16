// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * THE mode bands (docs/50 "The chart", docs/54 G4; contracts/graph/pump/bands.json; the Mac's `PumpBands` the same): a
 * pump state's time tints the chart's background (the range areas and the hour grid), never the readings, the marks,
 * the area or the floor line. Less and more insulin shift the range areas' hue (violet, amber) with a very faint tint
 * outside them; a pause fades the range areas and the grid, with faint hatching in each area's colour (red when the
 * pump stopped itself or a pause ran past its end); automation limited and manual lay a dot screen in each area's
 * colour; sleep a faint indigo; the pump holding basal back half the pause's fade. Where states overlap, the
 * highest-ranked band switched on shows.
 *
 * The blends are the W3C / PDF non-separable ones (`BlendMode.HUE` / `SATURATION`, the Mac's `CGBlendMode.hue` /
 * `.saturation`), computed on each range area's own colour and drawn at the area's own opacity: on a neutral ground that
 * is the same picture as blending over the ground, and it needs no solid ground, so it works on every surface (the app
 * panel sits on the screen's own background, a widget on the launcher's).
 */
object PumpBands {
    /** Highest first: where states overlap, the first switched on shows. */
    val RANK =
        listOf(
            FloorKind.STOPPED,
            FloorKind.PAUSED,
            FloorKind.LIMITED,
            FloorKind.MANUAL,
            FloorKind.MORE,
            FloorKind.LESS,
            FloorKind.SLEEP,
            FloorKind.HOLDING,
        )

    /** The statuses that shade the graph as Sukrara starts (docs/50: all but sleep), each while it is on the line. */
    val DEFAULTS: Set<FloorKind> = FloorKind.entries.toSet() - FloorKind.FLOWING - FloorKind.SLEEP

    // which band shows

    /** The bands drawn, oldest first: at each moment the highest-ranked state whose band is [on]. */
    fun resolve(
        states: List<StateSpan>,
        on: Set<FloorKind>,
    ): List<StateSpan> {
        val cuts = states.flatMapTo(sortedSetOf()) { listOf(it.start, it.end) }.toList()
        val out = ArrayList<StateSpan>()
        for (i in 0 until cuts.size - 1) {
            val a = cuts[i]
            val b = cuts[i + 1]
            val here = states.filter { it.start <= a && it.end >= b && it.kind in on }.map { it.kind }
            val k = RANK.firstOrNull { it in here } ?: continue
            val l = out.lastOrNull()
            if (l != null && l.kind == k && l.end == a) out[out.size - 1] = l.copy(end = b) else out += StateSpan(k, a, b)
        }
        return out
    }

    /** A band on the plot: [a]…[b] px. */
    internal data class Drawn(
        val kind: FloorKind,
        val a: Float,
        val b: Float,
    )

    /**
     * The bands of the window [from]…[end] on a plot [left]…[right]: clipped to it (an edge at the plot's edge stays
     * there), the others on whole pixels ([snap], so the range areas' pieces meet without a seam); a band narrower than
     * 2.5 dp widened about its middle, its neighbours trimmed to it.
     */
    internal fun layout(
        bands: List<StateSpan>,
        from: Long,
        end: Long,
        left: Float,
        right: Float,
        d: Float,
        snap: (Float) -> Float = { it.roundToInt().toFloat() },
    ): List<Drawn> {
        val span = max(1L, end - from).toFloat()

        fun x(t: Long) = left + (t - from) / span * (right - left)
        val out = ArrayList<Pair<Drawn, Boolean>>()
        for (s in bands) {
            if (s.end <= from || s.start >= end) continue
            var a = if (s.start <= from) left else snap(x(s.start))
            var b = if (s.end >= end) right else snap(x(s.end))
            var wide = false
            if (b - a < 2.5f * d) {
                val m = (x(max(s.start, from)) + x(min(s.end, end))) / 2
                a = max(left, snap(m - 1.25f * d))
                b = min(right, snap(m + 1.25f * d))
                wide = true
            }
            out += Drawn(s.kind, a, b) to wide
        }
        for (i in out.indices) {
            if (!out[i].second) continue
            if (i > 0) out[i - 1] = out[i - 1].copy(first = out[i - 1].first.copy(b = min(out[i - 1].first.b, out[i].first.a)))
            if (i + 1 < out.size) {
                out[i + 1] = out[i + 1].copy(first = out[i + 1].first.copy(a = max(out[i + 1].first.a, out[i].first.b)))
            }
        }
        return out.map { it.first }.filter { it.b > it.a }
    }

    // colours

    private fun lum(c: PumpRgb) = 0.3 * c.r + 0.59 * c.g + 0.11 * c.b

    private fun clip(c: PumpRgb): PumpRgb {
        val l = lum(c)
        val n = minOf(c.r, c.g, c.b)
        val x = maxOf(c.r, c.g, c.b)
        var v = doubleArrayOf(c.r, c.g, c.b)
        if (n < 0) v = DoubleArray(3) { l + (v[it] - l) * l / (l - n) }
        if (x > 1) v = DoubleArray(3) { l + (v[it] - l) * (1 - l) / (x - l) }
        return PumpRgb(v[0], v[1], v[2])
    }

    private fun setLum(
        c: PumpRgb,
        l: Double,
    ): PumpRgb {
        val d = l - lum(c)
        return clip(PumpRgb(c.r + d, c.g + d, c.b + d))
    }

    private fun sat(c: PumpRgb) = maxOf(c.r, c.g, c.b) - minOf(c.r, c.g, c.b)

    private fun setSat(
        c: PumpRgb,
        s: Double,
    ): PumpRgb {
        val v = doubleArrayOf(c.r, c.g, c.b)
        val i = listOf(0, 1, 2).sortedBy { v[it] }
        val o = DoubleArray(3)
        if (v[i[2]] > v[i[0]]) {
            o[i[1]] = (v[i[1]] - v[i[0]]) * s / (v[i[2]] - v[i[0]])
            o[i[2]] = s
        }
        return PumpRgb(o[0], o[1], o[2])
    }

    /** [source]'s hue at [alpha] over the opaque [backdrop] (its saturation and luminosity): `BlendMode.HUE`. */
    internal fun hue(
        backdrop: PumpRgb,
        source: PumpRgb,
        alpha: Double,
    ) = PumpTone.over(setLum(setSat(source, sat(backdrop)), lum(backdrop)), alpha, backdrop)

    /** [source]'s saturation at [alpha] over the opaque [backdrop]: `BlendMode.SATURATION`. */
    internal fun saturation(
        backdrop: PumpRgb,
        source: PumpRgb,
        alpha: Double,
    ) = PumpTone.over(setLum(setSat(backdrop, sat(source)), lum(backdrop)), alpha, backdrop)

    internal fun less(dark: Boolean) = TreatmentMarks.color(TreatmentMarks.palette(dark), "long")

    internal fun more(dark: Boolean) = if (dark) 0xFFFFD045.toInt() else 0xFF9A7300.toInt()

    internal fun sleep(dark: Boolean) = if (dark) 0xFF9FA8DA.toInt() else 0xFF3949AB.toInt()

    private val GREY = PumpRgb.of(0xFF808080.toInt())
    private const val WHITE = 0xFFFFFFFF.toInt()

    /**
     * A range area's colour inside a band and its opacity's factor (null = unchanged): the hue of less / more insulin
     * (amber hue only: no saturation pass, round 17), the colour gone for a pause (most of its strength too), 80 % of it
     * and half its strength gone for the pump holding.
     */
    internal fun look(
        k: FloorKind,
        row: PumpRgb,
        dark: Boolean,
    ): Pair<PumpRgb, Double>? =
        when (k) {
            FloorKind.LESS -> hue(row, PumpRgb.of(less(dark)), 0.9) to 1.0
            FloorKind.MORE -> hue(row, PumpRgb.of(more(dark)), 0.9) to 1.0
            FloorKind.PAUSED, FloorKind.STOPPED -> saturation(row, GREY, 1.0) to 0.3
            FloorKind.HOLDING -> saturation(row, GREY, 0.8) to 0.45
            else -> null
        }

    /** The hour grid's opacity factor inside a band: the pause's fade reaches the grid too. */
    internal fun gridFactor(k: FloorKind) =
        when (k) {
            FloorKind.PAUSED, FloorKind.STOPPED -> 0.3f
            FloorKind.HOLDING -> 0.45f
            else -> 1f
        }

    /** The grid's factor at [x]. */
    internal fun gridFactor(
        x: Float,
        bands: List<Drawn>,
    ) = bands.firstOrNull { x >= it.a && x < it.b }?.let { gridFactor(it.kind) } ?: 1f

    // drawing

    /** A range area across the plot: [top]…[bottom] px, its colour (opaque) and opacity (0…255). */
    internal class Row(
        val top: Float,
        val bottom: Float,
        val color: Int,
        val alpha: Int,
    )

    /** The range areas from [left] to [right], each band's piece in its look ([look]); no bands: one rect each. */
    internal fun fillRows(
        cv: Canvas,
        rows: List<Row>,
        bands: List<Drawn>,
        left: Float,
        right: Float,
        dark: Boolean,
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        for (row in rows) {
            fun piece(
                a: Float,
                b: Float,
                c: Int,
            ) {
                if (b <= a) return
                fill.color = c
                cv.drawRect(a, row.top, b, row.bottom, fill)
            }
            val plain = ColorUtils.setAlphaComponent(row.color, row.alpha)
            var x = left
            for (band in bands) {
                piece(x, band.a, plain)
                val lk = look(band.kind, PumpRgb.of(row.color), dark)
                piece(
                    band.a,
                    band.b,
                    lk?.let { ColorUtils.setAlphaComponent(it.first.argb, (row.alpha * it.second).roundToInt()) } ?: plain,
                )
                x = band.b
            }
            piece(x, right, plain)
        }
    }

    private fun Int.a(alpha: Double) = ColorUtils.setAlphaComponent(this, (alpha * 255).roundToInt())

    /**
     * Over the range areas and the grid (before the readings): each band's own marks from the plot's [top] to [floor]
     * (the area's band's floor where it's drawn): the faint tint outside the range areas (less / more), the hatching (a
     * pause, a stop; every other line while the pump holds), the dot screen (limited), an even veil (manual: a person
     * sets the basal, nothing missing), sleep's tint. contracts/graph/pump/bands.json `marks`.
     */
    internal fun drawOver(
        cv: Canvas,
        bands: List<Drawn>,
        rows: List<Row>,
        left: Float,
        top: Float,
        floor: Float,
        pal: GraphPalette,
        d: Float,
    ) {
        val dark = pal.dark
        val fill = Paint()
        for (band in bands) {
            val r = RectF(band.a, top, band.b, floor)
            val save = cv.save()
            cv.clipRect(r)
            when (band.kind) {
                FloorKind.LESS, FloorKind.MORE -> {
                    // a span far above the range still shows it was in the mode
                    outside(cv, r, rows)
                    fill.color = (if (band.kind == FloorKind.LESS) less(dark) else more(dark)).a(if (dark) 0.07 else 0.045)
                    cv.drawRect(r, fill)
                }

                FloorKind.SLEEP -> {
                    fill.color = sleep(dark).a(if (dark) 0.20 else 0.12)
                    cv.drawRect(r, fill)
                }

                FloorKind.LIMITED -> {
                    dotScreen(cv, r, rows, left, pal, d)
                }

                FloorKind.MANUAL -> {
                    fill.color = if (dark) WHITE.a(0.09) else pal.ink.a(0.07)
                    cv.drawRect(r, fill)
                }

                FloorKind.PAUSED, FloorKind.STOPPED -> {
                    hatch(cv, r, rows, band.kind == FloorKind.STOPPED, left, pal, d)
                }

                FloorKind.HOLDING -> {
                    hatch(cv, r, rows, false, left, pal, d, every = 2)
                }

                FloorKind.FLOWING -> {
                    Unit
                }
            }
            cv.restoreToCount(save)
        }
    }

    /** Clips to [r] without the range areas. */
    private fun outside(
        cv: Canvas,
        r: RectF,
        rows: List<Row>,
    ) {
        val p = Path().apply { fillType = Path.FillType.EVEN_ODD }
        p.addRect(r, Path.Direction.CW)
        for (row in rows) p.addRect(r.left, row.top, r.right, row.bottom, Path.Direction.CW)
        cv.clipPath(p)
    }

    /**
     * Faint 45° lines, 5 dp apart from the plot's left (neighbouring bands line up), each stretch in the colour of the
     * range area it crosses (soft ink outside them); all red when the pump stopped ([alarm]); [every] = 2 draws every
     * other line.
     */
    private fun hatch(
        cv: Canvas,
        r: RectF,
        rows: List<Row>,
        alarm: Boolean,
        left: Float,
        pal: GraphPalette,
        d: Float,
        every: Int = 1,
    ) {
        val dark = pal.dark
        val step = 5 * d * every
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.8f * d }

        fun lines(c: Int) {
            paint.color = c
            val h = r.height()
            var x0 = left + floor((r.left - h - left) / step) * step
            while (x0 < r.right) {
                cv.drawLine(x0, r.bottom, x0 + h, r.top, paint)
                x0 += step
            }
        }
        if (alarm) {
            lines(pal.low.a(if (dark) 0.45 else 0.32))
            return
        }
        val s = cv.save()
        outside(cv, r, rows)
        lines(pal.inkSoft.a(if (dark) 0.26 else 0.18))
        cv.restoreToCount(s)
        for (row in rows) {
            val k = cv.save()
            cv.clipRect(r.left, row.top, r.right, row.bottom)
            lines(row.color.a(if (dark) 0.55 else 0.42))
            cv.restoreToCount(k)
        }
    }

    /**
     * A fine hexagonal dot screen, each dot in the colour of the range area it sits in (soft ink outside them): no tint
     * and no fade, so it can't read as a pause (insulin still flows; the loop just isn't steering it).
     */
    private fun dotScreen(
        cv: Canvas,
        r: RectF,
        rows: List<Row>,
        left: Float,
        pal: GraphPalette,
        d: Float,
    ) {
        val dark = pal.dark
        val step = 4.6f * d
        val dr = 0.62f * d
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        fun colour(y: Float): Int {
            for (row in rows) if (y >= row.top && y <= row.bottom) return row.color.a(if (dark) 0.62 else 0.5)
            return pal.inkSoft.a(if (dark) 0.34 else 0.26)
        }
        var i = 0
        var y = r.top + step / 2
        while (y < r.bottom) {
            // a fixed phase from the plot's left, so neighbouring bands line up
            val off = if (i % 2 == 0) 0f else step / 2
            var x = left + floor((r.left - left) / step) * step + off
            paint.color = colour(y)
            while (x < r.right + step) {
                cv.drawCircle(x, y, dr, paint)
                x += step
            }
            y += step * 0.866f
            i++
        }
    }
}
