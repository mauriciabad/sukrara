// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source.flow

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onVisibilityChanged
import app.mauri.sukrara.core.model.flow.FlowBeat
import kotlinx.coroutines.delay

/** The clock of the drops, in ms since they left; it runs only while something moves. */
internal typealias FlowClock = Animatable<Float, AnimationVector1D>

/** The drops leave, stop after [run] ms, and the map rests. */
internal suspend fun FlowClock.once(run: Float) {
    if (run > 0f) {
        snapTo(0f)
        animateTo(run, tween(run.toInt(), easing = LinearEasing))
    }
    delay(FlowBeat.rest(run))
}

/** [once] again and again, for as long as the caller's effect lives; nothing when nothing moves. */
internal suspend fun FlowClock.loop(run: Float) {
    while (run > 0f) once(run)
}

/** Whether any of it is on the screen: a map scrolled away doesn't move. (An app out of sight has no frames at all.) */
internal fun Modifier.onSeen(changed: (Boolean) -> Unit): Modifier =
    onVisibilityChanged(minFractionVisible = 0.01f, callback = changed)
