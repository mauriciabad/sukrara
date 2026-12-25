// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.graph.stats.Bands
import app.mauri.sukrara.graph.stats.GlucosePoint
import app.mauri.sukrara.graph.stats.GlucoseStats
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The glucose chart, on a plain [Canvas] so Compose, widgets and the notification (bitmaps) show the same picture.
 * Left to right: the % column (below / in / above range), the distribution growing from the plot's left edge (rows of
 * dots; their outline is erased from the lines under them, DST_OUT, so transparent surfaces stay transparent), the
 * plot (bands, grid, level lines, the glucose line, treatment marks) and the values column. Only [GlucoseCard] calls it.
 */
object GlucoseGraph {
    /** Narrowest chart (dp) that still gets the % column. */
    const val PCT_MIN_WIDTH_DP = 240f

    /** The outline erased around the sensor badge (dp). */
    const val BADGE_CUT_DP = 2f

    /** The longest window (s) whose treatment marks get labels (layout/rules.json "treatmentLabels"). */
    const val LABELS_MAX_S = 24 * 3600L

    /** Readings per dp of plot from which the line is drawn as columns. */
    const val DENSE_PER_DP = 6f

    /** The glucose line's strength between its dots (0xBF, the whole line one layer). */
    internal const val LINE_ALPHA = 0xBF

    /** A piece of the line between two dots, in the colour of the later reading's band. */
    internal class Segment(
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
        val color: Int,
    )

