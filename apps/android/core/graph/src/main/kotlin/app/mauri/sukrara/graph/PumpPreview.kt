// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpScale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The pump pages' pictures, drawn by the renderer itself: the active insulin shape alone on the page's ground (its tiles,
 * the *How to read it* grid) and the pump status line's statuses ([tile], [stretch]). The Mac's `PumpPreview` the same.
 */
object PumpPreview {
    /**
     * *How to read it*'s columns, active insulin: none, a little, some, and the two that end at [darkest], the darkest
     * colour's.
     */
    fun columns(darkest: Double): List<Double> =
        if (darkest < 4) {
            listOf(0.0, darkest / 8, darkest / 4, darkest / 2, darkest)
        } else {
            listOf(0.0, 0.5, 2.0, sqrt(2 * darkest).roundToInt().toDouble(), darkest)
        }

    /** A shape's input at [now]: [iob] active (null = no data), [rate] going in (u/h), her [usual]. */
    fun card(
        now: Long,
        iob: Double?,
        rate: Double?,
        usual: Double,
        flow: PumpFlow = PumpFlow.Flowing,
        state: OverrideKind? = null,
        bolus: PumpCard.Bolus? = null,
    ) = PumpCard(
        now - 60,
        iob,
        rate = rate,
        flow = flow,
        usual = usual,
        bolus = bolus,
        states =
            listOfNotNull(state).map {
                PumpCard.State(it)
            },
    )

    /**
     * Draws [card]'s shape in [kind] centred on ([cx], [cy]) at radius [r] (px; [d] px per dp) on a [ground] (ARGB, the
     * page's colour behind it) with her [scale], as alone on a card; [now] = the card's clock. Nothing when the card has no
     * shape.
     */
    fun draw(
        cv: Canvas,
        card: PumpCard,
        kind: PumpShapeKind,
        scale: PumpScale,
        now: Long,
        words: CardWords,
        cx: Float,
        cy: Float,
        r: Float,
        d: Float,
        ground: Int,
        dark: Boolean,
    ) {
        val face = PumpFace.of(card, kind, now, scale.tip(card.usual), emptySet(), words) ?: return
        val pal = GraphPalette.of(dark)
        PumpShape.draw(cv, face, PumpInks.of(face, scale.peak(card.peak), PumpRgb.of(ground), pal), cx, cy, r, d)
    }

    /** The status tile's corners, dp: a piece cut from the graph, softened; less at the bottom, over the line. */
    private const val TILE_TOP_DP = 12f
    private const val TILE_BOTTOM_DP = 4f

    /** The tile's icon, of the tile's side, and how far its hatching and dots stop from it (dp). */
    private const val TILE_ICON = 0.56f
    private const val TILE_CLEAR_DP = 1.6f

    /** The tile's dots are this much larger than the graph's: a few of them, not a screen. */
    private const val TILE_DOTS = 1.4f

    private val MARKED = setOf(FloorKind.STOPPED, FloorKind.PAUSED, FloorKind.HOLDING, FloorKind.LIMITED)

    /**
     * A status's tile's ground (contracts/graph/pump/bands.json `tile`): its colour and opacity (0…255). The status's own
     * colour where it has one, grey where it takes the graph's away or has none; never the range's green.
     */
    internal fun tileGround(
        kind: FloorKind,
        pal: GraphPalette,
    ): Pair<Int, Int> {
        val dark = pal.dark
        return when (kind) {
            FloorKind.LESS -> PumpBands.less(dark) to if (dark) 0x40 else 0x2A
            FloorKind.MORE -> PumpBands.more(dark) to if (dark) 0x40 else 0x2A
            FloorKind.SLEEP -> PumpBands.sleep(dark) to if (dark) 0x40 else 0x2A
            FloorKind.LIMITED -> pal.inkSoft to 0x17
            FloorKind.MANUAL -> pal.inkSoft to if (dark) 0x18 else 0x34
            else -> pal.inkSoft to if (dark) 0x4C else 0x3C
        }
    }

