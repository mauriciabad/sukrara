// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.help

import kotlin.math.abs
import kotlin.math.hypot

/** A box over a picture, in the picture's own pixels ([left] ≤ [right], [top] ≤ [bottom]). */
data class CoverBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun contains(
        x: Float,
        y: Float,
    ) = x in left..right && y in top..bottom

    companion object {
        fun of(
            x1: Float,
            y1: Float,
            x2: Float,
            y2: Float,
        ) = CoverBox(minOf(x1, x2), minOf(y1, y2), maxOf(x1, x2), maxOf(y1, y2))
    }
}

/**
 * Covering a picture by dragging boxes over it, without any drawing: what a finger going down at a point takes hold of
 * ([down]), what moving it does ([move]) and what letting go leaves ([up]). Every change can be undone, one by one.
 * Coordinates are the picture's pixels; [reach] is how far from a corner a finger still takes it.
 */
data class Boxes(
    val width: Float,
    val height: Float,
    val all: List<CoverBox> = emptyList(),
    /** The box with handles (the last touched), null = none. */
    val chosen: Int? = null,
    private val past: List<List<CoverBox>> = emptyList(),
    private val hold: Hold? = null,
) {
    /** What the finger has: a corner (its opposite stays), a whole box, or a new one growing from where it went down. */
    sealed interface Hold {
        data class Corner(
            val fixedX: Float,
            val fixedY: Float,
        ) : Hold

        data class Whole(
            val fromX: Float,
            val fromY: Float,
            val box: CoverBox,
        ) : Hold

        data class New(
            val x: Float,
            val y: Float,
        ) : Hold
    }

    val canUndo: Boolean get() = past.isNotEmpty()

    fun down(
        x: Float,
        y: Float,
        reach: Float,
    ): Boxes {
        chosen?.let { i ->
            val b = all[i]
            for ((cx, cy, fx, fy) in corners(b)) {
                if (hypot(x - cx, y - cy) <= reach) return copy(hold = Hold.Corner(fx, fy), past = past.plusElement(all))
            }
        }
        // the topmost box under the finger
        val i = all.indexOfLast { it.contains(x, y) }
        if (i >= 0) return copy(chosen = i, hold = Hold.Whole(x, y, all[i]), past = past.plusElement(all))
        return copy(chosen = null, hold = Hold.New(inX(x), inY(y)), past = past.plusElement(all))
    }

    fun move(
        x: Float,
        y: Float,
    ): Boxes =
        when (val h = hold) {
            null -> {
                this
            }

            is Hold.Corner -> {
                with(CoverBox.of(h.fixedX, h.fixedY, inX(x), inY(y)))
            }

            is Hold.Whole -> {
                val dx = (x - h.fromX).coerceIn(-h.box.left, width - h.box.right)
                val dy = (y - h.fromY).coerceIn(-h.box.top, height - h.box.bottom)
                with(CoverBox(h.box.left + dx, h.box.top + dy, h.box.right + dx, h.box.bottom + dy))
            }

            is Hold.New -> {
                val box = CoverBox.of(h.x, h.y, inX(x), inY(y))
                if (chosen == null) copy(all = all + box, chosen = all.size) else with(box)
            }
        }

    /** Letting go: a tap or a box too small to see leaves what was there. */
    fun up(least: Float): Boxes {
        val before = past.lastOrNull() ?: return copy(hold = null)
        val b = chosen?.let { all.getOrNull(it) }
        val tiny = b != null && hold !is Hold.Whole && (abs(b.right - b.left) < least || abs(b.bottom - b.top) < least)
        return when {
            tiny -> copy(all = before, chosen = null, past = past.dropLast(1), hold = null)
            all == before -> copy(past = past.dropLast(1), hold = null)
            else -> copy(hold = null)
        }
    }

    fun undo(): Boxes = if (past.isEmpty()) this else copy(all = past.last(), past = past.dropLast(1), chosen = null, hold = null)

    fun deleteChosen(): Boxes =
        chosen?.let { i ->
            copy(all = all.filterIndexed { n, _ -> n != i }, chosen = null, past = past.plusElement(all), hold = null)
        } ?: this

    private fun with(box: CoverBox): Boxes = chosen?.let { i -> copy(all = all.mapIndexed { n, b -> if (n == i) box else b }) } ?: this

    private fun inX(x: Float) = x.coerceIn(0f, width)

    private fun inY(y: Float) = y.coerceIn(0f, height)

    private data class CornerAt(
        val x: Float,
        val y: Float,
        val fixedX: Float,
        val fixedY: Float,
    )

    private fun corners(b: CoverBox) =
        listOf(
            CornerAt(b.left, b.top, b.right, b.bottom),
            CornerAt(b.right, b.top, b.left, b.bottom),
            CornerAt(b.left, b.bottom, b.right, b.top),
            CornerAt(b.right, b.bottom, b.left, b.top),
        )
}
