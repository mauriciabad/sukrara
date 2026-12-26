// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.Setting
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.banner.BannerSlot
import app.mauri.sukrara.designsystem.banner.NoticeAction
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeDefaults
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.banner.updateBanner
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.ActionButtonsRow
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.GreyedBelow
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.MainSwitchRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.RowButton
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.UsableAnyway
import app.mauri.sukrara.designsystem.rows.greyedBySwitch
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.onOffText
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.garmin.NotLoggedActions
import app.mauri.sukrara.integrations.garmin.NotLoggedGroup
import app.mauri.sukrara.integrations.garmin.NotLoggedList
import app.mauri.sukrara.integrations.garmin.UpdateSide
import app.mauri.sukrara.integrations.garmin.WatchEntries
import app.mauri.sukrara.integrations.garmin.WatchSettingsStore
import app.mauri.sukrara.integrations.garmin.problemThen
import app.mauri.sukrara.integrations.garmin.ticking
import app.mauri.sukrara.integrations.ui.since
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

class PebbleViewModel(
    private val link: PebbleLink,
    private val plugin: PebblePlugin,
    private val settings: SettingsRepository,
    context: Context,
    private val io: CoroutineDispatcher,
    watches: WatchSettingsStore? = null,
    entries: WatchEntries = WatchEntries.None,
) : ViewModel() {
    private val app = context.applicationContext
    private val readers = MutableStateFlow<Set<PebblePhoneApp>?>(null)
    val late = NotLoggedList(viewModelScope, watches, entries)
    val ui: StateFlow<PebbleUi> =
        combine(link.state, plugin.state, readers, settings.flow(SurfaceSettings.SeparateAlerts), late.ui) { l, p, r, s, n ->
            PebbleUi(l, p, r, s, late = n)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PebbleUi(link.state.value, plugin.state.value))

    /** An app installed, or its *notification access* changed, outside Sukrara meanwhile. */
    fun look() {
        viewModelScope.launch {
            withContext(io) {
                link.look()
                readers.value = PebblePhoneApp.entries.filterTo(mutableSetOf()) { OtherWatches.reads(app, it.pkg) }
            }
        }
    }

    fun set(
        setting: Setting<Boolean>,
        on: Boolean,
    ) {
        viewModelScope.launch { settings.set(setting, on) }
    }

    fun choose(app: PebblePhoneApp) {
        viewModelScope.launch { settings.set(PebbleSettings.PhoneApp, app.key) }
    }

    fun answer(
        key: String,
        allow: Boolean,
    ) {
        viewModelScope.launch { plugin.answer(key, allow) }
    }

    fun disconnect() {
        viewModelScope.launch { plugin.disconnect() }
    }
}

class PebbleActions(
    val set: (Setting<Boolean>, Boolean) -> Unit = { _, _ -> },
    val choose: (PebblePhoneApp) -> Unit = {},
    /** The Pebble app; with a UUID, that watch app's page in it (its permissions, its settings). */
    val open: (PebblePhoneApp, String?) -> Unit = { _, _ -> },
    /** Where the Pebble app is published. */
    val get: (PebblePhoneApp) -> Unit = {},
    /** Sukrara's page with its watch faces, its watch app and the plugin. */
    val getOurs: () -> Unit = {},
    /** Android's *Notification access*. */
    val openAccess: () -> Unit = {},
    /** Settings › Alerts, at *Separate alert notifications*. */
    val openAlerts: () -> Unit = {},
    val answer: (key: String, allow: Boolean) -> Unit = { _, _ -> },
    val disconnect: () -> Unit = {},
    /** Sukrara's own update on this phone. */
    val updateSukrara: () -> Unit = {},
    /** *Not logged from your watch*. */
    val late: NotLoggedActions = NotLoggedActions(),
)

/** The Pebble app's own name. */
val PebblePhoneApp.nameRes: Int
    @StringRes get() =
        when (this) {
            PebblePhoneApp.Pebble -> R.string.in_pebble_title
            PebblePhoneApp.Gravel -> R.string.in_pebble_gravel
        }

private val PebblePhoneApp.service: Service
    get() =
        when (this) {
            PebblePhoneApp.Pebble -> Service.Pebble
            PebblePhoneApp.Gravel -> Service.Gravel
        }