    /**
     * THE picture of a status of the line in a settings row, [s] px square ([d] px per dp) on the row's [ground]: a tile
     * with the status's own colour and marks (the graph's own: [PumpBands]), kept clear of its icon, and its line under
     * it. Without [shade] (*Only the line*): the tile's outline alone. [contrast]: Android's high contrast outlines it.
     */
    fun tile(
        cv: Canvas,
        kind: FloorKind,
        shade: Boolean,
        s: Float,
        ground: Int,
        dark: Boolean,
        d: Float,
        contrast: Boolean = false,
    ) {
        val pal = GraphPalette.of(dark)
        val lineY = s - PumpFloor.THICK_DP * d / 2
        val bottom = lineY - PumpFloor.THICK_DP * d / 2 - 1.6f * d

        fun shape(inset: Float) =
            Path().apply {
                val top = TILE_TOP_DP * d - inset
                val low = TILE_BOTTOM_DP * d - inset
                addRoundRect(
                    RectF(inset, inset, s - inset, bottom - inset),
                    floatArrayOf(top, top, top, top, low, low, low, low),
                    Path.Direction.CW,
                )
            }
        val half = s * TILE_ICON / 2
        val at = RectF(s / 2 - half, bottom / 2 - half, s / 2 + half, bottom / 2 + half)
        if (shade) {
            val (colour, alpha) = tileGround(kind, pal)
            val rows = listOf(PumpBands.Row(0f, s, colour, alpha))
            val bands = listOf(PumpBands.Drawn(kind, 0f, s))
            val saved = cv.save()
            cv.clipPath(shape(0f))
            PumpBands.fillRows(cv, rows, bands, 0f, s, dark)
            val layer = cv.saveLayer(0f, 0f, s, s, null)
            PumpBands.drawOver(cv, bands, rows, 0f, 0f, s, pal, if (kind == FloorKind.LIMITED) d * TILE_DOTS else d)
            if (kind in MARKED) clear(cv, kind, at, s, pal, d)
            cv.restoreToCount(layer)
            cv.restoreToCount(saved)
        }
        if (!shade || contrast) {
            val edge =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = d
                    color = if (contrast) pal.ink else ColorUtils.setAlphaComponent(pal.inkSoft, if (dark) 0x80 else 0x66)
                }
            cv.drawPath(shape(d / 2), edge)
        }
        PumpArea.drawSegments(cv, listOf(PumpFloor.Drawn(kind, 0f, s, null, null)), lineY, pal, PumpRgb.of(ground), d)
        // nothing shows through the stop sign's mark
        if (kind == FloorKind.STOPPED) {
            cv.drawCircle(at.centerX(), at.centerY(), half * 0.6f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ground })
        }
        PumpArea.floorIcon(cv, kind, at, pal, d)
    }

    /**
     * A status's own icon in its own colour, [s] px square ([d] px per dp), with nothing of the graph round it: where a
     * status is said (Settings › Insulin pump's top), not shown as a part of the graph ([tile]).
     */
    fun icon(
        cv: Canvas,
        kind: FloorKind,
        s: Float,
        dark: Boolean,
        d: Float,
    ) = PumpArea.floorIcon(cv, kind, RectF(0f, 0f, s, s), GraphPalette.of(dark), d)

    /** Takes the marks away round [kind]'s icon at [at], [TILE_CLEAR_DP] wide. */
    private fun clear(
        cv: Canvas,
        kind: FloorKind,
        at: RectF,
        s: Float,
        pal: GraphPalette,
        d: Float,
    ) {
        val cut = cv.saveLayer(0f, 0f, s, s, Paint().apply { blendMode = BlendMode.DST_OUT })
        for (i in 0 until 16) {
            val a = i * Math.PI / 8
            val by = TILE_CLEAR_DP * d
            val moved = RectF(at).apply { offset((by * cos(a)).toFloat(), (by * sin(a)).toFloat()) }
            PumpArea.floorIcon(cv, kind, moved, pal, d)
        }
        cv.restoreToCount(cut)
    }

    /** The size a [stretch] is drawn at, dp: the page scales it to its width. */
    const val STRETCH_W = 280f
    const val STRETCH_H = 46f

    /** The stretch's ranges, dp tall; the status's icon and its line stand under them. */
    private const val STRETCH_PLOT_DP = 30f

    /**
     * A wide piece of the graph with [kind] in its middle, [w] × [h] px ([d] px per dp), as the choice between *Line and
     * shading* ([shade]) and *Only the line* shows it: the ranges and readings, the status's icon and its line.
     */
    fun stretch(
        cv: Canvas,
        kind: FloorKind,
        shade: Boolean,
        w: Float,
        h: Float,
        ground: Int,
        dark: Boolean,
        d: Float,
    ) {
        val pal = GraphPalette.of(dark)
        val lineY = h - PumpFloor.THICK_DP * d / 2
        val plot = STRETCH_PLOT_DP * d
        val from = w * 0.28f
        val to = w * 0.72f
        val rows =
            listOf(
                PumpBands.Row(0f, plot * 0.34f, pal.target, if (dark) 0x30 else 0x24),
                PumpBands.Row(plot * 0.34f, plot, pal.tight, if (dark) 0x4C else 0x3C),
            )
        val bands = if (shade) listOf(PumpBands.Drawn(kind, from, to)) else emptyList()
        PumpBands.fillRows(cv, rows, bands, 0f, w, dark)
        PumpBands.drawOver(cv, bands, rows, 0f, 0f, plot, pal, d)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pal.tight }
        val n = (w / (4.6f * d)).toInt()
        for (i in 0..n) {
            val x = w * i / n
            cv.drawCircle(x, plot * (0.66f - 0.12f * sin(6.4f * i / n + 0.4f)), 1.2f * d, dot)
        }
        PumpArea.drawSegments(cv, listOf(PumpFloor.Drawn(kind, from, to, null, null)), lineY, pal, PumpRgb.of(ground), d)
        val gh = PumpFloor.ICON_DP * d
        val top = lineY - PumpFloor.THICK_DP * d / 2 - gh - 1 * d
        PumpArea.floorIcon(cv, kind, RectF(from, top, from + gh, top + gh), pal, d)
    }
}
