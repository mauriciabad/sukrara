// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.treatments

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.message.MessageBar
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import kotlinx.coroutines.delay

/** What the message after Save says, and its *Undo* (null once undone: it says so and goes). */
data class Confirmation(
    val text: String,
    val undo: Saved?,
    /** A delete's: it stays 10 s instead of 4 s. */
    val long: Boolean = false,
    /** False = something that didn't work (*Not undone*): no check. */
    val done: Boolean = true,
)

/**
 * The quick dialog's message after Save over another app or the lock screen (#100, #373): the app's own [MessageBar] at
 * the bottom of the see-through window, slid in (at once with reduced motion), a polite live region. The first touch
 * outside it closes it, as it goes down. Not in the first moment (the second tap of a double tap on *Save* would take it
 * away unseen), and not in the margin around the bar, where a hurried thumb meant *Undo*.
 */
@Composable
internal fun SavedMessage(
    confirmation: Confirmation,
    onUndo: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** *Undo* is being stored: nothing takes the message away before it says how that went. */
    undoing: Boolean = false,
) {
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    val close by rememberUpdatedState(onClose)
    val doubleTap = LocalViewConfiguration.current.doubleTapTimeoutMillis
    var listening by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(doubleTap)
        listening = true
    }
    val shown = remember { MutableTransitionState(reduced) }.apply { targetState = true }
    Box(
        modifier
            .fillMaxSize()
            .testTag("treatment-around")
            .pointerInput(Unit) {
                awaitEachGesture {
                    // only what the bar left
                    awaitFirstDown()
                    if (listening) close()
                }
            }.safeDrawingPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            shown,
            enter = slideInVertically(tween(if (reduced) 0 else IN_MS)) { it } + fadeIn(tween(if (reduced) 0 else FADE_MS)),
        ) {
            MessageBar(
                text = confirmation.text,
                done = confirmation.done,
                action = confirmation.undo?.let { stringResource(R.string.treatment_undo) },
                onAction = {
                    haptics.confirm()
                    onUndo()
                },
                onClose = onClose,
                swipes = !undoing,
                modifier =
                    Modifier
                        .testTag("treatment-saved")
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                            dismiss {
                                close()
                                true
                            }
                        }.pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
            )
        }
    }
}

private const val IN_MS = 250
private const val FADE_MS = 180
