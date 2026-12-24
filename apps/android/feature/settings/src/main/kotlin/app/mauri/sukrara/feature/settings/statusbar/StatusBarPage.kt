// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.statusbar

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.ChipHide
import app.mauri.sukrara.core.data.settings.HookPosition
import app.mauri.sukrara.core.data.settings.NotificationStyleSettings
import app.mauri.sukrara.core.data.settings.RootSettings
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.CountdownChannel
import app.mauri.sukrara.core.model.GlucoseNotificationChannel
import app.mauri.sukrara.core.model.HiddenCountdowns
import app.mauri.sukrara.core.model.LiveUpdatesPort
import app.mauri.sukrara.core.model.NotificationIcon
import app.mauri.sukrara.core.model.NotificationStyle
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SystemAccessPort
import app.mauri.sukrara.core.model.SystemAccessState
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.storage.SettingSpec
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.notification.GlucoseNotificationRows
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.root.AccessProblem
import app.mauri.sukrara.designsystem.root.AccessRunner
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.feature.settings.OwnPreview
import app.mauri.sukrara.feature.settings.PreviewFrame
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.graph.PumpHere
import app.mauri.sukrara.feature.settings.graph.insulinNeeds
import app.mauri.sukrara.feature.settings.root.rootNeeds
import app.mauri.sukrara.feature.settings.showsYours
import app.mauri.sukrara.graph.BarInsulin
import app.mauri.sukrara.graph.BarParts
import app.mauri.sukrara.graph.BarText
import app.mauri.sukrara.graph.ChipRoom
import app.mauri.sukrara.graph.ExampleCard
import app.mauri.sukrara.graph.GraphConfig
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.graph.NotificationPicture
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Settings › Status bar (docs/36 §11, §14): where the glucose shows in the status bar decides what the glucose
 * notification can be, so the one choice is here; what the text and the icon show, where the text goes and the
 * notification's own rows are under it, greyed while the choice doesn't have them.
 */
data class NotificationPagePrefs(
    val style: NotificationStyle,
    /** The notification's icon for the choice in use ([NotificationStyleSettings.icon]). */
    val icon: NotificationIcon,
    /** The glucose notification's value on the lock screen (#94). */
    val lockScreen: Boolean,
    /** The card in the range colour. */
    val colorize: Boolean,
    /** The root value's placement ([app.mauri.sukrara.core.data.settings.HookPosition]) and colour. */
    val position: String,
    val rootColor: Boolean,
    /** Alerts ring in the glucose notification (*Separate alert notifications* off). */
    val alertsInside: Boolean,
    /** *What the text shows* in the chip and the text (`pump.iobBeside`), as stored. */
    val shows: BarText = BarText.GLUCOSE,
    /** The person's own glucose and active insulin now, for *Your data*. */
    val yours: BarScene = BarScene(null, null, null, GraphConfig()),
    /** *Use root* is on (Settings › Advanced › Root). */
    val useRoot: Boolean = true,
    /** *Hide the chip* while other apps show a Live Update (#345). */
    val chipHide: ChipHidePrefs = ChipHidePrefs(),
) {
    /** The card's settings in use: the unit, the ranges, the arrow's look. */
    val config: GraphConfig get() = yours.config
}

/**
 * What Android allows and shows now (re-read on resume: the person changes them in Android's settings):
 * [liveUpdates] = Sukrara may post Live Updates, [shown] = the glucose notification's channel, its group and the app's
 * notifications are on, [countdowns] = the same for the sensor countdowns' channel.
 */
data class AndroidNotification(
    val liveUpdates: Boolean,
    val shown: Boolean,
    val countdowns: Boolean = true,
)