    /**
     * The line between the dots: each segment round-capped, all in one layer at [LINE_ALPHA], opaque inside, so where
     * two meet at a sharp peak or one crosses a dot nothing adds up to a darker spot.
     */
    internal fun drawSegments(
        cv: Canvas,
        segs: List<Segment>,
        width: Float,
    ) {
        if (segs.isEmpty()) return
        // the layer only as large as the line (a chart-sized one costs every scroll step)
        val bounds =
            RectF(
                segs.minOf { min(it.x0, it.x1) } - width,
                segs.minOf { min(it.y0, it.y1) } - width,
                segs.maxOf { max(it.x0, it.x1) } + width,
                segs.maxOf { max(it.y0, it.y1) } + width,
            )
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = width
                strokeCap = Paint.Cap.ROUND
            }
        cv.oneLayer(LINE_ALPHA, bounds) {
            for (s in segs) {
                paint.color = s.color
                cv.drawLine(s.x0, s.y0, s.x1, s.y1, paint)
            }
        }
    }

    /** The Now pill's height and its inset from the plot's top-right corner (dp). */
    const val NOW_PILL_DP = 22f
    const val NOW_INSET_DP = 4f

    /** Height of the sensor badge in the hour-label row (dp, at the chart's text scale). */
    const val SENSOR_DP = 10f

    /** The hour labels' row under the plot, and a treatment label's box (dp, at the chart's text scale). */
    const val TEXT_ROW_DP = 14f

    /** The smallest plot that is drawn, each way (dp). */
    const val MIN_PLOT_DP = 20f

    /** What a chart takes at least to keep its line and the lane of what was logged (dp). */
    const val LINE_ROOM_DP = MIN_PLOT_DP + 3f + 12f

    /**
     * The chart's text (hour and value labels, the % column, treatment labels, the sensor badge) grows with the system
     * font size up to this (never smaller than its own size): at 2× it would crowd the plot out (#70).
     */
    const val MAX_TEXT_SCALE = 1.3f

    /** The chart's text scale for the system's [fontScale] (1 … [MAX_TEXT_SCALE]). */
    fun textScale(fontScale: Float): Float = if (fontScale.isNaN()) 1f else fontScale.coerceIn(1f, MAX_TEXT_SCALE)

    /** The side columns' margin (dp) on each side of their widest label (layout/rules.json "gaps"). */
    const val SIDE_GAP_DP = 3f

    /** The distribution: row pitch, dot radius, erased outline (layout/rules.json "distribution"). */
    const val PROFILE_PITCH = 3.6f
    const val PROFILE_R = 1.35f
    const val PROFILE_CUT = 3f

    /** The chart's inputs beyond the style: what to draw and for whom. */
    internal class Input(
        val readings: List<GlucosePoint>,
        val treatments: List<Treatment>,
        val nowS: Long,
        val muteUntil: ((Treatment) -> Long?)?,
        val words: CardWords,
        val latestT: Long?,
        /** A pump card's pump ([CardModel.pump]): its band under the plot ([PumpArea]); null = no pump. */
        val pump: PumpCard? = null,
        /** What the pump band's colours are blended over: the surface's opaque ground. */
        val ground: Int = GraphPalette.LIGHT.bg,
    )

    /** The plot's geometry for one candidate values-column width (the values shown depend on the plot's height). */
    private class Geo(
        val marks: List<Treatment>,
        val left: Float,
        val right: Float,
        val layout: TreatmentMarks.Layout?,
        val lane1: Float,
        val textRow: Boolean,
        val top: Float,
        val bottom: Float,
        val plotBottom: Float,
        val values: List<Pair<Int, Float>>,
        val valW: Float,
    )

    internal fun draw(
        cv: Canvas,
        area: RectF,
        input: Input,
        st: GraphStyle,
        pal: GraphPalette,
        d: Float,
        sensor: SensorBadge.Look?,
        rec: CardLayout,
        view: ChartView?,
        fontScale: Float = 1f,
    ) {
        val nowS = input.nowS
        // px per dp of text: the chart's words grow with the system font size, its geometry doesn't
        val t = d * textScale(fontScale)
        // the window drawn: the view's (scrolled) or the last windowS up to now; everything is about it only
        val end = view?.endS?.coerceAtMost(nowS) ?: nowS
        val from = end - st.windowS
        val b = st.bands.sane()
        val pts = GlucoseStats.window(input.readings, from - 60, end)
        val tir = GlucoseStats.timeInRange(pts, from, end, b)
        val text =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.inkSoft
                textSize = 10 * t
            }
        val pctBig =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.ink
                textSize = 13 * t
                typeface = Typeface.create(Typeface.DEFAULT, 700, false)
            }
        val pctSmall =
            Paint(pctBig).apply {
                textSize = 8.5f * t
                color = pal.inkSoft
                typeface = Typeface.DEFAULT
            }
        val labels = st.axisLabels
        val (lo, inr, hi) = pct3(tir.below, tir.inRange, tir.above)

        fun pctW(v: Int) = pctBig.measureText("$v") + pctSmall.measureText("%")
        val pctLabelW = maxOf(pctW(lo), pctW(inr), pctW(hi))
        // labels only up to LABELS_MAX_S (zoomed far out they'd be crowds); points and mute lines follow the settings
        // (a pump user's mute lines are off by her settings: the pump defaults take them off, PumpLook.defaults)
        val show = if (st.windowS > LABELS_MAX_S) st.marks.withoutLabels() else st.marks
        // the pump's strip under the plot (the active insulin graph, the status line, what her settings show of them), where
        // the plot keeps PumpArea.MIN_PLOT_DP beside it (decided from the size)
        val pumpChart = input.pump?.chart
        val under = PumpArea.Strip(area = st.pumpArea, line = st.pumpLine.isNotEmpty())
        val band = pumpChart != null && under.any && PumpArea.fits(area.height(), d, t, under)
        val strip = if (band) under.dp * d else 0f
        // the pump's own entries among the treatments (an unconfirmed bolus, an announced meal: PumpMarks), each with
        // its look; never a mute line (they quiet no alert)
        val (rowMarks, looks) = pumpChart?.let { PumpMarks.marks(input.treatments, it.entries) } ?: (input.treatments to emptyMap())
        val muteUntil = input.muteUntil?.let { f -> { tr: Treatment -> if (tr.id in looks) null else f(tr) } }
        val shown =
            if (!st.treatments) {
                emptyList()
            } else {
                rowMarks.filter {
                    !it.deleted && it.t in from..end && show.any(it.k) &&
                        (
                            show.has(it.k, MarkShow.POINT) ||
                                ((show.label(it.k) || it.id in looks) && TreatmentMarks.hasAmount(it)) ||
                                (show.has(it.k, MarkShow.LINE) && muteUntil?.invoke(it) != null)
                        )
                }
            }
        // the pump's parts stacked on the sensor badge, and the dent they take from the bottom part ([PumpDent]): a pump
        // card with badges keeps its marker lane, so the stack's room comes from the chart's size alone
        // the pump's alarms with an icon in the window: the treatment row is there for them too
        val alarms = pumpChart?.alarms.orEmpty().filter { it.t in from..end }
        val badges = if (labels) input.pump?.let { PumpBadges.items(it.parts, input.words, st) }.orEmpty() else emptyList()
        val marked =
            shown.any { show.has(it.k, MarkShow.POINT) || (show.has(it.k, MarkShow.LINE) && muteUntil?.invoke(it) != null) } ||
                alarms.isNotEmpty()
        // a chart too low for its line and the row of words under it (a widget made very low, the iPhone's Lock Screen) keeps
        // the line: no hours, no amounts, no badges, no empty place either
        val hasRow =
            area.height() - (if (marked || badges.isNotEmpty()) 15 else 3) * d - TEXT_ROW_DP * t - strip >= MIN_PLOT_DP * d
        val partItems = if (hasRow) badges else emptyList()
        val lane = marked || partItems.isNotEmpty()
        val dent =
            if (input.pump != null && labels && hasRow) {
                PumpDent.of(partItems, area.left, area.bottom, 0f, under.takeIf { band }, sensor?.label, d, textScale(fontScale))
            } else {
                null
            }
        val natural = yRange(pts, from, b)
        val (yMin, yMax) = view?.y ?: natural
        rec.add("chart.y", info = "${natural.first.roundToInt()}-${natural.second.roundToInt()}", exact = true)
        // the values on the right: low and high always, then very good, very low / very high and the extra lines,
        // each only where it doesn't touch one already written
        val candidates =
            if (!labels) {
                emptyList()
            } else {
                (
                    listOf(b.low, b.high) + listOfNotNull(b.tight.takeIf { it < b.high }) + listOf(b.veryLow, b.veryHigh, b.extremelyHigh) +
                        st.lines
                ).filter { it > yMin && it < yMax }
            }

        fun axisValues(
            top: Float,
            plotBottom: Float,
        ): List<Pair<Int, Float>> {
            val out = ArrayList<Pair<Int, Float>>()
            for (v in candidates) {
                val ly = plotBottom - (v - yMin) / (yMax - yMin) * (plotBottom - top)
                if (out.none { abs(it.second - ly) < text.textSize * 1.2f }) out += v to ly
            }
            return out
        }

        // the range labels in the person's unit ("3.9"): the lines stay where the mg/dL values are
        fun label(v: Int) = st.unit.text(v, input.words.locale)

        fun valuesW(vs: List<Int>) = vs.maxOfOrNull { text.measureText(label(it)) } ?: 0f

        fun geo(valW: Float): Geo {
            val (left, right) = plotX(area.left, area.right, st.side && !tir.empty, labels, d, pctLabelW, valW)
            // an entry whose marker falls in the marker lane's dent is left out with its label (never moved off its time)
            val kept =
                if (dent?.laneX ==
                    null
                ) {
                    shown
                } else {
                    shown.filter { dent.clearOfLane(left + (it.t - from).toFloat() / st.windowS * (right - left), d) }
                }
            val layout =
                if (kept.isNotEmpty() && hasRow) {
                    TreatmentMarks.layout(
                        kept,
                        { t -> left + (t - from).toFloat() / st.windowS * (right - left) },
                        nowS,
                        area.left,
                        area.right,
                        lanes(area.height(), d),
                        d,
                        input.words,
                        show,
                        textScale(fontScale),
                        reserve = dent?.hourX,
                        looks = looks,
                    )
                } else {
                    null
                }
            val lane1 = if (layout?.twoLanes == true) TreatmentMarks.LANE_DP * t else 0f
            val textRow = hasRow && (labels || layout?.labels?.isNotEmpty() == true)
            val top = area.top + 3 * d
            val bottom = area.bottom - (if (textRow) TEXT_ROW_DP * t else 0f) - lane1
            val plotBottom = (if (lane) bottom - 12 * d else bottom) - strip
            return Geo(kept, left, right, layout, lane1, textRow, top, bottom, plotBottom, axisValues(top, plotBottom), valW)
        }
        // settle on the values actually written (one or two more rounds at most)
        var g = geo(valuesW(candidates))
        repeat(3) {
            val w = valuesW(g.values.map { it.first })
            if (w != g.valW) g = geo(w)
        }
        val left = g.left
        val right = g.right
        val shownMarks = g.marks
        val marks = shownMarks.isNotEmpty()
        val pctCol = left - area.left

        fun x(t: Long) = left + (t - from).toFloat() / st.windowS * (right - left)
        val layout = g.layout
        val top = g.top
        // a scrolling surface eases the plot's bottom instead of letting it jump; lanes and label rows follow it
        val plotBottom = view?.plotInset?.let { (area.bottom - it).coerceIn(top + MIN_PLOT_DP * d, area.bottom) } ?: g.plotBottom
        val eased = view?.plotInset != null
        val lane1 =
            if (!eased) {
                g.lane1
            } else {
                (area.bottom - (if (g.textRow) TEXT_ROW_DP * t else 0f) - (if (lane) 12 * d else 0f) - strip - plotBottom).coerceIn(
                    0f,
                    TreatmentMarks.LANE_DP * t,
                )
            }
        val bottom =
            if (!eased) {
                g.bottom
            } else if (lane) {
                plotBottom + strip + 12 * d
            } else {
                plotBottom + strip
            }
        val values = if (plotBottom == g.plotBottom) g.values else axisValues(top, plotBottom)
        rec.add("chart", area, "${st.windowS / 3600}h", exact = true)
        if (end < nowS) rec.add("chart.window", info = "${(from - nowS) / 60}m..${(end - nowS) / 60}m", exact = true)
        if (right - left < MIN_PLOT_DP * d || plotBottom - top < MIN_PLOT_DP * d) {
            rec.add("chart.tooSmall", area, exact = true)
            sensor?.let { rec.add("chart.sensor", info = "${it.label} (no room)", exact = true) }
            return
        }
        rec.add("chart.plot", RectF(left, top, right, plotBottom), exact = true)
        rec.add("chart.plot.natural", RectF(left, top, right, g.plotBottom), exact = true)
        if (lane1 > 0) rec.add("chart.lane2", exact = true)
        // the whole chart in one layer: the label halos are erased from it (on any background)
        val chartLayer = cv.saveLayer(area.left - 6 * d, area.top, area.right + 6 * d, area.bottom, null)

        fun y(v: Float) = plotBottom - (v.coerceIn(yMin, yMax) - yMin) / (yMax - yMin) * (plotBottom - top)
        val sideW = if (st.side && !tir.empty) min((right - left) * 0.26f, 130 * d) else 0f
        // a pump card's mode bands (docs/54 G4): on the range areas, the grid, and the marks over them
        val modeBands =
            pumpChart
                ?.let { PumpBands.layout(PumpBands.resolve(it.states, st.pumpBands intersect st.pumpLine), from, end, left, right, d) }
                .orEmpty()
        val rangeRows = rangeRows(b, pal, ::y)
        PumpBands.fillRows(cv, rangeRows, modeBands, left, right, pal.dark)
        if (modeBands.isNotEmpty()) rec.add("chart.pump.bands", info = modeBands.joinToString(" ") { it.kind.id }, exact = true)
        val grid =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pal.grid
                strokeWidth = 1 * d
                pathEffect = DashPathEffect(floatArrayOf(2 * d, 3 * d), 0f)
            }
        // the sensor badge as drawn (at the chart's text size), with its erased outline, at the start of the hour row:
        // an hour label or a first-row treatment label the outline would cut into is left out (never a cut "…5u" for
        // 1.95u, #216)
        // (a pump card's: the dent's hour row, the badge stack's room)
        val badgeEnd =
            when {
                !labels || !hasRow -> null
                dent != null -> dent.hourX
                sensor != null -> area.left + SensorBadge.width(sensor, SENSOR_DP * t) + BADGE_CUT_DP * d
                else -> null
            }
        drawHours(
            cv,
            from,
            end,
            st,
            left,
            right,
            top,
            plotBottom + if (band) under.shadeDp * d else 0f,
            sideW,
            area.bottom - 2 * d - lane1,
            d,
            t,
            text,
            grid,
            layout,
            badgeEnd,
            labels && hasRow,
            rec,
            modeBands,
            ::x,
        )
        // the values on the right, left-aligned SIDE_GAP_DP after the plot
        for ((v, ly) in values) {
            val s = label(v)
            val base = ly + text.textSize / 3
            val lx = right + SIDE_GAP_DP * d
            cv.drawText(s, lx, base, text)
            rec.add("chart.values.label", RectF(lx, base - text.textSize * 0.72f, lx + text.measureText(s), base), s, exact = true)
        }
        if (values.isNotEmpty()) {
            rec.add(
                "chart.values",
                RectF(right, top, area.right, plotBottom),
                values.joinToString(",") { "${it.first}" } + " [w" + CardLayout.dp(area.right - right, d) + "]",
                exact = true,
            )
        }
        PumpBands.drawOver(
            cv,
            modeBands,
            rangeRows,
            left,
            top,
            plotBottom + if (band) under.shadeDp * d else 0f,
            pal,
            d,
        )
        // everything the distribution cuts goes into one layer: the dashed level lines and the glucose line
        // (reaching past the area as the chart's own does: without labels the newest dot stands on its edge)
        val layer = cv.saveLayer(area.left, area.top, area.right + 6 * d, area.bottom, null)
        for (v in listOf(b.veryLow, b.veryHigh, b.extremelyHigh)) {
            if (v > yMin &&
                v < yMax
            ) {
                cv.drawLine(left, y(v.toFloat()), right, y(v.toFloat()), grid)
            }
        }
        val userLine = Paint(grid).apply { color = ColorUtils.setAlphaComponent(pal.inkSoft, 0x66) }
        val lines = st.lines.filter { it > yMin && it < yMax }
        for (v in lines) cv.drawLine(left, y(v.toFloat()), right, y(v.toFloat()), userLine)
        if (lines.isNotEmpty()) rec.add("chart.lines", info = lines.joinToString(","), exact = true)
        drawLine(cv, pts, from, b, pal, d, left, right, input.latestT, rec, ::x, ::y)
        val rows =
            if (sideW >
                0
            ) {
                profileRows(GlucoseStats.profile(pts, from, end, b, tir), b, pal, left, sideW, top, plotBottom, yMin, yMax, d)
            } else {
                emptyList()
            }
        if (rows.isNotEmpty()) {
            val cut = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT }
            val h = PROFILE_R * d + PROFILE_CUT * d
            for (row in rows) cv.drawRoundRect(area.left, row.cy - h, row.endX + PROFILE_CUT * d, row.cy + h, h, h, cut)
            rec.add(
                "chart.distribution.cut",
                RectF(area.left, rows.minOf { it.cy } - h, rows.maxOf { it.endX } + PROFILE_CUT * d, rows.maxOf { it.cy } + h),
                exact = true,
            )
            rec.add(
                "chart.distribution.dots",
                RectF(left, rows.minOf { it.cy } - PROFILE_R * d, rows.maxOf { it.endX }, rows.maxOf { it.cy } + PROFILE_R * d),
                exact = true,
            )
        }
        cv.restoreToCount(layer)
        if (rows.isNotEmpty()) rec.add("chart.distribution", RectF(left, top, left + sideW, plotBottom), exact = true)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        for (row in rows) {
            dot.color = row.color
            for (k in 0 until row.n) cv.drawCircle(left + PROFILE_PITCH * d * (k + 0.5f), row.cy, PROFILE_R * d, dot)
        }
        if (band && input.pump != null && pumpChart != null) {
            PumpArea.draw(
                cv,
                input.pump,
                pumpChart,
                from,
                end,
                left,
                right,
                plotBottom,
                right + SIDE_GAP_DP * d,
                area.right,
                values.maxOfOrNull { it.second + text.textSize / 3 },
                pal,
                PumpRgb.of(input.ground),
                d,
                t,
                under,
                st.pumpLine,
                input.words,
                rec,
                dent?.bandX,
            )
        } else if (pumpChart != null) {
            rec.add("chart.pump.band", info = "(no room)", exact = true)
        }
        if (pctCol >
            0
        ) {
            drawPct(
                cv,
                lo,
                inr,
                hi,
                tir.let { TirMark.column(it) } && st.crown,
                b,
                pctBig,
                pctSmall,
                pal,
                area,
                left,
                top,
                plotBottom,
                d,
                rec,
                ::y,
                keepIn = dent?.rows?.isNotEmpty() == true,
            )
        }
        if (marks) {
            rec.add("chart.markers", info = "${shownMarks.count { show.has(it.k, MarkShow.POINT) }}", exact = true)
            rec.add(
                "chart.marks",
                info =
                    shownMarks.sortedBy { it.id }.joinToString(" ") { tr ->
                        tr.id + ":" +
                            MarkShow
                                .parts(tr.k)
                                .filter { p ->
                                    show.has(tr.k, p) && (p != MarkShow.LINE || muteUntil?.invoke(tr) != null) &&
                                        ((p != MarkShow.AMOUNT && p != MarkShow.TIME) || TreatmentMarks.hasAmount(tr))
                                }.joinToString("+")
                    },
                exact = true,
            )
            layout?.labels?.forEach { l ->
                val labelBottom = if (l.lane == 0) area.bottom - lane1 else area.bottom
                rec.add(
                    if (TreatmentMarks.covered(l, badgeEnd)) "chart.label.covered" else "chart.label",
                    RectF(l.left, labelBottom - TEXT_ROW_DP * t, l.left + l.w, labelBottom),
                    "${l.text} lane${l.lane}",
                    exact = true,
                )
            }
            TreatmentMarks.draw(
                cv,
                shownMarks,
                ::x,
                left,
                right,
                bottom,
                d,
                pal.dark,
                layout,
                base0 = area.bottom - 2 * d - lane1,
                base1 = area.bottom - 2 * d,
                sep = pal.inkSoft,
                nowS = nowS,
                muteUntil = muteUntil,
                show = show,
                textScale = textScale(fontScale),
                badgeEnd = badgeEnd,
                looks = looks,
                ride = pumpChart != null,
            )
        }
        // the pump's alarm icons on the treatment row, clear of its markers (PumpMarks)
        if (alarms.isNotEmpty()) {
            val avoid = shownMarks.filter { show.has(it.k, MarkShow.POINT) && !PumpMarks.rides(it, shownMarks, looks) }.map { x(it.t) }
            // an icon that would fall in the marker lane's dent is left out, like a marker there ([PumpDent])
            val placed = PumpMarks.place(alarms, ::x, left, right, avoid, d).filter { dent?.clearOfLane(it.x, d) ?: true }
            PumpMarks.draw(cv, placed, bottom - 5 * d, pal, d)
            rec.add(
                "chart.pump.alarms",
                info = placed.joinToString(" ") { "${it.icon.id}@${CardLayout.dp(it.x - left, d)}" },
                exact = true,
            )
        }
        if (view != null && view.now > 0f) drawNowPill(cv, view.now, right, top, pal, d, input.words, rec)
        // the sensor badge at the start of the hour labels' row, drawn last over what passes under it (its outline is
        // erased), so it never moves a label (labels are laid out as if it weren't there)
        if (sensor != null && labels && !hasRow) {
            rec.add("chart.sensor", info = "${sensor.label} (no room)", exact = true)
        } else if (sensor != null && labels) {
            val sy = sensorTop(area.bottom, lane1, d, textScale(fontScale))
            val box = RectF(area.left, sy, area.left + sensorWidth(sensor.label, t), sy + SENSOR_DP * t)
            val c = BADGE_CUT_DP * d
            cv.drawRoundRect(
                RectF(box.left - c, box.top - c, box.right + c, box.bottom + c),
                box.height() / 2 + c,
                box.height() / 2 + c,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT },
            )
            val drawnW = SensorBadge.draw(cv, area.left, sy, SENSOR_DP * t, sensor, pal)
            rec.add("chart.sensor", box, sensor.label, exact = true)
            // the badge as drawn (the font's width, not the room it keeps free): what an hour label may not touch
            rec.add("chart.sensor.drawn", RectF(area.left, sy, area.left + drawnW, sy + SENSOR_DP * t))
        }
        if (dent != null && dent.rows.isNotEmpty()) {
            drawStack(
                cv,
                dent,
                area.left,
                lane1,
                plotBottom,
                if (lane) bottom - 12 * d else null,
                bottom,
                strip,
                pal,
                PumpRgb.of(input.ground),
                d,
                t,
                rec,
            )
        }
        cv.restoreToCount(chartLayer)
    }

    /**
     * The pump's badge stack ([PumpDent]), drawn last over the bottom part: the dent's notch in the band and the marker
     * lane erased (whatever reached into it: grid lines, the floor line, a mute line), then each row with its erased
     * outline. `chart.pump.badges` is the stack's box (the Pump page opens from it, S3).
     */
    private fun drawStack(
        cv: Canvas,
        dent: PumpDent,
        minX: Float,
        lane1: Float,
        plotBottom: Float,
        laneTop: Float?,
        bottom: Float,
        strip: Float,
        pal: GraphPalette,
        ground: PumpRgb,
        d: Float,
        t: Float,
        rec: CardLayout,
    ) {
        val h = SENSOR_DP * t
        val c = BADGE_CUT_DP * d
        val erase = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.DST_OUT }
        val bx = dent.bandX
        if (bx != null && strip > 0) cv.drawRect(minX - 6 * d, plotBottom + 0.5f * d, bx, plotBottom + 0.5f * d + strip, erase)
        val lx = dent.laneX
        if (lx != null && laneTop != null) cv.drawRect(minX - 6 * d, laneTop, lx, bottom, erase)
        for (row in dent.rows) {
            val y = row.y - lane1
            val box = RectF(minX - c, y - c, minX + PumpBadges.width(row.item, h) + c, y + h + c)
            cv.drawRoundRect(box, box.height() / 2, box.height() / 2, erase)
        }
        val all = RectF()
        for ((i, row) in dent.rows.withIndex()) {
            val y = row.y - lane1
            val w = PumpBadges.draw(cv, row.item, minX, y, h, pal, ground)
            val box = RectF(minX, y, minX + w, y + h)
            rec.add("chart.pump.badge", box, row.item.text)
            if (i == 0) all.set(box) else all.union(box)
        }
        rec.add(
            "chart.pump.badges",
            all,
            dent.rows.joinToString(" | ") { it.item.text } + " [room ${dent.room}" +
                (dent.bandX?.let { " band " + CardLayout.dp(it - minX, d) } ?: "") +
                (dent.laneX?.let { " lane " + CardLayout.dp(it - minX, d) } ?: "") +
                (dent.hourX?.let { " hour " + CardLayout.dp(it - minX, d) } ?: "") + "]",
            exact = true,
        )
    }

    /**
     * The in-range band across the plot; its very good part (low…tight) a little stronger, in its own colour
     * ([PumpBands.fillRows] draws them, a pump card's bands on them).
     */
    private fun rangeRows(
        b: Bands,
        pal: GraphPalette,
        y: (Float) -> Float,
    ): List<PumpBands.Row> {
        val split = b.tight < b.high
        val tightTop = y((if (split) b.tight else b.high).toFloat())
        val tight =
            PumpBands.Row(
                tightTop,
                y(b.low.toFloat()),
                pal.tight,
                if (split) (if (pal.dark) 0x2A else 0x24) else (if (pal.dark) 0x1E else 0x18),
            )
        return if (split) {
            listOf(
                tight,
                PumpBands.Row(y(b.high.toFloat()), tightTop, pal.target, if (pal.dark) 0x16 else 0x14),
            )
        } else {
            listOf(tight)
        }
    }

    /** Hour grid + time labels: the user's step, or a longer one where labels would come closer than ~44 dp. */
    private fun drawHours(
        cv: Canvas,
        from: Long,
        end: Long,
        st: GraphStyle,
        left: Float,
        right: Float,
        top: Float,
        plotBottom: Float,
        sideW: Float,
        baseline: Float,
        d: Float,
        t: Float,
        text: Paint,
        grid: Paint,
        layout: TreatmentMarks.Layout?,
        badgeEnd: Float?,
        labels: Boolean,
        rec: CardLayout,
        bands: List<PumpBands.Drawn>,
        x: (Long) -> Float,
    ) {
        // labels a wider text needs further apart
        val step = gridStep((right - left) / (st.windowS / 3600f), st.gridHours, t)
        // from a day up the lines fall on midnights and the labels are dates, fixed to the calendar so they don't shift
        val cal =
            Calendar.getInstance().apply {
                timeInMillis = from * 1000
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                add(Calendar.HOUR_OF_DAY, 1)
                while (!onStep(this, step)) add(Calendar.HOUR_OF_DAY, 1)
            }
        var labelEnd = Float.NEGATIVE_INFINITY
        var anyLabel = false
        while (cal.timeInMillis / 1000 <= end) {
            val gx = x(cal.timeInMillis / 1000)
            if (gx > left + sideW * 0.6f) {
                if (st.gridHours > 0) {
                    // a pause's band fades it
                    val fade = PumpBands.gridFactor(gx, bands)
                    if (fade < 1f) {
                        val line = Paint(grid).apply { alpha = (grid.alpha * fade).roundToInt() }
                        cv.drawLine(gx, top, gx, plotBottom, line)
                    } else {
                        cv.drawLine(gx, top, gx, plotBottom, grid)
                    }
                }
                if (labels) {
                    val s =
                        if (step >=
                            24
                        ) {
                            ClockText.dayLabel(cal.timeInMillis / 1000)
                        } else {
                            ClockText.hourLabel(cal.get(Calendar.HOUR_OF_DAY))
                        }
                    val tw = text.measureText(s)
                    val lx = (gx - tw / 2).coerceIn(left, right - tw)
                    // a label squeezed against its neighbour is left out; a treatment label wins
                    if (lx > labelEnd + 6 * d && layout?.blocks(lx - 3 * d, lx + tw + 3 * d) != true) {
                        val box = RectF(lx, baseline - text.textSize * 0.72f, lx + tw, baseline)
                        if (badgeEnd != null && lx < badgeEnd) {
                            // under the sensor badge (a stray "M" of "9 AM" was left beside "8d"): left out, as a
                            // treatment label leaves it out, and laid out as if drawn so the others stay where they are
                            rec.add("chart.hour.covered", box, s)
                        } else {
                            cv.drawText(s, lx, baseline, text)
                            rec.add("time.text", box, s)
                            if (!anyLabel) rec.add("chart.hours")
                            anyLabel = true
                        }
                        labelEnd = lx + tw
                    }
                }
            }
            if (step >= 24) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
                while (!onStep(cal, step)) cal.add(Calendar.DAY_OF_MONTH, 1)
            } else {
                cal.add(Calendar.HOUR_OF_DAY, step)
            }
        }
        if (st.axisLabels && !anyLabel) rec.add("chart.hours", info = "(no room)")
    }

    /**
     * The line: one dot per reading in its band's colour, joined where they're spaced out. Zoomed far out (more than
     * [DENSE_PER_DP] readings per dp) each 1 dp column draws one stroke from its lowest to its highest reading instead,
     * split where it crosses a band: the same picture in a few hundred strokes.
     */
    private fun drawLine(
        cv: Canvas,
        pts: List<GlucosePoint>,
        from: Long,
        b: Bands,
        pal: GraphPalette,
        d: Float,
        left: Float,
        right: Float,
        latestT: Long?,
        rec: CardLayout,
        x: (Long) -> Float,
        y: (Float) -> Float,
    ) {
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        val seg =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                strokeWidth = 1.6f * d
                strokeCap = Paint.Cap.ROUND
            }
        val spacing = if (pts.size > 1) (right - left) / max(1f, pts.size.toFloat()) else 99f
        val r = (spacing * 0.55f).coerceIn(1.3f * d, 2.2f * d)
        val dense = pts.size > DENSE_PER_DP * (right - left) / d
        if (dense) {
            rec.add("chart.line", info = "columns", exact = true)
            seg.strokeWidth = 1.2f * d // the columns just touch: an envelope, not bars
            val edges = intArrayOf(b.veryLow, b.low, b.tight, b.high, b.veryHigh, b.extremelyHigh)
            var k = pts.indexOfFirst { it.t >= from }.coerceAtLeast(0)
            while (k < pts.size) {
                val col = floor((x(pts[k].t) - left) / d)
                var lo = pts[k].sgv
                var hi = lo
                var j = k + 1
                while (j < pts.size && floor((x(pts[j].t) - left) / d) == col && pts[j].t - pts[j - 1].t <= GlucoseStats.MAX_GAP_S) {
                    lo = min(lo, pts[j].sgv)
                    hi = max(hi, pts[j].sgv)
                    j++
                }
                val cx = left + (col + 0.5f) * d
                // each piece between two limits in the colour of the values inside it (a limit itself belongs to the
                // range beyond it: Bands.of)
                var a = lo
                for (e in edges) {
                    if (e in (a + 1)..hi) {
                        seg.color = pal.at(b, (a + e) / 2.0)
                        cv.drawLine(cx, y(a.toFloat()), cx, y(e.toFloat()), seg)
                        a = e
                    }
                }
                seg.color = pal.at(b, (a + hi) / 2.0)
                cv.drawLine(cx, y(a.toFloat()), cx, y(hi.toFloat()), seg)
                k = j
            }
        }
        val shown = pts.indices.filter { i -> (!dense || i == pts.lastIndex) && pts[i].t >= from }
        // the segments between the dots in one layer ([drawSegments]), the dots over them
        if (spacing > 5 * d) {
            val segs =
                shown.filter { i -> i > 0 && pts[i].t - pts[i - 1].t <= GlucoseStats.MAX_GAP_S }.map { i ->
                    Segment(x(pts[i - 1].t), y(pts[i - 1].sgv.toFloat()), x(pts[i].t), y(pts[i].sgv.toFloat()), pal.at(b, pts[i].sgv))
                }
            drawSegments(cv, segs, 1.6f * d)
        }
        for (i in shown) {
            val p = pts[i]
            val px = x(p.t)
            val py = y(p.sgv.toFloat())
            val c = pal.at(b, p.sgv)
            if (i == pts.lastIndex && (latestT == null || p.t >= latestT)) {
                // the newest reading: a bigger dot with a background halo
                dot.color = pal.bg
                cv.drawCircle(px, py, r + 2.6f * d, dot)
                dot.color = c
                cv.drawCircle(px, py, r + 1.4f * d, dot)
            } else {
                dot.color = c
                cv.drawCircle(px, py, r, dot)
            }
        }
    }

    /** The % per major band, centred on its band, pushed apart when too close; the crown over a perfect 100. */
    private fun drawPct(
        cv: Canvas,
        lo: Int,
        inr: Int,
        hi: Int,
        crown: Boolean,
        b: Bands,
        pctBig: Paint,
        pctSmall: Paint,
        pal: GraphPalette,
        area: RectF,
        left: Float,
        top: Float,
        plotBottom: Float,
        d: Float,
        rec: CardLayout,
        y: (Float) -> Float,
        keepIn: Boolean = false,
    ) {
        val gap = pctBig.textSize * 1.05f
        var cIn = (y(b.high.toFloat()) + y(b.low.toFloat())) / 2
        var cHi = min((top + y(b.high.toFloat())) / 2, cIn - gap)
        var cLo = max((y(b.low.toFloat()) + plotBottom) / 2, cIn + gap)
        // over the badge stack the lowest label stays inside the plot (the others move up with it): none hangs beside
        // the stack's rows
        val lim = plotBottom - 1 * d - pctBig.textSize * 0.36f
        if (keepIn && cLo > lim) {
            cLo = lim
            cIn = min(cIn, cLo - gap)
            cHi = min(cHi, cIn - gap)
        }

        fun label(
            v: Int,
            cy: Float,
        ) {
            val s = "$v"
            val w = pctBig.measureText(s) + pctSmall.measureText("%")
            val x0 = left - SIDE_GAP_DP * d - w
            val base = cy + pctBig.textSize * 0.36f
            cv.drawText(s, x0, base, pctBig)
            cv.drawText("%", x0 + pctBig.measureText(s), base, pctSmall)
            rec.add("chart.pct.label", RectF(x0, base - pctBig.textSize * 0.72f, x0 + w, base), s, exact = true)
        }
        label(hi, cHi)
        label(inr, cIn)
        label(lo, cLo)
        rec.add(
            "chart.pct",
            RectF(area.left, top, left, plotBottom),
            "$lo/$inr/$hi [w" + CardLayout.dp(left - area.left, d) + "]",
            exact = true,
        )
        if (!crown) return
        val numW = pctBig.measureText("100")
        val cw = numW * 0.62f
        val bottom = cIn + pctBig.textSize * (0.36f - 0.72f) - 1.5f * d
        if (bottom - cw * Crown.H >= cHi + pctBig.textSize * 0.36f + 2 * d) {
            Crown.draw(cv, left - SIDE_GAP_DP * d - pctSmall.measureText("%") - numW / 2, bottom, cw, pal.tight)
            rec.add("chart.pct.crown")
        } else {
            rec.add("chart.pct.crown", info = "(no room)")
        }
    }

    /** The "Now" pill of a scrolled chart: top right in the plot, fading with [visible]; the surface makes it tappable. */
    private fun drawNowPill(
        cv: Canvas,
        visible: Float,
        right: Float,
        top: Float,
        pal: GraphPalette,
        d: Float,
        w: CardWords,
        rec: CardLayout,
    ) {
        val ph = NOW_PILL_DP * d
        val look = StatusBadge.backToNow(w)
        val pw = StatusBadge.width(look, ph, pal.dark)
        val px = right - pw - NOW_INSET_DP * d
        val py = top + NOW_INSET_DP * d
        val a = cv.saveLayerAlpha(px, py, px + pw, py + ph, (visible.coerceIn(0f, 1f) * 255).roundToInt())
        StatusBadge.draw(cv, px, py, ph, pw, look, pal.dark)
        cv.restoreToCount(a)
        rec.add("chart.now", RectF(px, py, px + pw, py + ph), look.text, exact = true)
    }

    /** The step (hours) between grid lines: the user's at least, else the first ≥ 44 dp apart (1 h … a week). */
    fun gridStep(
        pxPerHour: Float,
        gridHours: Int,
        d: Float,
    ): Int = listOf(1, 2, 3, 4, 6, 12, 24, 48, 72, 168).filter { it >= gridHours }.firstOrNull { it * pxPerHour >= 44 * d } ?: 168

    /** Is [c] (on the hour) a line of [step]? Hours divide; days: midnights whose day number divides; a week: Mondays. */
    private fun onStep(
        c: Calendar,
        step: Int,
    ): Boolean =
        when {
            step < 24 -> {
                c.get(Calendar.HOUR_OF_DAY) % step == 0
            }

            c.get(Calendar.HOUR_OF_DAY) != 0 -> {
                false
            }

            step == 168 -> {
                c.get(Calendar.DAY_OF_WEEK) == Calendar.MONDAY
            }

            step > 24 -> {
                Math.floorDiv(c.timeInMillis + c.get(Calendar.ZONE_OFFSET) + c.get(Calendar.DST_OFFSET), 86_400_000L) % (step / 24) == 0L
            }

            else -> {
                true
            }
        }

    /**
     * The y range (mg/dL) of a window from [from]: always reaching the very low / very high limits (their lines show)
     * and every reading with a margin; the user's lines don't change it.
     */
    fun yRange(
        pts: List<GlucosePoint>,
        from: Long,
        b: Bands,
    ): Pair<Float, Float> {
        var lo = Int.MAX_VALUE
        var hi = Int.MIN_VALUE
        for (p in pts) {
            if (p.t >= from - 60) {
                lo = min(lo, p.sgv)
                hi = max(hi, p.sgv)
            }
        }
        if (lo == Int.MAX_VALUE) {
            lo = b.low
            hi = b.high
        }
        return minOf(b.low - 22, b.veryLow - 6, lo - 6).toFloat().coerceAtLeast(GlucoseStats.MIN_MG.toFloat()) to
            maxOf(b.high + 40, b.veryHigh + 8, hi + 8).toFloat().coerceAtMost(GlucoseStats.MAX_MG.toFloat())
    }

    /** The plot's edges: the % column ([pct], from [PCT_MIN_WIDTH_DP]) and the values column, each widest label + 2 gaps. */
    fun plotX(
        areaLeft: Float,
        areaRight: Float,
        pct: Boolean,
        labels: Boolean,
        d: Float,
        pctW: Float,
        valW: Float,
    ): Pair<Float, Float> {
        val pctCol = if (pct && labels && areaRight - areaLeft >= PCT_MIN_WIDTH_DP * d) pctW + 2 * SIDE_GAP_DP * d else 0f
        return areaLeft + pctCol to areaRight - if (labels) valW + 2 * SIDE_GAP_DP * d else 0f
    }

    /**
     * The top of the sensor badge, centred on the hour labels' x-height (contracts/graph/place); [textScale] = the
     * chart's text scale ([textScale]).
     */
    fun sensorTop(
        bottom: Float,
        lane1: Float,
        d: Float,
        textScale: Float = 1f,
    ): Float = bottom - 2 * d - lane1 - (3.6f + SENSOR_DP / 2) * d * textScale

    /** The badge's width in the [TextModel] (the room kept free; the same on every platform); [d] = px per dp of text. */
    fun sensorWidth(
        label: String,
        d: Float,
    ): Float = SENSOR_DP * d * 1.3f + TextModel.width(label, SENSOR_DP * d * 0.95f)

    /** Treatment label lanes for a chart [h] px tall: a second one from [TreatmentMarks.TWO_LANES_DP]. */
    fun lanes(
        h: Float,
        d: Float,
    ) = if (h >= TreatmentMarks.TWO_LANES_DP * d) 2 else 1

    private class ProfileRow(
        val cy: Float,
        val n: Int,
        val color: Int,
        val endX: Float,
    )

    /** The distribution's rows: one per pitch, dots ∝ the row's share of time. */
    private fun profileRows(
        prof: DoubleArray,
        b: Bands,
        pal: GraphPalette,
        left: Float,
        sideW: Float,
        top: Float,
        bottom: Float,
        yMin: Float,
        yMax: Float,
        d: Float,
    ): List<ProfileRow> {
        val pxPerMg = (bottom - top) / (yMax - yMin)

        fun massBetween(
            g0: Float,
            g1: Float,
        ): Double {
            var s = 0.0
            var g = floor(g0).toInt()
            while (g < g1) {
                val k = g - GlucoseStats.MIN_MG
                val overlap = min(g + 1f, g1) - max(g.toFloat(), g0)
                if (k in prof.indices && overlap > 0) s += prof[k] * overlap
                g++
            }
            return s
        }
        val pitch = PROFILE_PITCH * d
        val r = PROFILE_R * d
        val rows = ((bottom - top) / pitch).toInt()
        val mass =
            DoubleArray(rows) { i ->
                val yb = bottom - i * pitch
                massBetween(yMin + (bottom - yb) / pxPerMg, yMin + (bottom - yb + pitch) / pxPerMg)
            }
        val peak = mass.maxOrNull()?.takeIf { it > 0 } ?: return emptyList()
        val maxDots = floor(sideW * 0.9f / pitch).toInt()
        return (0 until rows).mapNotNull { i ->
            val n = (mass[i] / peak * maxDots).roundToInt().let { if (it == 0 && mass[i] > peak * 0.004) 1 else it }
            if (n == 0) return@mapNotNull null
            val cy = bottom - i * pitch - pitch / 2
            val g = yMin + (bottom - cy) / pxPerMg
            ProfileRow(cy, n, pal.at(b, g.toDouble()), left + pitch / 2 + (n - 1) * pitch + r)
        }
    }

    /** Three shares as whole percentages adding up to 100 (largest remainder); the middle is 100 only when it is all. */
    fun pct3(
        a: Double,
        b: Double,
        c: Double,
    ): Triple<Int, Int, Int> {
        val raw = doubleArrayOf(a, b, c).map { it * 100 }
        val total = raw.sum()
        if (total <= 0) return Triple(0, 0, 0)
        val base = raw.map { floor(it).toInt() }.toIntArray()
        var left = total.roundToInt() - base.sum()
        raw.indices.sortedByDescending { raw[it] - base[it] }.forEach {
            if (left > 0) {
                base[it]++
                left--
            }
        }
        if (base[1] == 100 && (a > 0 || c > 0)) {
            base[1]--
            base[if (a >= c) 0 else 2]++
        }
        return Triple(base[0], base[1], base[2])
    }
}
