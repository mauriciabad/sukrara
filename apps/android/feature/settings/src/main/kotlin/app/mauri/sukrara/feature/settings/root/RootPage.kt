// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.root

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.RootSettings
import app.mauri.sukrara.core.model.ModuleState
import app.mauri.sukrara.core.model.RootAccess
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.platform.NeedsAndroid
import app.mauri.sukrara.designsystem.root.AccessProblem
import app.mauri.sukrara.designsystem.root.AccessRunner
import app.mauri.sukrara.designsystem.root.AccessStepBanner
import app.mauri.sukrara.designsystem.root.accessStep
import app.mauri.sukrara.designsystem.root.lockAccessStep
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.GreyedFix
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/** Settings › Advanced › Root: *Use root*, what Sukrara knows of root here, [busy] = a root action runs, [problem] = why the last failed. */
data class RootUi(
    val on: Boolean,
    val access: SystemAccessState = SystemAccessState(),
    val busy: Boolean = false,
    val problem: AccessProblem? = null,
)

/** What the page does. */
class RootActions(
    val setOn: (Boolean) -> Unit = {},
    val checkRoot: () -> Unit = {},
    val requestScope: () -> Unit = {},
    val restart: () -> Unit = {},
    val openLock: () -> Unit = {},
    val openStatusBar: () -> Unit = {},
    val openPlacement: () -> Unit = {},
)

/**
 * Why an option that needs root can't be used, null = it can: Android is older than 14, the phone shows no root, or *Use root* ([on])
 * is off. Many people don't know what root is, so a tap on it opens the page that says it ([open]) at once.
 */
@Composable
fun rootNeeds(
    on: Boolean,
    access: SystemAccessState,
    open: () -> Unit,
): Greyed? {
    NeedsAndroid.root()?.let { return it }
    if (on && access.phoneHasRoot) return null
    val why = if (access.phoneHasRoot) R.string.st_root_turn_on else R.string.st_needs_root
    return Greyed(stringResource(why), GreyedFix(stringResource(R.string.st_root_open), open, atOnce = true))
}

class RootViewModel(
    private val settings: SettingsRepository,
    private val systemAccess: SystemAccessPort,
) : ViewModel() {
    private val runner = AccessRunner(viewModelScope)

    val ui: StateFlow<RootUi?> =
        combine(RootSettings.on(settings, systemAccess.state), systemAccess.state, runner.busy, runner.problem, ::RootUi)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** On is also the request for root (Magisk's prompt; KernelSU and APatch answer at once). */
    fun setOn(on: Boolean) {
        viewModelScope.launch {
            RootSettings.set(settings, on)
            if (on && !systemAccess.state.value.granted) runCatching { systemAccess.checkRoot() }
        }
    }

    fun checkRoot() =
        runner.run {
            systemAccess.checkRoot()
            null
        }

    fun requestScope() = runner.run { systemAccess.requestScope() }

    fun restart() = runner.run { systemAccess.restartSystemUi() }

    /**
     * Back on the page: look for signs of root and ask LSPosed again (no `su`); root itself only after a request that
     * didn't get it (the person may come back from allowing Sukrara in their root manager).
     */
    fun refresh() {
        systemAccess.refresh()
        val root = systemAccess.state.value.root
        if (ui.value?.on == true && root != RootAccess.Granted && root != RootAccess.Unknown) {
            viewModelScope.launch { runCatching { systemAccess.checkRoot() } }
        }
    }
}

/**
 * The page: *Use root* over everything that needs it, what root is in one short text, the one step that is missing with
 * its fix, what was found on this phone, and the way to each thing that uses it.
 */
@Composable
fun RootContent(
    ui: RootUi,
    actions: RootActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val access = ui.access
    // root that works now after the switch asked for it: the one confirmation the person waited for
    val haptics = rememberHaptics()
    var wasAsking by remember { mutableStateOf(access.asking) }
    LaunchedEffect(access.asking, access.granted) {
        if (wasAsking && !access.asking && access.granted) haptics.confirm()
        wasAsking = access.asking
    }
    val needsAndroid = NeedsAndroid.root()
    SettingsPage(stringResource(R.string.st_root), onBack, modifier) {
        MainSwitchRow(stringResource(R.string.st_root_use), ui.on, actions.setOn, greyed = needsAndroid)
        FooterText(stringResource(R.string.st_root_what))
        if (needsAndroid == null) {
            AccessStepBanner(
                accessStep(access, ui.on) ?: lockAccessStep(access, ui.on),
                access,
                ui.busy,
                ui.problem,
                actions.checkRoot,
                actions.requestScope,
                actions.restart,
                Modifier.padding(NoticeDefaults.PageMargins),
            )
        }
        SettingsGroup(title = stringResource(R.string.st_root_phone)) {
            InfoRow(stringResource(R.string.st_root), summary = stringResource(rootFound(access)), icon = DsR.drawable.ds_ic_lock_open)
            InfoRow(
                stringResource(R.string.st_root_module),
                summary = stringResource(moduleFound(access.module)) + "\n" + stringResource(R.string.st_root_module_what),
                icon = DsR.drawable.ds_ic_apps,
            )
        }
        GreyedBelow(needsAndroid ?: greyedBySwitch(ui.on)) {
            SettingsGroup(
                title = stringResource(R.string.st_root_needs),
                greyed = greyedUnless(access.phoneHasRoot, stringResource(R.string.st_needs_root)),
            ) {
                NavigationRow(
                    stringResource(R.string.st_lock_widget),
                    actions.openLock,
                    summary = stringResource(R.string.st_root_lock),
                    icon = DsR.drawable.ds_ic_screen_lock_portrait,
                )
                NavigationRow(
                    stringResource(DsR.string.ds_notif_style_root),
                    actions.openStatusBar,
                    summary = stringResource(DsR.string.ds_notif_style_root_summary),
                    icon = DsR.drawable.ds_ic_status_bar_notification,
                )
                NavigationRow(
                    stringResource(R.string.st_root_placement),
                    actions.openPlacement,
                    summary = stringResource(R.string.st_root_placement_what),
                    icon = DsR.drawable.ds_ic_align_horizontal_left,
                )
            }
        }
    }
}

/** What is known of root: Sukrara's, refused, only seen, or none (KernelSU and APatch hide it until Sukrara is allowed). */
internal fun rootFound(access: SystemAccessState): Int =
    when {
        access.granted -> R.string.st_root_yours
        access.root == RootAccess.Refused -> R.string.st_root_refused
        access.rootSeen || access.module.installed -> R.string.st_root_found
        else -> R.string.st_root_none
    }

internal fun moduleFound(module: ModuleState): Int =
    when (module) {
        ModuleState.Checking -> R.string.st_root_module_checking
        ModuleState.Missing -> R.string.st_root_module_none
        ModuleState.NoScope -> R.string.st_root_module_scope
        ModuleState.Restart, ModuleState.Update -> R.string.st_root_module_restart
        ModuleState.Active -> R.string.st_root_module_on
    }