class StatusBarViewModel(
    private val settings: SettingsRepository,
    private val systemAccess: SystemAccessPort,
    recent: Flow<List<Reading>> = flowOf(emptyList()),
    private val clock: Clock? = null,
    pump: Flow<Boolean> = flowOf(false),
    pumpState: Flow<PumpState> = flowOf(PumpState()),
    sensor: Flow<SensorState> = flowOf(SensorState.None),
    source: Flow<SourceSpec?> = flowOf(null),
    hidden: Flow<HiddenCountdowns> = flowOf(HiddenCountdowns()),
    private val liveUpdates: LiveUpdatesPort = LiveUpdatesPort.None,
    /** A glucose alert goes on ([app.mauri.sukrara.core.model.AlertUiState.goesOn]): the chip isn't hidden meanwhile. */
    alert: Flow<Boolean> = flowOf(false),
) : ViewModel() {
    /** The sensor, and the end of the warm-up the notification counts down to (the wearer's, *Warm-up countdown* on, not swiped away). */
    private val warming: Flow<Pair<SensorState, Long?>> =
        combine(sensor, source, SurfaceSettings.sensorEnd(settings), hidden) { s, spec, config, swiped ->
            val counts = spec?.owner == true && config.warmup && !swiped.warmup
            s to (s as? SensorState.WarmingUp)?.takeIf { counts }?.readyAt?.epochSecond
        }

    private val yours: Flow<BarScene> =
        combine(recent, GraphSettings.config(settings, pump), pumpState, warming) { readings, config, state, (worn, ready) ->
            val now = clock?.now()
            BarScene(
                now?.let { NotificationIconPreview.look(readings, it, config.unit, worn) },
                readings.lastOrNull()?.mgdl,
                now?.let { BarInsulin.of(state, it.epochSecond) },
                config,
                at = readings.lastOrNull()?.t?.epochSecond ?: 0,
                now = now?.epochSecond ?: 0,
                warmupEnd = ready,
            )
        }.onStart { emit(BarScene(null, null, null, GraphConfig())) }

    val prefs: StateFlow<NotificationPagePrefs?> =
        combine(
            NotificationStyleSettings.flow(settings),
            NotificationStyleSettings.iconFlow(settings),
            combine(settings.flow(SurfaceSettings.LockScreen), settings.flow(SurfaceSettings.Colorize), ::Pair),
            combine(settings.flow(SurfaceSettings.RootPosition), settings.flow(SurfaceSettings.RootColor), ::Pair),
            combine(settings.flow(SurfaceSettings.SeparateAlerts), yours, settings.flow(GraphSettings.Pump.IobBeside), ::Triple),
        ) { style, icon, (lock, colorize), (position, color), (separate, yours, shows) ->
            NotificationPagePrefs(
                style,
                icon,
                lock,
                colorize,
                position,
                color,
                alertsInside = !separate,
                shows = BarText.of(shows),
                yours = yours,
            )
        }.combine(RootSettings.on(settings, systemAccess.state)) { p, root -> p.copy(useRoot = root) }
            .combine(combine(settings.flow(ChipHide.On), ChipHide.stays(settings), liveUpdates.now, alert, ::ChipHidePrefs)) { p, hide ->
                p.copy(chipHide = hide)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val access: StateFlow<SystemAccessState> = systemAccess.state

    private val runner = AccessRunner(viewModelScope)

    /** A root / LSPosed action is running; [problem] = why the last one failed (shown in the card). */
    val busy: StateFlow<Boolean> = runner.busy
    val problem: StateFlow<AccessProblem?> = runner.problem

    /** The choice; the root text is also the request for root (Magisk's prompt; KernelSU / APatch answer at once). */
    fun setStyle(style: NotificationStyle) {
        viewModelScope.launch {
            NotificationStyleSettings.set(settings, style)
            if (style == NotificationStyle.Text && !systemAccess.state.value.granted) {
                runCatching { systemAccess.checkRoot() }
            }
        }
    }

    fun setIcon(icon: NotificationIcon) {
        viewModelScope.launch { NotificationStyleSettings.setIcon(settings, icon) }
    }

    fun checkRoot() =
        runner.run {
            systemAccess.checkRoot()
            null
        }

    fun requestScope() = runner.run { systemAccess.requestScope() }

    fun restart() = runner.run { systemAccess.restartSystemUi() }

    /**
     * Back on the page: look for signs of root and ask LSPosed again (no `su`); ask for root again only while the root
     * choice is on and root isn't granted yet (the person may come back from allowing Sukrara in their root manager).
     */
    fun refresh() {
        liveUpdates.refresh()
        systemAccess.refresh()
        if (!systemAccess.state.value.granted && prefs.value?.style == NotificationStyle.Text) {
            viewModelScope.launch { runCatching { systemAccess.checkRoot() } }
        }
    }

    private fun <T> set(
        spec: SettingSpec<T>,
        value: T,
    ) {
        viewModelScope.launch { settings.set(spec, value) }
    }

    fun setChipHide(on: Boolean) = set(ChipHide.On, on)

    /** Whether the chip hides for the app [pkg]. */
    fun setChipHides(
        pkg: String,
        hides: Boolean,
    ) {
        viewModelScope.launch { ChipHide.set(settings, pkg, hides) }
    }

    /** Android's page of Sukrara's notification access. */
    fun openNotificationAccess() = liveUpdates.openAccess()

    fun setColorize(on: Boolean) = set(SurfaceSettings.Colorize, on)

    fun setLockScreen(on: Boolean) = set(SurfaceSettings.LockScreen, on)

    fun setPosition(position: String) = set(SurfaceSettings.RootPosition, position)

    fun setRootColor(on: Boolean) = set(SurfaceSettings.RootColor, on)

    fun setShows(shows: BarText) {
        viewModelScope.launch { settings.set(GraphSettings.Pump.IobBeside, shows.key) }
    }

    /** *Alerts in the notification* (the same setting as Alerts › *Separate alert notifications*, the other way round). */
    fun setAlertsInside(on: Boolean) = set(SurfaceSettings.SeparateAlerts, !on)
}

/** What the page does. */
class NotificationPageActions(
    val setStyle: (NotificationStyle) -> Unit = {},
    val setIcon: (NotificationIcon) -> Unit = {},
    val setColorize: (Boolean) -> Unit = {},
    val setLockScreen: (Boolean) -> Unit = {},
    val setAlertsInside: (Boolean) -> Unit = {},
    val openPlacement: () -> Unit = {},
    val openChipHide: () -> Unit = {},
    val setRootColor: (Boolean) -> Unit = {},
    val setShows: (BarText) -> Unit = {},
    /** Settings › Source's *Choose pump*: active insulin needs one. */
    val openChoosePump: () -> Unit = {},
    /** Settings › Advanced › Root: what needs root, while it can't be used. */
    val openRoot: () -> Unit = {},
    val allowLiveUpdates: () -> Unit = {},
    /** Android's page of the glucose notification's channel (where the person turns it on or off). */
    val openGlucoseChannel: () -> Unit = {},
    val checkRoot: () -> Unit = {},
    val requestScope: () -> Unit = {},
    val restart: () -> Unit = {},
)

/** Whether Android lets Sukrara post Live Updates now (the person can turn them off per app; re-read on resume). */
fun Context.liveUpdatesAllowed(): Boolean =
    Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1 &&
        runCatching { getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }.getOrDefault(false)

/**
 * Whether Android shows the glucose notification: its channel, the channel's group and Sukrara's notifications are on
 * (any of them off drops every post; docs/36 §14). No channel yet (before monitoring ever ran): shown.
 */
fun Context.glucoseNotificationShown(): Boolean = channelShown(GlucoseNotificationChannel.ID)

private fun Context.channelShown(id: String): Boolean =
    runCatching {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = nm.getNotificationChannel(id) ?: return@runCatching nm.areNotificationsEnabled()
        val groupOff = channel.group?.let { nm.getNotificationChannelGroup(it)?.isBlocked } == true
        nm.areNotificationsEnabled() && channel.importance != NotificationManager.IMPORTANCE_NONE && !groupOff
    }.getOrDefault(true)

fun Context.androidNotification() =
    AndroidNotification(liveUpdatesAllowed(), glucoseNotificationShown(), channelShown(CountdownChannel.ID))

/** Android's per-app Live Updates switch. */
fun Context.openLiveUpdateSettings() {
    val intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    openPage(intent)
}

/**
 * Android's page of the glucose notification's channel (its on / off switch), or the app's notifications while
 * they are all off (the channel's page can't turn them on).
 */
fun Context.openGlucoseChannelSettings() {
    val appOff = runCatching { !getSystemService(NotificationManager::class.java).areNotificationsEnabled() }.getOrDefault(false)
    val intent =
        if (appOff) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        } else {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, GlucoseNotificationChannel.ID)
        }.putExtra(Settings.EXTRA_APP_PACKAGE, packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    openPage(intent)
}

