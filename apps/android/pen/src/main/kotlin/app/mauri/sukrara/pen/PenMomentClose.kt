// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.pen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween

/**
 * How the moment leaves after *Done*, *Save*, *Decide later* or its countdown: the one piece to swap for the close
 * animation still being designed. For now a quick fade of the moment (and of the blur behind it) that reveals what
 * was underneath; reduced motion: gone at once. Back leaves through Android's own predictive back
 * (the app behind previewed), so it never runs this.
 */
object PenMomentClose {
    const val FADE_MS = 200

    /** Plays the close on [shown] (1 = the moment fully there, 0 = gone), calling [frame] with each value. */
    suspend fun play(
        shown: Animatable<Float, *>,
        reduced: Boolean,
        frame: (Float) -> Unit,
    ) {
        if (reduced) {
            shown.snapTo(0f)
            frame(0f)
            return
        }
        shown.animateTo(0f, tween(FADE_MS, easing = FastOutLinearInEasing)) { frame(value) }
    }
}
