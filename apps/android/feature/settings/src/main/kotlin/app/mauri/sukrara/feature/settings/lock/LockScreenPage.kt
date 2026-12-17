// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.lock

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.RootSettings
import app.mauri.sukrara.core.data.settings.SchemaSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.LockAppearance
import app.mauri.sukrara.core.model.LockBackground
import app.mauri.sukrara.core.model.LockLook
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.root.AccessProblem
import app.mauri.sukrara.designsystem.root.AccessRunner
import app.mauri.sukrara.designsystem.root.AccessStepBanner
import app.mauri.sukrara.designsystem.root.lockAccessStep
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.PreviewTile
import app.mauri.sukrara.designsystem.rows.PreviewTiles
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.numberLabeler
import app.mauri.sukrara.feature.settings.root.rootNeeds
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.settings.SettingsSpec
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/** Seconds the quick treatment dialog stays over the lock screen before it closes unsaved (`lock.treatmentTime`). */
val LockTreatmentTime = SchemaSettings.number("lock.treatmentTime")

/**
 * The lock-screen widget as the page shows it: on or off, its look, and what Settings knows of the System UI module
 * ([access]); [busy] = a module action runs, [problem] = why the last one failed.
 */
data class LockWidgetUi(
    val on: Boolean,
    val look: LockLook,
    val access: SystemAccessState = SystemAccessState(),
    val busy: Boolean = false,
    val problem: AccessProblem? = null,
    /** *Hide the glucose notification* (`lock.hideNotification`): it steps aside on the lock screen while the widget shows. */
    val hide: Boolean = true,
    /** *Use root* is on (Settings › Advanced › Root). */
    val useRoot: Boolean = true,
)

/** What the widget's rows and its access card do. */
class LockWidgetActions(
    val setOn: (Boolean) -> Unit = {},
    val setHide: (Boolean) -> Unit = {},
    val setBackground: (LockBackground) -> Unit = {},
    val setAppearance: (LockAppearance) -> Unit = {},
    val requestScope: () -> Unit = {},
    val restart: () -> Unit = {},
    val checkRoot: () -> Unit = {},
)

