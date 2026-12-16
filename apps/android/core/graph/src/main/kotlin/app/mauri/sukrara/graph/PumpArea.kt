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
import androidx.core.graphics.PathParser
import app.mauri.sukrara.core.graph.R
import app.mauri.sukrara.core.model.AmountText
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpAmount
import kotlin.math.max
import kotlin.math.min

/**
 * The pump's band under the plot (docs/50 "The chart"; the Mac's PumpArea the same): the active-insulin area in a
 * padding band of its own at the plot panel's bottom, its value in the values column at the band's level, and the
 * floor line under it with its segments, icons and extended stretches. It gives way where the plot would drop under
 * [MIN_PLOT_DP] ([fits]); the header's shape keeps the number there.
 */
object PumpArea {
    /** The plot keeps at least this (dp) beside the band; under it the band gives way. */
    const val MIN_PLOT_DP = 56f

    /** The gap between the plot and the area's band, and the band's height (dp). */
    const val GAP_DP = 3f
    const val AREA_DP = 24f

    /** The floor line's centre under the plot's bottom, with the area over it (dp). */
    const val FLOOR_DP = 29f

    /** What stands under the plot: the active insulin graph ([area]), the pump status line ([line]), or both. */
    data class Strip(
        val area: Boolean = true,
        val line: Boolean = true,
    ) {
        val any: Boolean get() = area || line

        /** The line's centre under the plot's bottom (dp): under the area, else with room for its icons alone. */
        val floorDp: Float get() = if (area) FLOOR_DP else GAP_DP + PumpFloor.ICON_DP + 1f + PumpFloor.THICK_DP / 2

        /** Everything it takes under the plot (dp). */
        val dp: Float
            get() =
                when {
                    line -> floorDp + PumpFloor.THICK_DP / 2
                    area -> GAP_DP + AREA_DP + 1f
                    else -> 0f
                }

        /** How far the plot's shading goes down into it (dp): to the line. */
        val shadeDp: Float get() = if (area) GAP_DP + AREA_DP else floorDp - PumpFloor.THICK_DP / 2 - 1f
    }

    /** The area's scale reaches at least this (units), so a quiet day stays low. */
    const val MIN_SCALE_U = 3.0

    /** Points further apart than this (s) leave a gap (or the source's own stale step, when longer). */
    const val GAP_S = 900L

    /** The radius of a point with a gap on both sides. */
    private const val LONE_DP = 1.2f

    /**
     * Whether the band fits a chart [areaH] px tall ([d] px per dp, [t] px per dp of text): decided from the surface's
     * size alone (as if the marker lane and the hour row were there), so it never comes and goes with the data.
     */
    fun fits(
        areaH: Float,
        d: Float,
        t: Float,
        under: Strip = Strip(),
    ): Boolean = areaH - 3 * d - GlucoseGraph.TEXT_ROW_DP * t - 12 * d - under.dp * d >= MIN_PLOT_DP * d

    // the states' colours (docs/50: violet less insulin, amber more, indigo sleep): the bands'
    private fun less(dark: Boolean) = PumpBands.less(dark)

    private fun more(dark: Boolean) = PumpBands.more(dark)

    private fun sleep(dark: Boolean) = PumpBands.sleep(dark)

    /** Material Symbols Rounded `report` (filled, even-odd): the stop's octagon. */
    private val REPORT: Path by lazy {
        PathParser
            .createPathFromPathData(
                "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm0-160" +
                    "q17 0 28.5-11.5T520-480v-160q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640v160q0 17 11.5 28.5T480-440Z" +
                    "M363-120q-16 0-30.5-6T307-143L143-307q-11-11-17-25.5t-6-30.5v-234q0-16 6-30.5t17-25.5l164-164q11-11 " +
                    "25.5-17t30.5-6h234q16 0 30.5 6t25.5 17l164 164q11 11 17 25.5t6 30.5v234q0 16-6 30.5T817-307L653-143" +
                    "q-11 11-25.5 17t-30.5 6H363Z",
            ).apply { fillType = Path.FillType.EVEN_ODD }
    }

    /** What the band drew, for the layout record and the spoken sentence. */
    internal class Drawn(
        val value: String?,
        val segments: List<PumpFloor.Drawn>,
    )