/** The app itself, or the page of the watch app [uuid] in it (`pebble://permission-requests/…`, read in its source), else the app. */
private fun Context.openPebble(
    app: PebblePhoneApp,
    uuid: String?,
) {
    val page = uuid?.let { Intent(Intent.ACTION_VIEW, Uri.parse("pebble://permission-requests/$it")).setPackage(app.pkg) }
    openPage(*listOfNotNull(page, packageManager.getLaunchIntentForPackage(app.pkg)).toTypedArray())
}

private fun Context.getPebble(app: PebblePhoneApp) =
    when (app) {
        PebblePhoneApp.Pebble -> {
            openPage(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${app.pkg}")),
                Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=${app.pkg}")),
            )
        }

        PebblePhoneApp.Gravel -> {
            openPage(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/${app.pkg}/")))
        }
    }

@Composable
fun PebblePage(
    viewModel: PebbleViewModel,
    now: () -> Instant,
    openAlerts: () -> Unit,
    updateSukrara: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val site = stringResource(R.string.in_pebble_site)
    LifecycleResumeEffect(viewModel) {
        viewModel.look()
        onPauseOrDispose {}
    }
    val actions =
        PebbleActions(
            viewModel::set,
            viewModel::choose,
            context::openPebble,
            { context.getPebble(it) },
            { context.openPage(Intent(Intent.ACTION_VIEW, Uri.parse(site))) },
            { context.openPage(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            openAlerts,
            viewModel::answer,
            viewModel::disconnect,
            updateSukrara,
            viewModel.late.actions,
        )
    PebbleContent(ui, ticking(now), actions, modifier)
    ui.plugin.asks?.let { key -> PebbleConnectDialog(PebblePlugin.number(key)) { allow -> actions.answer(key, allow) } }
}

/**
 * Settings › Share with apps › *Pebble*, built like the Garmin page: the main switch, with what to do first under it ([PebbleStatus])
 * and the Pebble app's button; *Not logged from your watch* while there is any, as on the Garmin page ([NotLoggedGroup]); what Pebble's own
 * app can't have yet, said once, whatever the switch; *Watches*; *Alerts*, greyed until
 * Sukrara has been opened on the watch, all that makes it vibrate more or closes what is open there off by itself; *Other watch
 * faces*, the plugin, which only Pebble's own app has. Without a Pebble app: where to get one. Nothing below the switch goes
 * while it is off.
 */
@Composable
fun PebbleContent(
    ui: PebbleUi,
    now: Instant,
    actions: PebbleActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val s = ui.link.settings
    val status = PebbleStatus.of(ui)
    val here = ui.here
    SettingsIntro(stringResource(R.string.in_pebble_intro))
    // goes once it has been tried on a real watch (docs/68)
    NoticeCard(
        stringResource(R.string.in_pebble_first),
        Modifier.padding(NoticeDefaults.PageMargins),
        title = stringResource(R.string.in_pebble_first_title),
        tone = NoticeTone.Note,
        icon = DsR.drawable.ds_ic_info,
    )
    val todo = todoText(status)
    MainSwitchRow(
        stringResource(R.string.in_pebble_switch),
        s.on,
        { actions.set(PebbleSettings.On, it) },
        // left on from before the app went, it can still be turned off
        greyed = greyedUnless(here != null || s.on, todo.orEmpty()),
        note = todo,
    )
    PebbleUpdate(status as? PebbleStatus.Outdated, here, ui.link.old, actions)
    NotLoggedGroup(ui.late, now, actions.late)
    if (s.on && here != null && status != PebbleStatus.Choose) {
        val name = stringResource(here.nameRes)
        ActionButtonsRow(
            listOf(
                RowButton(name, DsR.drawable.ds_ic_open_in_new, spoken = stringResource(R.string.in_pebble_open, name)) {
                    actions.open(here, (status as? PebbleStatus.NotAllowed)?.watchApp)
                },
            ),
        )
    }
    if (here == null) {
        GetGroup(actions)
    } else {
        SettingsGroup {
            OpenRow(
                stringResource(R.string.in_pebble_get_ours),
                actions.getOurs,
                summary = stringResource(R.string.in_pebble_get_ours_what),
            )
        }
    }
    if (ui.unchecked) {
        NoticeCard(
            stringResource(R.string.in_pebble_unchecked),
            Modifier.padding(NoticeDefaults.PageMargins),
            title = stringResource(R.string.in_pebble_unchecked_title),
            tone = NoticeTone.Note,
            icon = DsR.drawable.ds_ic_info,
        )
    }
    GreyedBelow(greyedBySwitch(s.on)) {
        if (ui.usable.size > 1) {
            SettingsGroup(Modifier.selectableGroup(), title = stringResource(R.string.in_pebble_choose_group)) {
                for (app in ui.usable) {
                    RadioRow(
                        stringResource(app.nameRes),
                        selected = ui.link.phoneApp == app,
                        onSelect = { actions.choose(app) },
                        leading = { ServiceIcon(app.service) },
                    )
                }
            }
        }
        if (ui.link.watches.isNotEmpty()) {
            SettingsGroup(title = stringResource(R.string.in_garmin_watches)) {
                for (w in ui.link.watches) {
                    val text = watchText(w, now)
                    // without a key nothing logged or muted there is taken: said where the watch is, with the way out
                    val keyless = ui.link.keyless
                    InfoRow(
                        w.title(),
                        summary = if (keyless) problemThen(stringResource(R.string.in_pebble_keyless), text) else text,
                        warning = keyless,
                    )
                }
            }
        }
        AlertRows(ui, actions)
        OtherFaces(ui, now, actions)
    }
    FooterText(stringResource(R.string.in_pebble_footer))
}

/** What the person has to do first, under the main switch; null = nothing, or another place of the page says it. */
@Composable
private fun todoText(status: PebbleStatus): String? =
    when (status) {
        PebbleStatus.Off -> stringResource(R.string.in_garmin_off_note)
        PebbleStatus.NotOpened -> stringResource(R.string.in_pebble_not_opened)
        is PebbleStatus.Foreign -> stringResource(R.string.in_pebble_foreign, stringResource(status.app.nameRes))
        is PebbleStatus.NotAllowed -> stringResource(R.string.in_pebble_not_allowed, stringResource(status.app.nameRes))
        PebbleStatus.Unchecked, is PebbleStatus.OtherFaces, is PebbleStatus.Works, is PebbleStatus.Outdated -> null
        else -> pebbleStatusText(status, Instant.EPOCH)
    }

/** THE VERSION RULE's notice, as the Garmin page's: which side to update, and the way there ([old]: the watch app's page in the Pebble app). */
@Composable
private fun PebbleUpdate(
    status: PebbleStatus.Outdated?,
    here: PebblePhoneApp?,
    old: String?,
    actions: PebbleActions,
) {
    val pebble = stringResource(R.string.in_pebble_title)
    val banner =
        status?.let {
            val watch = it.update == UpdateSide.Watch
            updateBanner(
                stringResource(if (watch) R.string.in_pebble_ours else R.string.in_pebble_sukrara),
                it.watch.ifBlank {
                    pebble
                },
                newer = !watch,
            ) {
                if (watch) here?.let { app -> actions.open(app, old) } else actions.updateSukrara()
            }
        }
    BannerSlot(banner)
}

/** The two phone apps a Pebble can be paired to, where each is published. */
@Composable
private fun GetGroup(actions: PebbleActions) =
    SettingsGroup(title = stringResource(R.string.in_pebble_get_group)) {
        OpenRow(
            stringResource(R.string.in_pebble_gravel),
            { actions.get(PebblePhoneApp.Gravel) },
            summary = stringResource(R.string.in_pebble_get_gravel),
            leading = { ServiceIcon(Service.Gravel) },
        )
        OpenRow(
            stringResource(R.string.in_pebble_title),
            { actions.get(PebblePhoneApp.Pebble) },
            summary = stringResource(R.string.in_pebble_get_pebble),
            leading = { ServiceIcon(Service.Pebble) },
        )
    }

/**
 * *Alerts*: with Gravel, how Sukrara gives them; with Pebble's own app they only come as notifications, by the setting of
 * Settings › Alerts, and what Sukrara's watch app could do stays there greyed.
 */
@Composable
private fun AlertRows(
    ui: PebbleUi,
    actions: PebbleActions,
) {
    val s = ui.link.settings
    val app = ui.here?.let { stringResource(it.nameRes) }.orEmpty()
    // both work whatever the main switch says: Android's own page, and a setting of all alerts
    UsableAnyway {
        if (ui.deaf) {
            NoticeCard(
                stringResource(if (ui.unchecked) R.string.in_pebble_access_none else R.string.in_pebble_access_open),
                Modifier.padding(NoticeDefaults.PageMargins),
                title = stringResource(R.string.in_pebble_access_title, app),
                tone = NoticeTone.Warning,
                action = NoticeAction(stringResource(R.string.in_pebble_access_allow), actions.openAccess),
            )
        }
        if (ui.unchecked) {
            SettingsGroup(title = stringResource(R.string.in_pebble_alerts_group)) {
                NavigationRow(
                    stringResource(R.string.in_pebble_separate),
                    actions.openAlerts,
                    summary =
                        when {
                            // on, and still nothing arrives: the notice above says why
                            ui.deaf -> onOffText(true)

                            ui.separateAlerts -> stringResource(R.string.in_pebble_separate_on)

                            else -> stringResource(R.string.in_pebble_separate_off)
                        },
                    icon = DsR.drawable.ds_ic_notification_add,
                )
            }
        }
    }
    val heard = ui.link.heard.isNotEmpty()
    val needs =
        greyedUnless(!ui.unchecked, stringResource(R.string.in_pebble_needs_gravel))
            ?: greyedUnless(heard || !ui.link.notAllowed, stringResource(R.string.in_pebble_needs_allowed, app))
            ?: greyedUnless(heard, stringResource(R.string.in_pebble_needs_open))
    val title = if (ui.unchecked) R.string.in_pebble_alerts_ours else R.string.in_pebble_alerts_group
    SettingsGroup(title = stringResource(title), greyed = needs) {
        SwitchRow(
            stringResource(R.string.in_pebble_alerts),
            s.alerts,
            { actions.set(PebbleSettings.Alerts, it) },
            summary = stringResource(R.string.in_pebble_alerts_summary),
            icon = DsR.drawable.ds_ic_notifications_active,
        )
        SwitchRow(
            stringResource(R.string.in_pebble_opens),
            s.opens,
            { actions.set(PebbleSettings.Opens, it) },
            summary = stringResource(R.string.in_pebble_opens_summary),
            icon = DsR.drawable.ds_ic_watch,
            greyed = greyedBySwitch(s.alerts),
        )
    }
    // the group above says why, or its first switch
    GreyedBelow(needs ?: greyedBySwitch(s.alerts)) {
        SettingsGroup(title = stringResource(R.string.in_pebble_ring_group)) {
            SwitchRow(
                stringResource(R.string.in_pebble_quiet),
                s.throughQuiet,
                { actions.set(PebbleSettings.ThroughQuiet, it) },
                summary = stringResource(R.string.in_pebble_quiet_summary),
                icon = DsR.drawable.ds_ic_bedtime,
            )
            SwitchRow(
                stringResource(R.string.in_pebble_repeats),
                s.repeats,
                { actions.set(PebbleSettings.Repeats, it) },
                summary = stringResource(R.string.in_pebble_repeats_summary),
                icon = DsR.drawable.ds_ic_vibration,
            )
            SwitchRow(
                stringResource(R.string.in_pebble_sound),
                s.sound,
                { actions.set(PebbleSettings.Sound, it) },
                summary = stringResource(R.string.in_pebble_sound_summary),
                icon = DsR.drawable.ds_ic_volume_up,
            )
        }
    }
}

/** The plugin, which other makers' faces read: connected from its own page in the Pebble app, ended here or there. */
@Composable
private fun OtherFaces(
    ui: PebbleUi,
    now: Instant,
    actions: PebbleActions,
) {
    val p = ui.plugin
    val able = p.connected || PebblePhoneApp.Pebble in ui.link.phoneApps
    SettingsGroup(
        title = stringResource(R.string.in_pebble_faces_group),
        greyed = greyedUnless(able, stringResource(R.string.in_pebble_needs_pebble)),
    ) {
        if (p.connected) {
            InfoRow(
                stringResource(R.string.in_pebble_plugin),
                summary =
                    when {
                        p.portBusy -> stringResource(R.string.in_pebble_plugin_port)
                        p.read != null -> stringResource(R.string.in_pebble_plugin_read, since(p.read, now))
                        else -> stringResource(R.string.in_garmin_connected)
                    },
                icon = DsR.drawable.ds_ic_watch_face,
            )
            UsableAnyway {
                DangerRow(
                    stringResource(R.string.in_pebble_disconnect),
                    stringResource(R.string.in_pebble_disconnect_title),
                    stringResource(R.string.in_pebble_disconnect_text),
                    stringResource(R.string.in_pebble_disconnect),
                    actions.disconnect,
                    icon = DsR.drawable.ds_ic_link_off,
                )
            }
        } else {
            OpenRow(
                stringResource(R.string.in_pebble_plugin),
                { actions.open(PebblePhoneApp.Pebble, PebbleApp.Plugin.id) },
                summary = stringResource(R.string.in_pebble_plugin_connect),
                icon = DsR.drawable.ds_ic_watch_face,
            )
        }
    }
}

@Composable
private fun PebbleWatch.title() = device.name.ifBlank { stringResource(R.string.in_pebble_title) }

/** "Connected · got your glucose at 14:35", with what stands in the way of the next one. */
@Composable
internal fun watchText(
    w: PebbleWatch,
    now: Instant,
): String =
    listOfNotNull(
        stringResource(R.string.in_garmin_connected),
        w.delivered?.let { stringResource(R.string.in_pebble_watch_got, since(it, now)) },
        when {
            w.open == null -> stringResource(R.string.in_pebble_watch_closed)
            w.last == PebbleSent.NoAnswer || w.last == PebbleSent.Refused -> stringResource(R.string.in_pebble_watch_failed)
            else -> null
        },
    ).joinToString(" · ")

/** The Pebble row's line on Share with apps. */
@Composable
fun pebbleStatusText(
    status: PebbleStatus,
    now: Instant,
): String {
    val pebble = stringResource(R.string.in_pebble_title)
    return when (status) {
        PebbleStatus.NoApp -> {
            stringResource(R.string.in_pebble_no_app)
        }

        is PebbleStatus.Foreign -> {
            stringResource(R.string.in_pebble_foreign_status, stringResource(status.app.nameRes))
        }

        PebbleStatus.Off -> {
            stringResource(R.string.in_garmin_off)
        }

        PebbleStatus.Unchecked -> {
            stringResource(R.string.in_pebble_unchecked_title)
        }

        is PebbleStatus.OtherFaces -> {
            status.read?.let { stringResource(R.string.in_pebble_faces_read, since(it, now)) }
                ?: stringResource(R.string.in_pebble_faces_connected)
        }

        PebbleStatus.Choose -> {
            stringResource(R.string.in_pebble_choose)
        }

        is PebbleStatus.NotAnswering -> {
            stringResource(R.string.in_pebble_not_answering, stringResource(status.app.nameRes))
        }

        PebbleStatus.Looking -> {
            stringResource(R.string.in_pebble_looking)
        }

        is PebbleStatus.NoWatch -> {
            stringResource(R.string.in_pebble_no_watch, stringResource(status.app.nameRes))
        }

        is PebbleStatus.NotAllowed -> {
            stringResource(R.string.in_pebble_not_allowed_status, stringResource(status.app.nameRes))
        }

        is PebbleStatus.Outdated -> {
            stringResource(
                if (status.update == UpdateSide.Watch) R.string.in_garmin_outdated else R.string.in_garmin_phone_outdated,
                stringResource(R.string.in_pebble_sukrara),
                status.watch.ifBlank { pebble },
            )
        }

        PebbleStatus.NotOpened -> {
            stringResource(R.string.in_pebble_not_opened_status)
        }

        is PebbleStatus.Works -> {
            val watch = status.watch.ifBlank { pebble }
            status.at?.let { stringResource(R.string.in_pebble_works, watch, since(it, now)) }
                ?: stringResource(R.string.in_pebble_connected, watch)
        }
    }
}

/**
 * The plugin's settings page asks for the glucose (docs/68 "A stranger's link"): [number] is made from the key it asks with, and
 * that page shows the same. *Not now* is the easy answer, Back and a tap outside too; a question nobody answers goes by itself.
 */
@Composable
fun PebbleConnectDialog(
    number: String,
    onAnswer: (allow: Boolean) -> Unit,
) = AlertDialog(
    onDismissRequest = { onAnswer(false) },
    title = { Text(stringResource(R.string.in_pebble_ask_title)) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.in_pebble_ask_text))
            Text(
                number,
                Modifier.align(Alignment.CenterHorizontally).semantics { contentDescription = number.toList().joinToString(" ") },
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.displaySmall,
                fontFamily = FontFamily.Monospace,
            )
            Text(stringResource(R.string.in_pebble_ask_else))
        }
    },
    confirmButton = { Button(onClick = { onAnswer(false) }) { Text(stringResource(DsR.string.ds_blocked_not_now)) } },
    dismissButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(R.string.in_pebble_ask_allow)) } },
)
