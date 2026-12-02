// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** An optional part of a column: fades and expands in, fades and shrinks out (snaps with reduced motion). */
@Composable
fun Reveal(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val r = LocalReducedMotion.current
    AnimatedVisibility(
        visible,
        modifier,
        enter = fadeIn(Motion.defaultEffects(r)) + expandVertically(Motion.defaultSpatial(r)),
        exit = fadeOut(Motion.fastEffects(r)) + shrinkVertically(Motion.defaultSpatial(r)),
    ) {
        Column { content() }
    }
}

/** Cross-fades between contents (a status label, a section that changes with a permission). */
@Composable
fun <S> Swap(
    state: S,
    modifier: Modifier = Modifier,
    content: @Composable AnimatedContentScope.(S) -> Unit,
) {
    val r = LocalReducedMotion.current
    AnimatedContent(
        state,
        modifier,
        transitionSpec = {
            fadeIn(Motion.defaultEffects(r)) togetherWith fadeOut(Motion.fastEffects(r)) using
                SizeTransform(clip = false) { _, _ -> Motion.defaultSpatial(r) }
        },
        label = "swap",
        content = content,
    )
}