/**
 * The page (#315): the phone's top with the choice made, the step Android or root still needs, and then every group, always
 * there: where the glucose shows, what the text shows, what the icon shows, the text's place and colour, and the
 * notification's own rows. What the choice in use doesn't have is greyed with why and keeps its stored value. *Your data*
 * draws the person's own glucose, with their own notification ([ownNotification]).
 */
@Composable
fun StatusBarContent(
    prefs: NotificationPagePrefs,
    android: AndroidNotification,
    access: SystemAccessState,
    busy: Boolean,
    problem: AccessProblem?,
    actions: NotificationPageActions,
    pump: PumpHere = PumpHere(),
    preview: OwnPreview = OwnPreview(),
    ownNotification: @Composable (coloured: Boolean) -> NotificationPicture? = { null },
    onBack: () -> Unit,
) {
    val style = prefs.style
    val chip = style == NotificationStyle.Chip
    val inText = style == NotificationStyle.Text
    // root that works now after the choice asked for it: the one confirmation the person waited for
    val haptics = rememberHaptics()
    var wasAsking by remember { mutableStateOf(access.asking) }
    LaunchedEffect(access.asking, access.granted) {
        if (wasAsking && !access.asking && access.granted) haptics.confirm()
        wasAsking = access.asking
    }
    val insulin = insulinNeeds(pump, actions.openChoosePump)
    val roomy = chipHasRoom(prefs.config)
    val shows =
        when {
            insulin != null -> BarText.GLUCOSE
            chip && prefs.shows.insulin -> if (roomy) BarText.WITH_INSULIN else BarText.GLUCOSE
            else -> prefs.shows
        }
    val example = remember(prefs.config, pump.sendsIob) { BarScene.example(prefs.config, pump.sendsIob) }
    val yours = preview.showsYours(null)
    // Android refuses the countdown its chip or its channel: the notification has none, the picture neither
    val counts = android.liveUpdates && android.countdowns
    val scene = if (yours) prefs.yours.let { if (counts) it else it.copy(warmupEnd = null) } else example
    // without a value now the choices are the example's; the ones that need a pump they don't have are drawn with the example's insulin
    val valued = if (scene.look?.shown == false) example else scene
    val drawn = if (valued.insulin == null) valued.copy(insulin = BarInsulin(ExampleCard.INSULIN)) else valued
    SettingsPage(stringResource(R.string.st_statusbar_title), onBack) {
        PreviewFrame(preview, ground = false) { own ->
            val coloured = prefs.colorize && !chip
            PhoneTop(
                BarChoice(style, shows, prefs.icon, prefs.position, prefs.rootColor),
                scene,
                coloured,
                { if (own) ownNotification(coloured) else exampleNotification(prefs.config, pump.sendsIob, coloured) },
            )
        }
        Steps(style, android, access, busy, problem, actions)
        val needsRoot = rootNeeds(prefs.useRoot, access, actions.openRoot)
        GlucoseNotificationRows(style, actions.setStyle, offOffered = true, textNeeds = needsRoot)
        ChipHideRow(prefs.chipHide, chip, android.liveUpdates, actions.openChipHide)
        TextShows(style, shows, drawn, prefs.rootColor, insulin, roomy, actions.setShows)
        val shown = android.shown && style != NotificationStyle.Off
        val needsNotification = greyedUnless(shown, stringResource(R.string.st_bar_needs_notification))
        NotificationIconPicker(
            style,
            prefs.icon,
            drawn,
            access.module.active,
            if (chip) Greyed(stringResource(R.string.st_bar_chip_icon)) else needsNotification,
            insulin,
            actions.setIcon,
        )
        TextRows(prefs, access, inText, needsRoot, actions)
        SettingsGroup(
            title = stringResource(R.string.st_statusbar_notification),
            greyed = greyedUnless(style != NotificationStyle.Off, stringResource(R.string.st_bar_chose_nothing)),
        ) {
            NavigationRow(
                stringResource(R.string.st_statusbar_glucose_notification),
                actions.openGlucoseChannel,
                summary =
                    stringResource(
                        if (inText && !android.shown) {
                            R.string.st_statusbar_glucose_notification_off
                        } else {
                            R.string.st_bar_in_android
                        },
                    ),
                icon = if (shown) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
                greyed =
                    when (style) {
                        NotificationStyle.Chip -> Greyed(stringResource(R.string.st_bar_always_chip))
                        NotificationStyle.Icon -> Greyed(stringResource(R.string.st_bar_always_icon))
                        else -> null
                    },
                opensGreyed = false,
                trailing = { OpensAndroid(greyed = !inText) },
            )
            SwitchRow(
                stringResource(R.string.st_statusbar_colorize),
                prefs.colorize,
                actions.setColorize,
                summary = stringResource(R.string.st_statusbar_colorize_on),
                icon = DsR.drawable.ds_ic_palette,
                greyed = if (chip) Greyed(stringResource(R.string.st_bar_android_draws)) else needsNotification,
            )
            SwitchRow(
                stringResource(R.string.st_statusbar_lock_screen),
                prefs.lockScreen,
                actions.setLockScreen,
                summary =
                    stringResource(
                        when {
                            prefs.lockScreen -> R.string.st_statusbar_lock_screen_on

                            // a watch gets each alert with its value: only Android can keep that off the lock screen
                            !prefs.alertsInside -> R.string.st_statusbar_lock_screen_off_alerts

                            else -> R.string.st_statusbar_lock_screen_off
                        },
                    ),
                icon = DsR.drawable.ds_ic_screen_lock_portrait,
                greyed = needsNotification,
            )
            // the same setting as Alerts › Separate alert notifications, worded for this page (a second place)
            SwitchRow(
                stringResource(R.string.st_statusbar_alerts),
                prefs.alertsInside,
                actions.setAlertsInside,
                summary = stringResource(if (prefs.alertsInside) R.string.st_statusbar_alerts_on else R.string.st_statusbar_alerts_off),
                icon = DsR.drawable.ds_ic_notifications_active,
                greyed = needsNotification,
            )
        }
    }
}

