// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * How the moment leaves, in one piece (the owner picks the close from the prototypes in the PR; this is the
 * recommended **Dissolve**): the window's background blur and its tint fade to nothing while the content sinks
 * slightly and fades, 320 ms, the same for *Done*, the countdown and Back. Back is app-driven and predictive: while
 * the swipe is held the whole moment shrinks to 90 % toward the swipe's edge and the blur thins ([backTo]); on
 * release it dissolves, a cancelled swipe springs back. Reduced motion: a 150 ms cross-fade of tint, blur and content,
 * no movement and no back preview. The window then finishes without a system animation (the app played it).
 */
@Stable
class PenMomentClose(
    private val reduced: Boolean,
) {
    /** The close, 0 (the moment) → 1 (gone). */
    val progress = Animatable(0f)

    /** The predictive back swipe's preview, 0 → 1. */
    val back = Animatable(0f)

    /** Which edge the back swipe comes from ([BackEventCompat.EDGE_LEFT] / [BackEventCompat.EDGE_RIGHT]). */
    var edge by mutableIntStateOf(BackEventCompat.EDGE_LEFT)

    /** The window's background blur now, from its full [radius] (px). */
    fun blur(radius: Int): Int = (radius * (1f - progress.value) * (1f - 0.5f * back.value)).roundToInt()

    /** How much of the moment's tint is left. */
    fun tint(): Float = 1f - progress.value

    /** The back preview: the whole moment shrinks to 90 % toward the swipe's edge. */
    fun Modifier.screen(): Modifier =
        graphicsLayer {
            val b = back.value
            val s = 1f - 0.1f * b
            scaleX = s
            scaleY = s
            translationX = (if (edge == BackEventCompat.EDGE_LEFT) 1f else -1f) * b * size.width * 0.05f
        }

    /** The content dissolving: it fades (gone at 80 %), shrinks by 6 % and sinks 32 dp; reduced motion: it only fades. */
    fun Modifier.content(): Modifier =
        graphicsLayer {
            val q = progress.value
            if (reduced) {
                alpha = 1f - q
            } else {
                alpha = 1f - (q / 0.8f).coerceIn(0f, 1f)
                val s = 1f - 0.06f * q
                scaleX = s
                scaleY = s
                translationY = 32.dp.toPx() * q
            }
        }

    /** The swipe at [fraction] (0..1) from [swipeEdge]; nothing moves with reduced motion. */
    suspend fun backTo(
        fraction: Float,
        swipeEdge: Int,
    ) {
        edge = swipeEdge
        if (!reduced) back.snapTo(EmphasizedDecelerate.transform(fraction))
    }

    /** A cancelled back swipe: the moment springs back. */
    suspend fun backCancelled() = back.animateTo(0f, spring(stiffness = 400f))

    /** The moment stays after all (a pen's new dose came while it closed): all of it is back at once. */
    suspend fun reopen() {
        progress.snapTo(0f)
        back.snapTo(0f)
    }

    /** Plays the close to its end. */
    suspend fun play() {
        if (reduced) {
            progress.animateTo(1f, tween(REDUCED_MS, easing = LinearEasing))
        } else {
            progress.animateTo(1f, tween(DISSOLVE_MS, easing = EmphasizedAccelerate))
        }
    }

    companion object {
        const val DISSOLVE_MS = 320
        const val REDUCED_MS = 150

        /** Material's emphasized curves (motion tokens). */
        val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
        val EmphasizedDecelerate = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
    }
}
