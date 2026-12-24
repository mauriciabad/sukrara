// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.message

import android.os.SystemClock
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What a window that is closing (the treatment sheet) leaves for the page under it to say. [undo] runs what takes it
 * back and says how that went; it must not depend on the page (it may be gone by then).
 */
class AppMessage(
    val text: String,
    val done: Boolean = true,
    val undo: (() -> Unit)? = null,
)

/**
 * The newest message for whichever page of the app is in front ([ShowAppMessages]): one at a time, a newer one takes the
 * place of the last. Saying it is all this does: what it tells was stored before, and closing or missing it changes
 * nothing. One nobody saw within [FRESH_MS] (the app was left) is dropped, never told late as if just done; one that
 * says something failed waits until it is seen.
 */
class AppMessages(
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    private var at = 0L
    private val state = MutableStateFlow<AppMessage?>(null)
    val current: StateFlow<AppMessage?> = state.asStateFlow()

    fun post(message: AppMessage) {
        at = now()
        state.value = message
    }

    /** [message] was closed, answered or timed out (a newer one stays). */
    fun gone(message: AppMessage) {
        state.compareAndSet(message, null)
    }

    internal fun due(message: AppMessage) = !message.done || now() - at < FRESH_MS

    companion object {
        const val FRESH_MS = 10_000L
    }
}

/** Says [messages] in [snackbar] (the page's [MessageHost]) while the page is in front. */
@Composable
fun ShowAppMessages(
    messages: AppMessages,
    snackbar: SnackbarHostState,
) {
    val haptics = rememberHaptics()
    val undo = stringResource(R.string.ds_undo)
    // resumed: the closing window is gone, so TalkBack says it on this page
    val message by messages.current.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.RESUMED)
    LaunchedEffect(message) {
        val m = message ?: return@LaunchedEffect
        // only *Undone*: never in the place of another entry's *Undo* that came meanwhile
        val minor = m.done && m.undo == null && snackbar.currentSnackbarData?.visuals?.actionLabel != null
        if (messages.due(m) && !minor) {
            snackbar.currentSnackbarData?.dismiss()
            // time to read and reach Undo (as [showUndo]); without one, short
            val time = if (m.undo != null) SnackbarDuration.Long else SnackbarDuration.Short
            val label = undo.takeIf { m.undo != null }
            val result =
                if (m.done) {
                    snackbar.showSnackbar(DoneVisuals(m.text, label, time))
                } else {
                    snackbar.showSnackbar(m.text, label, withDismissAction = true, duration = time)
                }
            if (result == SnackbarResult.ActionPerformed) {
                haptics.confirm()
                m.undo?.invoke()
            }
        }
        messages.gone(m)
    }
}