class LockScreenViewModel(
    private val settings: SettingsRepository,
    private val systemAccess: SystemAccessPort,
) : ViewModel() {
    val seconds: StateFlow<Double?> =
        settings.flow(LockTreatmentTime).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val runner = AccessRunner(viewModelScope)

    val widget: StateFlow<LockWidgetUi?> =
        combine(
            combine(
                settings.flow(SurfaceSettings.LockWidget),
                settings.flow(SurfaceSettings.LockHideNotification),
                RootSettings.on(settings, systemAccess.state),
                ::Triple,
            ),
            SurfaceSettings.lockLook(settings),
            systemAccess.state,
            runner.busy,
            runner.problem,
        ) { (on, hide, root), look, access, busy, problem -> LockWidgetUi(on, look, access, busy, problem, hide, root) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val actions =
        LockWidgetActions(
            setOn = { on -> viewModelScope.launch { settings.set(SurfaceSettings.LockWidget, on) } },
            setHide = { hide -> viewModelScope.launch { settings.set(SurfaceSettings.LockHideNotification, hide) } },
            setBackground = { b -> viewModelScope.launch { settings.set(SurfaceSettings.LockWidgetBackground, b.key) } },
            setAppearance = { a -> viewModelScope.launch { settings.set(SurfaceSettings.LockWidgetAppearance, a.key) } },
            requestScope = { runner.run { systemAccess.requestScope() } },
            restart = { runner.run { systemAccess.restartSystemUi() } },
            checkRoot = {
                runner.run {
                    systemAccess.checkRoot()
                    null
                }
            },
        )

    fun set(value: Double) {
        viewModelScope.launch { settings.set(LockTreatmentTime, value) }
    }

    /** Back on the page: ask LSPosed again (the person may come back from enabling the module), never `su`. */
    fun refresh() {
        systemAccess.refresh()
    }
}

@StringRes
fun lockBackgroundLabel(b: LockBackground): Int =
    when (b) {
        LockBackground.NONE -> R.string.st_lock_bg_none
        LockBackground.SHADOW -> R.string.st_lock_bg_shadow
        LockBackground.DIM -> R.string.st_lock_bg_dim
        LockBackground.CARD -> R.string.st_lock_bg_card
        LockBackground.FROSTED -> R.string.st_lock_bg_frosted
    }

@StringRes
fun lockAppearanceLabel(a: LockAppearance): Int =
    when (a) {
        LockAppearance.AUTO -> R.string.st_lock_look_auto
        LockAppearance.LIGHT -> R.string.st_lock_look_light
        LockAppearance.DARK -> R.string.st_lock_look_dark
    }

/** The widget's switch summary: what it is while it shows (or is off), else what it still needs. */
@StringRes
fun lockWidgetSummary(ui: LockWidgetUi): Int =
    when {
        !ui.on -> R.string.st_lock_widget_off
        ui.access.module.active -> R.string.st_lock_widget_on
        else -> R.string.st_lock_widget_needs_module
    }

/** *Hide the glucose notification*'s summary: what it does while on, that it doesn't while off. */
@StringRes
fun lockHideSummary(ui: LockWidgetUi): Int =
    when {
        ui.hide -> R.string.st_lock_hide_on
        else -> R.string.st_lock_hide_off
    }

/** The module's missing step with its fix, as a notice on the page. */
@Composable
private fun LockAccessBanner(
    widget: LockWidgetUi,
    actions: LockWidgetActions,
) {
    AccessStepBanner(
        lockAccessStep(widget.access, widget.on),
        widget.access,
        widget.busy,
        widget.problem,
        actions.checkRoot,
        actions.requestScope,
        actions.restart,
        Modifier.padding(NoticeDefaults.PageMargins),
    )
}

/**
 * Settings › Lock screen: the lock-screen widget (*Lock screen widget*, *Hide the glucose notification*, *Background* and
 * *Appearance* picked by their pictures, drawn with [config] and, with a [pump], its active insulin; the module's missing
 * step as a card above them) and *Add treatment over the lock screen* (*Time to save*: 10 / 20 / 30 / 60 s or a custom
 * 10–120 s; from the notification and the tile too, so it needs no root). Without root, or with *Use root* off, the
 * widget's whole part is greyed and a tap on any of it opens Settings › Advanced › Root ([openRoot]).
 */
@Composable
fun LockScreenContent(
    seconds: Double,
    onSet: (Double) -> Unit,
    onBack: () -> Unit,
    widget: LockWidgetUi,
    actions: LockWidgetActions = LockWidgetActions(),
    config: GraphConfig = GraphConfig(),
    pump: Boolean = false,
    openRoot: () -> Unit = {},
) {
    var choosingTime by rememberSaveable { mutableStateOf(false) }
    val label = numberLabeler()
    val spec = SettingsSpec.LOCK_TREATMENT_TIME
    SettingsPage(stringResource(R.string.st_lock_title), onBack) {
        val needsRoot = rootNeeds(widget.useRoot, widget.access, openRoot)
        if (needsRoot == null) LockAccessBanner(widget, actions)
        MainSwitchRow(
            stringResource(R.string.st_lock_widget),
            widget.on,
            actions.setOn,
            greyed = needsRoot,
            note = stringResource(lockWidgetSummary(widget)),
        )
        GreyedBelow(needsRoot ?: greyedBySwitch(widget.on)) {
            SettingsGroup {
                SwitchRow(
                    stringResource(R.string.st_lock_hide),
                    // the stored choice, greyed while the widget is off (like every greyed switch in Settings)
                    widget.hide,
                    actions.setHide,
                    summary = stringResource(lockHideSummary(widget)),
                    // hidden, not muted (notifications_off is the app's Mute)
                    icon = DsR.drawable.ds_ic_visibility_off,
                )
            }
            SettingsGroup(title = stringResource(R.string.st_lock_background)) {
                LookTiles(LockBackground.entries, widget.look.background, ::lockBackgroundLabel, actions.setBackground) {
                    LockLookPicture(widget.look.copy(background = it), config, pump)
                }
            }
            SettingsGroup(title = stringResource(R.string.st_lock_appearance)) {
                LookTiles(LockAppearance.entries, widget.look.appearance, ::lockAppearanceLabel, actions.setAppearance) {
                    LockLookPicture(widget.look.copy(appearance = it), config, pump)
                }
            }
            FooterText(stringResource(R.string.st_lock_look_auto_note))
        }
        FooterText(stringResource(R.string.st_lock_widget_footer))
        SettingsGroup(title = stringResource(R.string.st_lock_treatment)) {
            ValueRow(
                stringResource(R.string.st_lock_time),
                label(spec, seconds),
                { choosingTime = true },
                icon = DsR.drawable.ds_ic_timer,
                description = stringResource(R.string.st_lock_time_what),
            )
        }
        FooterText(stringResource(R.string.st_lock_footer))
    }
    if (choosingTime) {
        NumberDialog(
            stringResource(R.string.st_lock_time),
            NumberInput(spec),
            seconds,
            { label(spec, it) },
            { choosingTime = false },
            onChoose = onSet,
        )
    }
}

/** Every look as a tile with its picture: two side by side, one with a large text (the names keep their words whole). */
@Composable
private fun <T> LookTiles(
    looks: List<T>,
    selected: T,
    label: (T) -> Int,
    onSelect: (T) -> Unit,
    picture: @Composable (T) -> Unit,
) = PreviewTiles(
    looks.map { look -> PreviewTile(stringResource(label(look))) { picture(look) } },
    looks.indexOf(selected),
    { onSelect(looks[it]) },
    pictureHeight = null,
    perRow = if (LocalDensity.current.fontScale >= LARGE_TEXT) 1 else 2,
)

private const val LARGE_TEXT = 1.5f