/** The one step the choice still needs: the notification on or off in Android, Live Updates, root or the module. */
@Composable
private fun Steps(
    style: NotificationStyle,
    android: AndroidNotification,
    access: SystemAccessState,
    busy: Boolean,
    problem: AccessProblem?,
    actions: NotificationPageActions,
) {
    when {
        style.needsNotification && !android.shown -> {
            StepRow(R.string.st_statusbar_turn_on, R.string.st_statusbar_turn_on_summary, actions.openGlucoseChannel)
        }

        style == NotificationStyle.Off && android.shown -> {
            StepRow(R.string.st_statusbar_turn_off, R.string.st_statusbar_turn_off_summary, actions.openGlucoseChannel)
        }

        style == NotificationStyle.Chip && !android.liveUpdates -> {
            SettingsGroup {
                NavigationRow(
                    stringResource(R.string.st_statusbar_allow_live_updates),
                    actions.allowLiveUpdates,
                    summary = stringResource(R.string.st_statusbar_allow_live_updates_summary),
                    icon = DsR.drawable.ds_ic_notification_settings,
                )
            }
        }

        style == NotificationStyle.Text -> {
            RootAccessCard(access, busy, problem, actions)
        }
    }
}

/**
 * *What the text shows* in the chip and the status bar text, each choice drawn as the one chosen above shows it (the chip's
 * icon first, whatever the order; the text where neither is chosen). The insulin needs a pump
 * that sends it ([insulin] says why not); first, the status bar text; beside the glucose in the chip, room at this text
 * size ([roomy]).
 */