    /**
     * Draws the band under the plot ending at [plotBottom], over [left]…[right] for the window [from]…[end]: the area
     * from [card]'s stored series, the band's floor, the floor line, its icons, the extended stretches, and the value
     * at [valuesX] (pushed under the values column's lowest label, [axisBottom], never under the band). [under] = which
     * of the two her settings show here; [line] = the statuses on the line.
     */
    internal fun draw(
        cv: Canvas,
        card: PumpCard,
        chart: PumpChart,
        from: Long,
        end: Long,
        left: Float,
        right: Float,
        plotBottom: Float,
        valuesX: Float,
        areaRight: Float,
        axisBottom: Float?,
        pal: GraphPalette,
        ground: PumpRgb,
        d: Float,
        t: Float,
        under: Strip,
        line: Set<FloorKind>,
        words: CardWords,
        rec: CardLayout,
        dentX: Float? = null,
    ): Drawn {
        val ly = plotBottom + under.floorDp * d
        val insulin = PumpRgb.of(TreatmentMarks.color(TreatmentMarks.palette(pal.dark), "rapid"))
        val drawn =
            if (under.line) PumpFloor.layout(chart.floor.filter { it.kind in line }, from, end, left, right, d) else emptyList()
        val value =
            if (under.area) {
                drawArea(
                    cv,
                    card,
                    chart,
                    from,
                    end,
                    left,
                    right,
                    plotBottom,
                    valuesX,
                    areaRight,
                    axisBottom,
                    pal,
                    ground,
                    insulin,
                    d,
                    t,
                    words,
                    rec,
                    dentX,
                )
            } else {
                null
            }
        if (under.line) {
            drawSegments(cv, drawn, ly, pal, ground, d)
            drawStretches(cv, PumpFloor.stretches(chart.extended, from, end, left, right, d), ly, insulin, ground, d)
            drawIcons(cv, drawn, ly, pal, d, words)
        }
        if (drawn.isNotEmpty()) {
            rec.add(
                "chart.pump.floor",
                info = drawn.joinToString(" ") { it.kind.id + (if (it.iconX != null) "*" else "") },
                exact = true,
            )
        }
        return Drawn(value, drawn)
    }

