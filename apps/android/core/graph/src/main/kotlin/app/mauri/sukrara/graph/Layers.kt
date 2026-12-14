// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF

/*
 * One even layer (Layers.swift on the Mac). A translucent element drawn as several overlapping pieces comes out darker
 * where they overlap. These draw such an element as one layer instead: its pieces opaque inside, the whole faded at
 * once, so it reads as one even tint.
 */

/**
 * [block] drawn opaque inside one layer faded by [alpha] (0–255); [bounds] = what it can reach (null: the whole
 * canvas). At full strength, just [block].
 */
internal inline fun Canvas.oneLayer(
    alpha: Int,
    bounds: RectF? = null,
    block: () -> Unit,
) {
    val layer = if (alpha < 255) saveLayerAlpha(bounds, alpha) else -1
    block()
    if (layer >= 0) restoreToCount(layer)
}

/**
 * [block] over what is under it in the same group, replacing it: what it covers is erased first, then [block] is
 * drawn as [oneLayer] at [alpha]. Where two faded pieces meet, the later one shows alone instead of the two adding up.
 * Call it only inside a [group], or the erase cuts into the card.
 */
internal inline fun Canvas.replacing(
    alpha: Int,
    bounds: RectF? = null,
    block: () -> Unit,
) {
    val erase = saveLayer(bounds, Paint().apply { blendMode = BlendMode.DST_OUT })
    block()
    restoreToCount(erase)
    oneLayer(alpha, bounds, block)
}

/** [block] in a layer of its own at full strength: the group [replacing] erases within. */
internal inline fun Canvas.group(
    bounds: RectF? = null,
    block: () -> Unit,
) {
    val layer = saveLayer(bounds, null)
    block()
    restoreToCount(layer)
}