@Composable
private fun TextShows(
    style: NotificationStyle,
    shows: BarText,
    scene: BarScene,
    colour: Boolean,
    insulin: Greyed?,
    roomy: Boolean,
    onChoose: (BarText) -> Unit,
) {
    val chip = style == NotificationStyle.Chip
    val inText = style == NotificationStyle.Text
    // no value now, no chip: the example's
    val inChip = if (scene.chip(shows) == null) BarScene.example(scene.config, pump = true) else scene
    SettingsGroup(
        Modifier.selectableGroup(),
        title = stringResource(R.string.st_bar_text_group),
        greyed = greyedUnless(chip || inText, stringResource(R.string.st_bar_needs_words)),
    ) {
        for (option in BarText.entries) {
            val (title, summary) =
                when (option) {
                    BarText.GLUCOSE -> R.string.st_bar_glucose to R.string.st_bar_glucose_summary
                    BarText.WITH_INSULIN -> R.string.st_bar_with_insulin to R.string.st_bar_with_insulin_summary
                    BarText.INSULIN_FIRST -> R.string.st_bar_insulin_first to R.string.st_bar_insulin_first_summary
                }
            RadioRow(
                stringResource(title),
                option == shows,
                { onChoose(option) },
                summary = stringResource(summary),
                greyed =
                    when {
                        !option.insulin -> null
                        insulin != null -> insulin
                        !chip -> null
                        option == BarText.INSULIN_FIRST -> Greyed(stringResource(R.string.st_bar_chip_first))
                        else -> greyedUnless(roomy, stringResource(R.string.st_bar_no_room))
                    },
                trailing = {
                    AsDrawn {
                        if (chip) ChipPicture(inChip, option) else BarTextPicture(scene, option, colour)
                    }
                },
            )
        }
    }
}

