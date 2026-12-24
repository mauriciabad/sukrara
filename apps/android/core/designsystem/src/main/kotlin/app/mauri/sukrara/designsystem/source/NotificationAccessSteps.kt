// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.RestrictedPhase
import app.mauri.sukrara.core.model.notifications.RestrictedSteps
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.rows.StepRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The page of Android's the person went to. */
private enum class AccessPage { Access, AppInfo }

/**
 * THE way to Sukrara's notification access, for every app whose notifications it reads: one line (*Allow* opens Sukrara's
 * own access page), or, where Android blocks it as a restricted setting (an install from a file; another installer only
 * after a return without access), the three steps past it in its place (docs/51 "Restricted settings", #216): *Try it once*
 * (Android refuses: *App was denied access*; before that App info has nothing to allow), *Allow restricted settings* (App
 * info › ⋮), *Notification access*. They tick from what the person did (Android's state is hidden from apps); back from App
 * info, the access page opens again by itself after a beat (the tick seen first). Back from the access page still without
 * access after App info: that step to do again. [why] = what Sukrara reads with it. A row per step, for a column.
 */
@Composable
fun NotificationAccessSteps(
    access: Boolean,
    restriction: AccessRestriction,
    why: String,
    openAccess: () -> Unit,
    openAppInfo: () -> Unit,
) {
    var phase by rememberSaveable { mutableStateOf(RestrictedPhase.Start) }
    // where the person went: back from there (the step resumed), the phase moves on
    var away by rememberSaveable { mutableStateOf<AccessPage?>(null) }
    var shown by rememberSaveable { mutableStateOf(false) }
    val granted by rememberUpdatedState(access)
    val reduced = LocalReducedMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    fun go(page: AccessPage) {
        away = page
        if (page == AccessPage.Access) openAccess() else openAppInfo()
    }
    var back by remember { mutableStateOf<AccessPage?>(null) }
    LifecycleResumeEffect(Unit) {
        back = away
        away = null
        onPauseOrDispose { }
    }
    // the access re-read on resume lands first, then the step ticks (or the App info step is to do again)
    LaunchedEffect(back) {
        val from = back ?: return@LaunchedEffect
        delay(SETTLE_MS)
        phase = phase.back(fromAppInfo = from == AccessPage.AppInfo, access = granted)
        back = null
    }
    val steps = RestrictedSteps.of(restriction, phase, access, shown)
    LaunchedEffect(steps != null) { if (steps != null) shown = true }
    // back from App info: the access page again once the tick has shown (none if access came meanwhile)
    LaunchedEffect(phase) {
        if (phase != RestrictedPhase.Allowed || granted) return@LaunchedEffect
        delay(if (reduced) 0L else REOPEN_MS)
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        if (!granted && phase == RestrictedPhase.Allowed && away == null) go(AccessPage.Access)
    }
    val allow = stringResource(R.string.ds_blocked_allow) to { go(AccessPage.Access) }
    if (steps == null) {
        StepRow(stringResource(R.string.ds_access), why, done = access, action = allow)
        return
    }
    StepRow(
        stringResource(R.string.ds_access_try),
        stringResource(R.string.ds_access_try_text),
        done = steps.tried,
        action = allow.takeIf { steps.tryAllow },
    )
    StepRow(
        stringResource(R.string.ds_access_restricted),
        stringResource(R.string.ds_access_restricted_text),
        done = steps.allowed,
        action = (stringResource(R.string.ds_access_app_info) to { go(AccessPage.AppInfo) }).takeIf { steps.appInfo },
    )
    StepRow(stringResource(R.string.ds_access), why, done = steps.access, action = allow.takeIf { steps.allow })
}

/** Back from another page: the wait for the access read again on resume. */
private const val SETTLE_MS = 400L

/** Back from App info: the wait before the access page opens again, so the step's tick is seen. */
private const val REOPEN_MS = 600L