    /** The active insulin graph: the area from the pump's own numbers, its floor and today's number; what that says. */
    private fun drawArea(
        cv: Canvas,
        card: PumpCard,
        chart: PumpChart,
        from: Long,
        end: Long,
        left: Float,
        right: Float,
        plotBottom: Float,
        valuesX: Float,
        areaRight: Float,
        axisBottom: Float?,
        pal: GraphPalette,
        ground: PumpRgb,
        insulin: PumpRgb,
        d: Float,
        t: Float,
        words: CardWords,
        rec: CardLayout,
        dentX: Float?,
    ): String? {
        val dark = pal.dark
        val bandTop = plotBottom + GAP_DP * d
        val bandBot = bandTop + AREA_DP * d
        val span = max(1L, end - from).toFloat()

        fun x(tt: Long) = left + (tt - from) / span * (right - left)
        val gapS = max(GAP_S, card.stale)
        val pts = chart.iob.filter { it.t >= from - gapS && it.t <= end + gapS }
        val scale = max(MIN_SCALE_U, pts.filter { it.t in from..end }.maxOfOrNull { it.units } ?: 0.0)

        fun y(u: Double) = bandBot - (u.coerceIn(0.0, scale) / scale).toFloat() * AREA_DP * d
        // the runs between gaps: each an area down to the band's floor and its line
        val runs = ArrayList<MutableList<app.mauri.sukrara.core.model.pump.IobPoint>>()
        for (p in pts) {
            val run = runs.lastOrNull()
            if (run != null && p.t - run.last().t <= gapS) run += p else runs += mutableListOf(p)
        }
        // the badge stack's dent ([PumpDent.bandX]): the area starts there, fading in over [PumpDent.FADE_DP]
        val bl = max(left, dentX ?: left)
        val fade = if (bl > left) PumpDent.FADE_DP * d else 0f

        fun faded(draw: () -> Unit) {
            if (fade <= 0f) return draw()
            val layer = cv.saveLayer(bl - 1 * d, plotBottom, right + 1 * d, bandBot + 2 * d, null)
            draw()
            cv.drawRect(
                bl - 1 * d,
                plotBottom,
                bl + fade,
                bandBot + 2 * d,
                Paint().apply {
                    shader = LinearGradient(bl, 0f, bl + fade, 0f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    blendMode = BlendMode.DST_OUT
                },
            )
            cv.restoreToCount(layer)
        }
        cv.save()
        cv.clipRect(bl, plotBottom, right, bandBot + 1 * d)
        val fill =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = insulin.argb
                alpha = if (dark) 0x3D else 0x29
            }
        faded {
            for (run in runs) {
                val area = Path()
                area.moveTo(x(run.first().t), bandBot)
                for (p in run) area.lineTo(x(p.t), y(p.units))
                area.lineTo(x(run.last().t), bandBot)
                area.close()
                cv.drawPath(area, fill)
            }
        }
        // the band's floor, so the row under it stays apart
        cv.drawRect(bl, bandBot, right, bandBot + 1 * d, Paint().apply { color = pal.grid })
        val line =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.1f * d
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                color = PumpTone.over(insulin, 0.75, ground).argb
            }
        faded {
            for (run in runs) {
                // one point alone (the first after a gap) has no line yet: a dot, so it shows with the number
                run.singleOrNull()?.let { q ->
                    cv.drawCircle(x(q.t), y(q.units), LONE_DP * d, Paint(line).apply { style = Paint.Style.FILL })
                }
                if (run.size == 1) continue
                val p = Path()
                run.forEachIndexed { i, q -> if (i == 0) p.moveTo(x(q.t), y(q.units)) else p.lineTo(x(q.t), y(q.units)) }
                cv.drawPath(p, line)
            }
        }
        cv.restore()
        rec.add("chart.pump.band", RectF(left, bandTop, right, bandBot), "${runs.size} runs", exact = true)
        // the value: the shape's number at the window's end (none past a gap), in the values column at the band's level
        val text = valueAt(card, end)?.let { PumpAmount.units(it, words.locale) }
        if (text != null) {
            val font =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = insulin.argb
                    textSize = 10 * t
                    typeface = Typeface.create(Typeface.DEFAULT, 700, false)
                }
            // within the column: a long number steps down rather than reach past the card's edge
            val room = areaRight - valuesX
            while (font.measureText(text) > room && font.textSize > 7 * t) font.textSize -= 0.5f * t
            val capH = font.textSize * 0.72f
            val clear = (axisBottom ?: Float.NEGATIVE_INFINITY) + 3 * d + capH
            val base = min(max(bandTop + AREA_DP * d / 2 + capH / 2, clear), bandBot)
            cv.drawText(text, valuesX, base, font)
            rec.add("chart.pump.value", RectF(valuesX, base - capH, valuesX + font.measureText(text), base), text, exact = true)
        }
        return text
    }

    /** Each segment on the line at [ly]: limited dotted, holding an outline, the others a solid capsule ([colour]). */
    internal fun drawSegments(
        cv: Canvas,
        drawn: List<PumpFloor.Drawn>,
        ly: Float,
        pal: GraphPalette,
        g: PumpRgb,
        d: Float,
    ) {
        val tt = PumpFloor.THICK_DP * d
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (s in drawn) {
            val a = s.a + 0.6f * d
            val b = s.b - 0.6f * d
            if (b <= a) continue
            when (s.kind) {
                FloorKind.LIMITED -> {
                    // round dots in the soft ink: the pump runs on its fallback
                    val dots =
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            style = Paint.Style.STROKE
                            color = colour(s.kind, pal, g).argb
                            strokeWidth = tt
                            strokeCap = Paint.Cap.ROUND
                            pathEffect = DashPathEffect(floatArrayOf(0.01f, DOTS_DP * d), 0f)
                        }
                    cv.drawLine(a + tt / 2, ly, max(a + tt / 2, b - tt / 2), ly, dots)
                }

                FloorKind.HOLDING -> {
                    // the pause's capsule as an outline: nothing went in, and the pump chose it
                    val w = 0.9f * d
                    val r = RectF(a + w / 2, ly - tt / 2 + w / 2, max(a + w / 2, b - w / 2), ly + tt / 2 - w / 2)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = w
                    paint.color = colour(s.kind, pal, g).argb
                    cv.drawRoundRect(r, r.height() / 2, r.height() / 2, paint)
                }

                else -> {
                    paint.style = Paint.Style.FILL
                    paint.color = colour(s.kind, pal, g).argb
                    val rr = min(tt / 2, (b - a) / 2)
                    cv.drawRoundRect(a, ly - tt / 2, b, ly + tt / 2, rr, tt / 2, paint)
                }
            }
        }
    }

    /** The distance between a limited segment's round dots (dp). */
    const val DOTS_DP = 4.8f

    /** A segment's colour, opaque over the ground [g] (contracts/graph/pump/bands.json `line`): 3:1 on the card's at least. */
    internal fun colour(
        k: FloorKind,
        pal: GraphPalette,
        g: PumpRgb,
    ): PumpRgb {
        val dark = pal.dark
        val soft = PumpRgb.of(pal.inkSoft)
        return when (k) {
            FloorKind.STOPPED -> PumpRgb.of(pal.low)

            FloorKind.PAUSED, FloorKind.HOLDING -> PumpTone.over(soft, if (dark) 0.7 else 0.8, g)

            // a person sets the basal: the ink, far from the suspended grey
            FloorKind.MANUAL -> PumpTone.over(PumpRgb.of(pal.ink), 0.75, g)

            FloorKind.LESS -> PumpTone.over(PumpRgb.of(less(dark)), if (dark) 0.9 else 0.8, g)

            FloorKind.MORE -> PumpTone.over(PumpRgb.of(more(dark)), 0.9, g)

            FloorKind.SLEEP -> PumpTone.over(PumpRgb.of(sleep(dark)), if (dark) 0.8 else 0.7, g)

            else -> soft
        }
    }

    /** The extended bolus's slow part: a treatment's mute line, opaque, a chevron while it runs, a tick where it ended. */
    private fun drawStretches(
        cv: Canvas,
        stretches: List<PumpFloor.Stretch>,
        ly: Float,
        insulin: PumpRgb,
        g: PumpRgb,
        d: Float,
    ) {
        if (stretches.isEmpty()) return
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 2 * d
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                color = PumpTone.over(insulin, 0xB0 / 255.0, g).argb
            }
        for (s in stretches) {
            val p = Path()
            p.moveTo(s.a, ly)
            p.lineTo(s.b, ly)
            if (s.running) {
                if (s.b - s.a > 8 * d) {
                    p.moveTo(s.b - 3 * d, ly - 3 * d)
                    p.lineTo(s.b, ly)
                    p.lineTo(s.b - 3 * d, ly + 3 * d)
                }
            } else {
                p.moveTo(s.b, ly - 3 * d)
                p.lineTo(s.b, ly + 3 * d)
            }
            cv.drawPath(p, paint)
        }
    }

    /** Each segment's icon over its start, its ink centred in its box; a manual temp's % after the hand. */
    private fun drawIcons(
        cv: Canvas,
        drawn: List<PumpFloor.Drawn>,
        ly: Float,
        pal: GraphPalette,
        d: Float,
        words: CardWords,
    ) {
        val tt = PumpFloor.THICK_DP * d
        val gh = PumpFloor.ICON_DP * d
        val top = ly - tt / 2 - gh - 1 * d
        val soft = PumpRgb.of(pal.inkSoft).argb
        var lastEnd = Float.NEGATIVE_INFINITY
        for (s in drawn) {
            val gx = s.iconX
            if (gx != null) {
                floorIcon(cv, s.kind, RectF(gx, top, gx + gh, top + gh), pal, d)
                lastEnd = gx + gh
            }
            val pct = s.percent ?: continue
            if (s.kind != FloorKind.MANUAL) continue
            val label = words.pumpPercent(pct)
            val font =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = soft
                    textSize = 8.5f * d
                    typeface = Typeface.create(Typeface.DEFAULT, 700, false)
                }
            val tx = max(s.a, lastEnd + 2 * d)
            val w = font.measureText(label)
            if (tx + w > s.b + 6 * d) continue
            val base = ly - tt / 2 - 2.5f * d
            val halo =
                Paint(font).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2.5f * d
                    strokeJoin = Paint.Join.ROUND
                    blendMode = BlendMode.DST_OUT
                }
            cv.drawText(label, tx, base, halo)
            cv.drawText(label, tx, base, font)
            lastEnd = tx + w
        }
    }

    /** [kind]'s floor-line icon in [box] (its own height = the icon's), as the line draws it; its tile in Settings too ([PumpPreview.tile]). */
    internal fun floorIcon(
        cv: Canvas,
        kind: FloorKind,
        box: RectF,
        pal: GraphPalette,
        d: Float,
    ) {
        val gh = box.height()
        val ink = iconColour(kind, pal)
        when (kind) {
            FloorKind.HOLDING -> {
                autoGlyph(cv, box, gh * 0.85f, ink, d)
            }

            FloorKind.PAUSED -> {
                icon(cv, OverrideKind.Paused, box, gh * 0.72f, ink)
            }

            FloorKind.STOPPED -> {
                fit(cv, REPORT, box, gh * 0.86f, ink)
            }

            FloorKind.LIMITED -> {
                icon(cv, OverrideKind.Limited, box, gh * 0.82f, ink)
            }

            FloorKind.MANUAL -> {
                icon(cv, OverrideKind.Manual, box, gh * 0.82f, ink)
            }

            FloorKind.MORE -> {
                icon(cv, OverrideKind.More, box, gh * 0.86f, ink)
            }

            FloorKind.LESS -> {
                icon(cv, OverrideKind.Less, box, gh * 0.86f, ink)
            }

            FloorKind.SLEEP -> {
                icon(cv, OverrideKind.Sleep, box, gh * 0.8f, ink)
            }

            FloorKind.FLOWING -> {}
        }
    }

    /** [kind]'s icon's own colour, over the line and alone in Settings ([PumpPreview.icon]). */
    internal fun iconColour(
        kind: FloorKind,
        pal: GraphPalette,
    ): Int =
        when (kind) {
            FloorKind.STOPPED -> pal.low
            FloorKind.MORE -> more(pal.dark)
            FloorKind.LESS -> less(pal.dark)
            FloorKind.SLEEP -> sleep(pal.dark)
            else -> PumpRgb.of(pal.inkSoft).argb
        }

    /** [k]'s Material icon, its ink fitted to [size] and centred in [box]. */
    private fun icon(
        cv: Canvas,
        k: OverrideKind,
        box: RectF,
        size: Float,
        color: Int,
    ) {
        val inner = RectF(box.centerX() - size / 2, box.centerY() - size / 2, box.centerX() + size / 2, box.centerY() + size / 2)
        PumpIcons.draw(cv, k, inner, color)
    }

    /** [path]'s ink fitted to [size] (its larger side) and centred in [box]. */
    private fun fit(
        cv: Canvas,
        path: Path,
        box: RectF,
        size: Float,
        color: Int,
    ) {
        val ink = RectF()
        path.computeBounds(ink)
        val k = size / max(max(ink.width(), ink.height()), 1f)
        cv.save()
        cv.translate(box.centerX() - ink.centerX() * k, box.centerY() - ink.centerY() * k)
        cv.scale(k, k)
        cv.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        cv.restore()
    }

    /**
     * The pump holding basal back (`outspark`, the owner's pick): the pause's bars hollow, a small four-point sparkle at
     * their top right cut clear of them; its ink [s] tall, centred in [box], in one layer so the cut stays inside it.
     */
    internal fun autoGlyph(
        cv: Canvas,
        box: RectF,
        s: Float,
        color: Int,
        d: Float,
    ) {
        // laid out from (0, 0) like the prototype, then moved so its ink is centred in the box
        val cy = 0.47f * s
        val h = 0.66f * s
        val by = cy + 0.05f * s
        val lw = max(0.75f * d, h * 0.13f)
        val bw = h * 0.38f
        val gap = h * 0.2f
        val right = 2 * bw + gap
        val cx = right + 0.07f * s
        val sy = cy - 0.33f * s
        val r = 0.27f * s
        val ink = RectF(0f, min(by - h / 2, sy - r), cx + r, by + h / 2)
        val dx = box.centerX() - ink.centerX()
        val dy = box.centerY() - ink.centerY()
        val layer = cv.saveLayer(RectF(ink).apply { offset(dx, dy) }.apply { inset(-2 * d, -2 * d) }, null)
        cv.translate(dx, dy)
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = lw
                this.color = color
            }
        for (i in 0..1) {
            val rr = RectF(i * (bw + gap), by - h / 2, i * (bw + gap) + bw, by + h / 2).apply { inset(lw / 2, lw / 2) }
            cv.drawRoundRect(rr, lw * 0.25f, lw * 0.25f, stroke)
        }
        cv.drawCircle(cx, sy, r * 0.95f, Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT })
        val w = r * 0.16f
        val star =
            Path().apply {
                moveTo(cx, sy - r)
                quadTo(cx + w, sy - w, cx + r, sy)
                quadTo(cx + w, sy + w, cx, sy + r)
                quadTo(cx - w, sy + w, cx - r, sy)
                quadTo(cx - w, sy - w, cx, sy - r)
                close()
            }
        cv.drawPath(star, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        cv.restoreToCount(layer)
    }

    /**
     * Active insulin at [t]: the pump's own number now (the shape's) when [t] is at or past it, else the stored series'
     * point at or before [t]; null past a gap or before the series, and null once the pump's data is old at [t] (the
     * shape strikes it and says its age: never a value without it).
     */
    internal fun valueAt(
        card: PumpCard,
        t: Long,
    ): Double? {
        val gapS = max(GAP_S, card.stale)
        if (t >= card.numberT && t - card.numberT >= card.stale) return null
        if (card.iob != null && t >= card.numberT) return card.iob
        return card.chart
            ?.iob
            ?.lastOrNull { it.t <= t }
            ?.takeIf { t - it.t <= gapS }
            ?.units
    }

    /**
     * What TalkBack says of the band at [now]: "Active insulin 5.9 units, basal at 0" (the series' value
     * where it isn't past a gap, then the floor line's state now and an extended bolus going in); null = nothing.
     */
    fun spoken(
        card: PumpCard,
        now: Long,
        w: CardWords,
        windowS: Long = 3 * 3600L,
        active: Boolean = true,
        line: Set<FloorKind> = PumpLook.LINE,
    ): String? {
        val chart = card.chart ?: return null
        val v = valueAt(card, now)?.takeIf { active }
        val amount =
            v?.let {
                val n = PumpAmount.of(it, w.locale)
                w.string(R.string.a11y_pump_active, w.plural(R.plurals.a11y_units, if (n == "1") 1 else 2, n))
            }
        val seg =
            // with the shape said (active false), the header already said the state now (its slot, the shape alone,
            // or its age): only holding adds to it (the shape says 0 units per hour, not why)
            chart.floor
                .lastOrNull { it.start <= now && it.end >= now && it.kind in line }
                ?.takeIf {
                    active || it.kind == FloorKind.HOLDING
                }?.let {
                    w.string(
                        when (it.kind) {
                            FloorKind.HOLDING -> R.string.a11y_floor_holding
                            FloorKind.PAUSED -> R.string.a11y_floor_paused
                            FloorKind.STOPPED -> R.string.a11y_floor_stopped
                            FloorKind.LIMITED -> R.string.a11y_floor_limited
                            FloorKind.MANUAL -> R.string.a11y_floor_manual
                            FloorKind.MORE -> R.string.a11y_floor_more
                            FloorKind.LESS -> R.string.a11y_floor_less
                            else -> R.string.a11y_floor_sleep
                        },
                    )
                }
        val ext =
            if (active &&
                line.isNotEmpty() &&
                chart.extended.any { it.running && it.start <= now && it.end > now }
            ) {
                w.string(R.string.a11y_floor_extended)
            } else {
                null
            }
        // the treatment row's pump marks in the window: the newest unconfirmed bolus, the most serious alarm icon
        val unsure =
            chart.entries.lastOrNull { it.look == MarkLook.UNCONFIRMED && it.t > now - windowS && it.t <= now }?.let { e ->
                val n = e.units?.let { AmountText.of(it, w.locale) }
                w.string(
                    R.string.a11y_pump_unconfirmed,
                    n?.let { w.plural(R.plurals.a11y_units, if (n == "1") 1 else 2, it) } ?: "?",
                )
            }
        val alarm =
            chart.alarms.filter { it.t > now - windowS && it.t <= now }.maxByOrNull { it.icon.rank }?.let {
                w.string(
                    when (it.icon) {
                        AlarmIcon.STOPPED -> R.string.a11y_alarm_stopped
                        AlarmIcon.SIGNAL -> R.string.a11y_alarm_signal
                        AlarmIcon.AUTOMATION -> R.string.a11y_alarm_automation
                    },
                )
            }
        val parts = listOfNotNull(amount, seg, ext, unsure, alarm)
        return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }
}

/** "50%": a manual temp basal's share of the scheduled basal on the floor line. */
internal fun CardWords.pumpPercent(p: Int): String = string(R.string.pump_percent, p.toString())