/** A picture beside a choice: its text doesn't follow the text size, which the choice's own words need the room for. */
@Composable
private fun AsDrawn(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f), content = content)

/** Whether active insulin fits beside the glucose in the chip at this phone's text size, at its widest ([ChipRoom]). */
@Composable
private fun chipHasRoom(config: GraphConfig): Boolean {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration, config.unit) {
        ChipRoom.fit(context, listOf(BarParts.chipWidest(config.unit, BarInsulin(0.0)))) != null
    }
}

/** The status bar text's own rows: its place (a page) and its colour. */
@Composable
private fun TextRows(
    prefs: NotificationPagePrefs,
    access: SystemAccessState,
    inText: Boolean,
    needsRoot: Greyed?,
    actions: NotificationPageActions,
) {
    val module = access.module.active
    val placement = stringResource(placementLabel(prefs.position))
    val waits = inText && access.granted && !module && HookPosition.needsModule(prefs.position)
    SettingsGroup(
        title = stringResource(DsR.string.ds_notif_style_root),
        greyed =
            needsRoot
                ?: greyedUnless(inText, stringResource(R.string.st_bar_choose_text))
                ?: greyedUnless(access.granted, stringResource(R.string.st_needs_root)),
    ) {
        NavigationRow(
            stringResource(R.string.st_root_placement),
            actions.openPlacement,
            summary =
                when {
                    !waits -> placement
                    HookPosition.isSystemIcons(prefs.position) -> stringResource(R.string.st_root_needs_module_icons, placement)
                    else -> stringResource(R.string.st_root_needs_module, placement)
                },
            icon = DsR.drawable.ds_ic_status_bar_notification,
            // its page would say the same: the tap goes to Root
            opensGreyed = needsRoot == null,
        )
        SwitchRow(
            stringResource(R.string.st_root_colour),
            prefs.rootColor,
            actions.setRootColor,
            summary = stringResource(R.string.st_root_colour_summary),
            greyed = greyedUnless(module, stringResource(R.string.st_root_module_needed)),
            icon = DsR.drawable.ds_ic_dia_range,
        )
    }
}

/** The row opens one of Android's own pages. */
@Composable
internal fun OpensAndroid(greyed: Boolean) =
    Icon(
        painterResource(DsR.drawable.ds_ic_open_in_new),
        null,
        Modifier.padding(end = 16.dp).size(20.dp).alpha(if (greyed) 0.38f else 1f),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )

/** A step in Android's settings the choice still needs (opens the glucose notification's page there). */
@Composable
private fun StepRow(
    title: Int,
    summary: Int,
    onClick: () -> Unit,
) {
    SettingsGroup {
        NavigationRow(stringResource(title), onClick, summary = stringResource(summary), icon = DsR.drawable.ds_ic_open_in_new)
    }
}
