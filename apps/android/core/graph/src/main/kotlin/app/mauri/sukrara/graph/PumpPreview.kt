// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.Canvas
import android.graphics.RectF
import app.mauri.sukrara.core.model.pump.OverrideKind
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.core.model.pump.PumpUsual

/**
 * Settings › Pump's pictures, drawn by the renderer itself (docs/50 "The active-insulin shape": the Shape tiles, the
 * "How to read it" grid, *Full at*'s previews, the floor line's icons): the shape exactly as a card draws it, alone on
 * the page's ground. The Mac's `PumpPreview` the same; the prototype's `PumpStylePicker`.
 */
object PumpPreview {
    /** Her usual when the pump hasn't said it yet (under a day of data): the prototype's made-up 780G's, u/h. */
    const val TYPICAL_USUAL = 0.57

    /** The tiles' moment: 2u active, her usual going in. */
    const val TILE_IOB = 2.0

    /** The grid's columns: active insulin, u. */
    val COLUMNS = listOf(0.0, 0.5, 2.0, 8.0)

    /** The grid's rows: what the pump gives now as a share of her usual (none, low, usual, a lot). */
    val ROWS = listOf(0.0, 0.5, 1.0, 2.4)

    /** The other states under the grid. */
    enum class Other { BOLUS, PAUSED, STOPPED, NO_DATA }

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

    /** The grid's cell in row [row] (of [ROWS]) and column [col] (of [COLUMNS]). */
    fun cell(
        now: Long,
        row: Int,
        col: Int,
        usual: Double,
    ) = card(now, COLUMNS[col], ROWS[row] * usual, usual)

    /** One of the states under the grid, alone as the shape draws it alone. */
    fun other(
        now: Long,
        o: Other,
        usual: Double,
    ): PumpCard =
        when (o) {
            Other.BOLUS -> card(now, 2.0, usual, usual, state = OverrideKind.Bolus, bolus = PumpCard.Bolus(3.0, 6.5))
            Other.PAUSED -> card(now, 0.9, 0.0, usual, PumpFlow.Paused, OverrideKind.Paused)
            Other.STOPPED -> card(now, 1.8, 0.0, usual, PumpFlow.Stopped, OverrideKind.Stopped)
            Other.NO_DATA -> card(now, null, null, usual)
        }

    /**
     * Draws [card]'s shape in [kind] centred on ([cx], [cy]) at radius [r] (px; [d] px per dp) on a [ground] (ARGB, the
     * page's colour behind it), full at [fullFixed] u/h (null = twice its usual), as alone on a card; [now] = the
     * card's clock. Nothing when the card has no shape.
     */
    fun draw(
        cv: Canvas,
        card: PumpCard,
        kind: PumpShapeKind,
        fullFixed: Double?,
        now: Long,
        words: CardWords,
        cx: Float,
        cy: Float,
        r: Float,
        d: Float,
        ground: Int,
        dark: Boolean,
    ) {
        val face = PumpFace.of(card, kind, now, PumpUsual.full(card.usual, fullFixed), emptySet(), words) ?: return
        val pal = GraphPalette.of(dark)
        PumpShape.draw(cv, face, PumpInks.of(face, card.peak, PumpRgb.of(ground), pal), cx, cy, r, d)
    }

    /** [kind]'s floor-line icon fitted to [box], in its colours on the [dark] or light card. */
    fun floorIcon(
        cv: Canvas,
        kind: FloorKind,
        box: RectF,
        dark: Boolean,
        d: Float,
    ) = PumpArea.floorIcon(cv, kind, box, GraphPalette.of(dark), d)
}
