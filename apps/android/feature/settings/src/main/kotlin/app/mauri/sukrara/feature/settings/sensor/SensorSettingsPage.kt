// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensor

import android.content.Intent
import android.content.res.Resources
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.mauri.sukrara.core.model.Clock
import app.mauri.sukrara.core.model.Durations
import app.mauri.sukrara.core.model.OtherReader
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SensorAction
import app.mauri.sukrara.core.model.SensorLook
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.designsystem.dialog.ConfirmDialog
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.field.SukraraTextField
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.looks.drawable
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.DangerRow
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyable
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SplitSwitchRow
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.WORN_STATE
import app.mauri.sukrara.designsystem.rows.WornCard
import app.mauri.sukrara.designsystem.rows.WornState
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.showUndo
import app.mauri.sukrara.designsystem.source.titleRes
import app.mauri.sukrara.feature.settings.BlockedTapsKind
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SchemaPrefs
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.StateStrip
import app.mauri.sukrara.feature.settings.TapsBlockedCard
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.CardWords
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.mauri.sukrara.core.designsystem.R as DsR

/** Where the page's buttons lead: the sensor feature's new-sensor flow and the LibreView account screen. */
class SensorSettingsActions(
    val pairNewSensor: () -> Unit = {},
    /** The LibreView account screen: the sign-in, or who is signed in with *Sign out*. */
    val signIn: () -> Unit = {},
    val setSource: (SourceChoice) -> Unit = {},
    val setOpenOnScan: (Boolean) -> Unit = {},
    val forget: () -> Unit = {},
    val allowTaps: () -> Unit = {},
    val resume: () -> Unit = {},
    val setJugglucoSecret: (String) -> Unit = {},
    /** Settings › Sensor end (docs/35 §7: its own start page row stays, and Sensor links to it). */
    val openSensorEnd: () -> Unit = {},
    /** Settings › Source: where the glucose comes from (the sensor read here, or Juggluco) is chosen there. */
    val openSource: () -> Unit = {},
    /** The source's wear length (minutes). */
    val setWear: (Int) -> Unit = {},
    /** Your sensor's start set by hand; null removes it. */
    val setStart: (Instant?) -> Unit = {},
    /** *Move to the Libre app* (its page; *Continue moving*). */
    val moveToLibreApp: () -> Unit = {},
    /** *Keep it in Sukrara* (two apps on one sensor). */
    val keepHere: () -> Unit = {},
    /** *Choose sensor*: which one it is, for a source that doesn't say. */
    val chooseSensor: () -> Unit = {},
    /** *Use the other now*, of the two sensors Juggluco reads (its serial). */
    val useOther: (String) -> Unit = {},
)

/** Settings › Sensor with its ViewModel; the "ends in" time moves every minute. */
@Composable
fun SensorSettingsScreen(
    viewModel: SensorSettingsViewModel,
    clock: Clock,
    onPairNewSensor: () -> Unit,
    onSignIn: () -> Unit,
    onBack: () -> Unit,
    onSensorEnd: () -> Unit = {},
    onSource: () -> Unit = {},
    onMoveToLibreApp: () -> Unit = {},
    onKeepHere: () -> Unit = {},
    onChooseSensor: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // back from Android's app page (where NFC taps are allowed again): read it again
    LifecycleResumeEffect(viewModel) {
        viewModel.recheck()
        onPauseOrDispose {}
    }
    val now by produceState(clock.now()) {
        while (true) {
            // as each minute begins: it can be picked for the start at once, not "in the future"
            delay(60_000 - value.toEpochMilli().mod(60_000L))
            value = clock.now()
        }
    }
    SensorSettingsContent(
        state,
        now,
        clock.zone,
        SensorSettingsActions(
            onPairNewSensor,
            onSignIn,
            viewModel::setSource,
            viewModel::setOpenOnScan,
            viewModel::forget,
            viewModel::allowTaps,
            viewModel::resume,
            viewModel::setJugglucoSecret,
            onSensorEnd,
            onSource,
            viewModel::setWear,
            viewModel::setStart,
            onMoveToLibreApp,
            onKeepHere,
            onChooseSensor,
            viewModel::useOther,
        ),
        onBack,
    )
}

/**
 * The sensor on top ([WornGroup]: its drawing, the time left, its name, its end, *Pair new sensor*), what needs the
 * person, its other facts, the reading source (with a plain confirmation of what changes) and the LibreView account (who
 * is signed in and the receiver ID; the row opens the one account screen). Every problem state shows its way out.
 */
@Composable
fun SensorSettingsContent(
    state: SensorSettingsState?,
    now: Instant,
    zone: ZoneId,
    actions: SensorSettingsActions,
    onBack: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val deleted = stringResource(R.string.st_sensor_start_deleted)
    val undo = stringResource(DsR.string.ds_undo)
    SettingsPage(stringResource(R.string.st_sensor), onBack, snackbar = snackbar) {
        if (state == null) return@SettingsPage
        var confirming by rememberSaveable { mutableStateOf<SourceChoice?>(null) }
        var editingSecret by rememberSaveable { mutableStateOf(false) }
        var changingTo by rememberSaveable { mutableStateOf<String?>(null) }
        var editingStart by rememberSaveable { mutableStateOf(false) }
        var editingWear by rememberSaveable { mutableStateOf(false) }
        val life = state.life
        val rows: @Composable ColumnScope.() -> Unit = {
            SensorRows(state, zone, actions, editStart = { editingStart = true }, editWear = { editingWear = true })
        }
        // one group with its facts, or what needs the person right under the sensor
        val notices = hasNotices(state)
        SettingsGroup {
            WornRow(state, now, zone, actions)
            if (!notices) rows()
        }
        if (state.pump) {
            // the pump reads the sensor: a new one is started on the pump (an Instinct is a Libre 3 Plus inside: a
            // takeover would cut SmartGuard's CGM, docs/49)
            StateStrip(DsR.drawable.ds_ic_dia_pump, stringResource(R.string.st_sensor_pump), emptyList())
        }
        if (state.online) {
            OnlineNotice(state) { editingStart = true }
        } else {
            StateNotice(state, actions, editSecret = { editingSecret = true }, useOther = { changingTo = it }) {
                confirming = SourceChoice.Juggluco
            }
        }
        // Android blocks the sensor taps while *Open Sukrara when you scan a sensor* is on: the pens page's card
        if (state.source == SourceChoice.Libre3Direct && state.openOnScan?.let { it.on && it.blocked } == true) {
            TapsBlockedCard(BlockedTapsKind.Sensor, actions.allowTaps)
        }
        if (notices) SettingsGroup(content = rows)
        // when it ends: its reminders and countdowns, with a page of their own; also before a sensor is paired
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.st_sensorend_title),
                actions.openSensorEnd,
                summary = stringResource(R.string.st_overview_sensorend),
                icon = Section.SensorEnd.icon,
            )
        }
        // a Nightscout site, a Dexcom's app or Dexcom Share: no sensor is paired or started on this phone, no LibreView
        // account is needed
        val apart = state.spec?.kind in listOf(SourceKind.Nightscout, SourceKind.DexcomApp, SourceKind.DexcomShare)
        ThisPhoneGroup(state, actions, read = state.source == SourceChoice.Libre3Direct && !apart && !state.pump)
        // nor for a pump's sensor (never sent to LibreView, docs/51 D10)
        AccountGroup(
            state.account,
            actions,
            greyedUnless(!apart && !state.pump, stringResource(R.string.st_sensor_needs_libre)),
        )
        if (life != null && editingStart && life.canSetStart) {
            val set = remember { life.start.takeIf { life.manual } }
            SensorStartSheet(
                state.worn,
                current = set,
                wearMin = life.wearMin,
                now = now,
                zone = zone,
                onClose = { editingStart = false },
                onDelete =
                    set?.let {
                        {
                            actions.setStart(null)
                            scope.launch { if (snackbar.showUndo(deleted, undo)) actions.setStart(it) }
                        }
                    },
            ) { actions.setStart(it) }
        }
        if (life != null && editingWear) {
            val spec = SchemaPrefs.spec(life.wearSetting)
            val only =
                when (life.wearSetting) {
                    "source.dexcomWear" -> SensorLook.DexcomG7
                    "source.libreLinkUpWear" -> SensorLook.Libre3
                    else -> null
                }
            val res = LocalContext.current.resources
            NumberDialog(
                stringResource(R.string.st_sensor_lasts_title),
                NumberInput(spec),
                life.wearMin.toDouble(),
                { days(res, it) },
                { editingWear = false },
                sub = { wearHint(res, it, only) },
                live = { res.getString(R.string.st_sensor_lasts_live, days(res, it)) },
            ) { actions.setWear(it.toInt()) }
        }
        changingTo?.let { other ->
            ConfirmDialog(
                title = stringResource(R.string.st_sensor_two_change_title, other),
                text = stringResource(R.string.st_sensor_two_change_text),
                confirm = stringResource(R.string.st_sensor_two_change_confirm),
                onClose = { changingTo = null },
                onConfirm = { actions.useOther(other) },
            )
        }
        if (editingSecret) {
            JugglucoSecretDialog(
                isSet = state.jugglucoSecret == true,
                onSave = actions.setJugglucoSecret,
                onClose = { editingSecret = false },
            )
        }
        // what the source doesn't say, said once
        if (life != null) {
            val silent = if (state.worn.canChoose) R.string.st_sensor_which_footer else R.string.st_sensor_life_footer
            state.spec?.let { FooterText(stringResource(silent, serviceName(it.kind))) }
        }
        if (!apart && !state.pump) FooterText(stringResource(R.string.st_sensor_footer))
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_source_title),
                    stringResource(R.string.st_sensor_see_source),
                    Section.Source,
                    actions.openSource,
                ),
            ),
        )
        confirming?.let { target ->
            val toJuggluco = target == SourceChoice.Juggluco
            ConfirmDialog(
                title = stringResource(if (toJuggluco) R.string.st_sensor_to_juggluco_title else R.string.st_sensor_to_direct_title),
                text = stringResource(if (toJuggluco) R.string.st_sensor_to_juggluco_text else R.string.st_sensor_to_direct_text),
                confirm = stringResource(if (toJuggluco) R.string.st_sensor_to_juggluco_confirm else R.string.st_sensor_to_direct_confirm),
                onClose = { confirming = null },
                onConfirm = { actions.setSource(target) },
            )
        }
    }
}

/**
 * Whether something stands between the sensor and its facts: [OnlineNotice], [StateNotice], the pump's word or the
 * blocked taps (only for the group's shape: those decide what shows).
 */
private fun hasNotices(state: SensorSettingsState): Boolean {
    val life = state.life
    if (state.pump) return true
    if (state.source == SourceChoice.Libre3Direct && state.openOnScan?.let { it.on && it.blocked } == true) return true
    if (state.online) {
        val pastEnd = state.state is SensorState.PastEnd
        return life != null && (state.state == SensorState.Ended || ((life.start == null || pastEnd) && life.canSetStart))
    }
    if (state.stopped || state.moveBack?.let { it.midway || !it.viaLlu } == true) return true
    if (state.link == SourceLink.JugglucoRefused || state.link == SourceLink.JugglucoUnreachable || state.two != null) return true
    return when (state.state) {
        SensorState.None, SensorState.Ended -> false
        SensorState.CoreMissing -> state.source == SourceChoice.Libre3Direct
        is SensorState.ActionNeeded, SensorState.BluetoothOff -> true
        else -> state.link == SourceLink.NoValueSensorError || (state.link == SourceLink.Searching && (state.family?.skippedOld ?: 0) > 0)
    }
}

/** It warms up or sends readings, past its end too. */
private fun SensorState.runs(): Boolean = this is SensorState.Active || this is SensorState.WarmingUp || this is SensorState.PastEnd

/** Sukrara reads the sensor itself and has none. */
private fun noSensor(state: SensorSettingsState): Boolean =
    state.state == SensorState.None && !state.online && state.worn.name == null && state.source == SourceChoice.Libre3Direct

/**
 * The sensor the page is about (#315): its drawing (the plain one when nobody says which) and its name, the time left or its
 * state, when it ends, and *Pair new sensor* where Sukrara reads it itself.
 */
@Composable
internal fun WornRow(
    state: SensorSettingsState,
    at: Instant,
    zone: ZoneId,
    actions: SensorSettingsActions,
) {
    val none = noSensor(state)
    val theirs = state.spec?.person == Person.Theirs
    val name = if (none) null else state.worn.name ?: stringResource(if (theirs) R.string.st_sensor_theirs else R.string.st_sensor_yours)
    val end = state.life?.end ?: state.sensor?.endsAt
    // only a running sensor has time left: an ended one (also ended early) has none
    val running = !state.stopped && state.state.runs()
    val left = end?.takeIf { running }?.let { Duration.between(at, it).toMinutes() }?.takeIf { it > 0 }
    val pastEnd = (state.state as? SensorState.PastEnd)?.endedAt?.takeIf { running }
    val res = LocalContext.current.resources
    val ended = Color(GraphPalette.of(MaterialTheme.colorScheme.surface.luminance() < 0.5f).veryLow)

    // the time left with the icon of the card's own (Graph › Time left), in its colour
    fun timeLeft(
        text: String,
        color: Color? = null,
    ) = WornState(
        text,
        color,
    ) { Icon(painterResource(DsR.drawable.ds_ic_dia_sensor_left), contentDescription = null, Modifier.size(WORN_STATE)) }
    val now =
        when {
            none -> {
                null
            }

            state.stopped -> {
                WornState(stringResource(R.string.st_sensor_status_stopped))
            }

            state.state == SensorState.Ended -> {
                timeLeft(stringResource(R.string.st_sensor_ended_title), ended)
            }

            state.state is SensorState.WarmingUp -> {
                timeLeft(stringResource(R.string.st_sensor_warming_title))
            }

            pastEnd != null -> {
                timeLeft(pastEndText(res, Duration.between(pastEnd, at).toMinutes()), ended)
            }

            left == null -> {
                null
            }

            left >= MIN_PER_DAY -> {
                (left / MIN_PER_DAY).toInt().let {
                    timeLeft(
                        pluralStringResource(R.plurals.st_sensor_days_left, it, it),
                    )
                }
            }

            else -> {
                timeLeft(stringResource(R.string.st_sensor_left, Durations.text(left, CardWords.of(res).durations)))
            }
        }
    WornCard(
        state.worn.look.drawable,
        name ?: stringResource(R.string.st_sensor_status_none),
        tag = stringResource(R.string.st_sensor_untested).takeIf { state.family?.untested == true },
        state = now,
        detail =
            pastEnd?.let { stringResource(R.string.st_sensor_worn_past_end, dayTime(it, zone)) }
                ?: end?.takeIf { running || state.state == SensorState.Ended }?.let {
                    stringResource(if (it > at) R.string.st_sensor_worn_ends else R.string.st_sensor_worn_ended, dayTime(it, zone))
                },
        action =
            (stringResource(R.string.st_sensor_pair_new) to actions.pairNewSensor)
                .takeIf { !state.online && state.spec?.stream != true && state.source == SourceChoice.Libre3Direct },
    )
}

/** "9 min past its end", "2 days past its end": [min] minutes since it, never "0 min". */
private fun pastEndText(
    res: Resources,
    min: Long,
): String =
    if (min >= MIN_PER_DAY) {
        (min / MIN_PER_DAY).toInt().let { res.getQuantityString(R.plurals.st_sensor_days_past_end, it, it) }
    } else {
        res.getString(R.string.st_sensor_past_end, Durations.text(min.coerceAtLeast(1), CardWords.of(res).durations))
    }

/** "Fri 25 Dec, 08:12". */
private fun dayTime(
    t: Instant,
    zone: ZoneId,
    locale: Locale = Locale.getDefault(),
): String =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale).format(t.atZone(zone)) +
        ", " + ClockText.time(t.epochSecond, zone = zone)

/** A state that needs the person: what's wrong and the button that fixes it ([useJuggluco] asks to switch first). */
@Composable
private fun StateNotice(
    state: SensorSettingsState,
    actions: SensorSettingsActions,
    editSecret: () -> Unit,
    useOther: (String) -> Unit,
    useJuggluco: () -> Unit,
) {
    val context = LocalContext.current
    val pair = stringResource(R.string.st_sensor_pair_new) to actions.pairNewSensor
    if (state.stopped) {
        StateStrip(
            DsR.drawable.ds_ic_pause_circle,
            stringResource(R.string.st_sensor_stopped_text),
            listOf(stringResource(R.string.st_sensor_resume) to actions.resume),
        )
        return
    }
    if (state.link == SourceLink.JugglucoRefused) {
        StateStrip(
            DsR.drawable.ds_ic_key,
            stringResource(R.string.st_sensor_juggluco_refused_text),
            listOf(stringResource(R.string.st_sensor_juggluco_secret_change) to editSecret),
        )
        return
    }
    if (state.link == SourceLink.JugglucoUnreachable) {
        val open = context.packageManager.getLaunchIntentForPackage(JUGGLUCO_PACKAGE)
        val openJuggluco = stringResource(R.string.st_sensor_open_juggluco) to { open?.let(context::startActivity) ?: Unit }
        StateStrip(
            DsR.drawable.ds_ic_link_off,
            stringResource(R.string.st_sensor_juggluco_unreachable_text),
            listOfNotNull(openJuggluco.takeIf { open != null }),
            warning = true,
        )
        return
    }
    state.two?.let { two ->
        StateStrip(
            DsR.drawable.ds_ic_dia_sensor,
            stringResource(R.string.st_sensor_two_text, two.counts, two.other),
            listOf(stringResource(R.string.st_sensor_two_other) to { useOther(two.other) }),
        )
        return
    }
    // the way back to the Libre app: left midway, or given back without LibreLinkUp
    state.moveBack?.takeIf { it.midway || !it.viaLlu }?.let { m ->
        val takeBack = stringResource(R.string.st_sensor_take_back) to actions.pairNewSensor
        if (m.midway) {
            StateStrip(
                DsR.drawable.ds_ic_logout,
                stringResource(R.string.st_sensor_moving_text),
                listOf(stringResource(R.string.st_sensor_continue_moving) to actions.moveToLibreApp, takeBack),
            )
        } else {
            StateStrip(DsR.drawable.ds_ic_logout, stringResource(R.string.st_sensor_gave_back_text), listOf(takeBack))
        }
        return
    }
    val skipped = state.family?.skippedOld ?: 0
    val running = state.state.runs()
    if (running && state.link == SourceLink.Searching && skipped > 0) {
        val text = pluralStringResource(R.plurals.st_sensor_skipped_old, skipped, skipped, state.family?.label.orEmpty())
        StateStrip(DsR.drawable.ds_ic_dia_sensor, text, listOf(pair))
        return
    }
    if (running && state.link == SourceLink.NoValueSensorError) {
        StateStrip(DsR.drawable.ds_ic_error, stringResource(R.string.st_sensor_status_no_value_error), listOf(pair), warning = true)
        return
    }
    when (val s = state.state) {
        // the sensor on top says it, with *Pair new sensor*
        SensorState.None, SensorState.Ended -> {
            Unit
        }

        is SensorState.ActionNeeded -> {
            when (s.action) {
                SensorAction.SignInLibreView -> {
                    StateStrip(
                        DsR.drawable.ds_ic_account_circle,
                        stringResource(R.string.st_sensor_sign_in_needed),
                        listOf(stringResource(R.string.st_sensor_sign_in) to actions.signIn),
                    )
                }

                SensorAction.GrantBluetooth -> {
                    StateStrip(
                        DsR.drawable.ds_ic_bluetooth,
                        stringResource(R.string.st_sensor_bluetooth_permission_text),
                        listOf(pair),
                        warning = true,
                    )
                }

                SensorAction.ScanSensor -> {
                    StateStrip(DsR.drawable.ds_ic_nfc, stringResource(R.string.st_sensor_scan_again_text), listOf(pair), warning = true)
                }

                SensorAction.TakeOver -> {
                    val c = state.conflict
                    val who =
                        stringResource(
                            when (c?.other) {
                                OtherReader.LibreApp -> R.string.st_sensor_two_apps_who_libre
                                OtherReader.Juggluco -> R.string.st_sensor_two_apps_who_juggluco
                                else -> R.string.st_sensor_two_apps_who_other
                            },
                        )
                    val other =
                        when (c?.other) {
                            OtherReader.LibreApp -> stringResource(R.string.st_sensor_two_apps_move) to actions.moveToLibreApp
                            OtherReader.Juggluco -> stringResource(R.string.st_sensor_two_apps_juggluco) to actions.openSource
                            else -> stringResource(R.string.st_sensor_two_apps_other) to actions.openSource
                        }
                    StateStrip(
                        DsR.drawable.ds_ic_mobile_off,
                        stringResource(
                            if (c?.refused == true) R.string.st_sensor_two_apps_refused_text else R.string.st_sensor_two_apps_text,
                            who,
                        ),
                        listOf(stringResource(R.string.st_sensor_two_apps_keep) to actions.keepHere, other),
                        warning = true,
                    )
                }

                SensorAction.PairAgain -> {
                    StateStrip(
                        DsR.drawable.ds_ic_dia_sensor,
                        stringResource(R.string.st_sensor_pair_again_text),
                        listOf(pair),
                        warning = true,
                    )
                }
            }
        }

        SensorState.BluetoothOff -> {
            StateStrip(
                DsR.drawable.ds_ic_bluetooth,
                stringResource(R.string.st_sensor_bluetooth_off_text),
                listOf(
                    stringResource(R.string.st_sensor_open_bluetooth) to
                        { context.openPage(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
                ),
            )
        }

        SensorState.CoreMissing -> {
            if (state.source == SourceChoice.Libre3Direct) {
                StateStrip(
                    DsR.drawable.ds_ic_warning,
                    stringResource(R.string.st_sensor_core_missing_text),
                    listOf(stringResource(R.string.st_sensor_to_juggluco_confirm) to useJuggluco),
                )
            }
        }

        is SensorState.WarmingUp, is SensorState.Active, is SensorState.PastEnd -> {
            Unit
        }
    }
}

/** Juggluco's package (its launcher opens it so the person can turn its web server on). */
private const val JUGGLUCO_PACKAGE = "tk.glucodata"

/**
 * An online source's sensor that needs the person: its start isn't known (*Set start*, where they may set it: a
 * Nightscout site without a *Sensor Start*), it is past its end (it may be a new one whose start nobody said), or it
 * ended (a new one's start, or where it's started: its app).
 */
@Composable
private fun OnlineNotice(
    state: SensorSettingsState,
    setStart: () -> Unit,
) {
    val life = state.life ?: return
    val name = state.spec?.let { serviceName(it.kind) }.orEmpty()
    val set = stringResource(R.string.st_sensor_start_set) to setStart
    when {
        state.state == SensorState.Ended && life.canSetStart -> {
            StateStrip(DsR.drawable.ds_ic_dia_sensor, stringResource(R.string.st_sensor_ended_manual), listOf(set))
        }

        state.state == SensorState.Ended -> {
            StateStrip(DsR.drawable.ds_ic_dia_sensor, stringResource(R.string.st_sensor_ended_elsewhere, name), emptyList())
        }

        state.state is SensorState.PastEnd && life.canSetStart -> {
            StateStrip(DsR.drawable.ds_ic_dia_sensor, stringResource(R.string.st_sensor_past_end_manual), listOf(set))
        }

        life.start == null && life.canSetStart -> {
            StateStrip(DsR.drawable.ds_ic_calendar_month, stringResource(R.string.st_sensor_start_unknown_text, name), listOf(set))
        }
    }
}

/**
 * The sensor's life where the source doesn't say all of it (docs/44 decision 10): *Started* (from the source, or set
 * by you; a row that opens the start's sheet where you may set it), *Lasts* (the source's wear length: THE number
 * input). When it ends is on top ([WornRow]).
 */
@Composable
private fun LifeRowsGroup(
    state: SensorSettingsState,
    life: LifeRows,
    zone: ZoneId,
    editStart: () -> Unit,
    editWear: () -> Unit,
) {
    val res = LocalContext.current.resources
    val name = state.spec?.let { serviceName(it.kind) }.orEmpty()
    val started =
        when {
            life.start == null -> stringResource(R.string.st_sensor_start_none)
            life.manual -> stringResource(R.string.st_sensor_start_by_you, ClockText.dateTime(life.start.epochSecond, zone = zone))
            else -> stringResource(R.string.st_sensor_start_from, ClockText.dateTime(life.start.epochSecond, zone = zone), name)
        }
    if (life.canSetStart) {
        NavigationRow(stringResource(R.string.st_sensor_started), editStart, summary = started, icon = DsR.drawable.ds_ic_calendar_month)
    } else {
        InfoRow(stringResource(R.string.st_sensor_started), summary = started, icon = DsR.drawable.ds_ic_calendar_month)
    }
    NavigationRow(
        stringResource(R.string.st_sensor_lasts),
        editWear,
        summary = days(res, life.wearMin.toDouble()),
        icon = DsR.drawable.ds_ic_timelapse,
    )
}

/** A wear length in days (minutes stored): *15 days*. */
internal fun days(
    res: android.content.res.Resources,
    minutes: Double,
): String = (minutes / MIN_PER_DAY).toInt().let { res.getQuantityString(R.plurals.st_sensor_days, it, it) }

/** Which sensors last that long, under an option: helps pick without knowing the number. */
internal fun wearHint(
    res: android.content.res.Resources,
    minutes: Double,
    only: SensorLook?,
): String? =
    when ((minutes / MIN_PER_DAY).toInt()) {
        10 -> {
            res.getString(R.string.st_sensor_lasts_10)
        }

        14 -> {
            res.getString(if (only == SensorLook.Libre3) R.string.st_sensor_lasts_14_libre else R.string.st_sensor_lasts_14)
        }

        15 -> {
            res.getString(
                when (only) {
                    SensorLook.Libre3 -> R.string.st_sensor_lasts_15_libre
                    SensorLook.DexcomG7 -> R.string.st_sensor_lasts_15_dexcom
                    else -> R.string.st_sensor_lasts_15
                },
            )
        }

        else -> {
            null
        }
    }

private const val MIN_PER_DAY = 1440L

/** The service a source's sensor life comes from, by its own name (not translated). */
private fun serviceName(kind: SourceKind): String =
    when (kind) {
        SourceKind.Nightscout -> "Nightscout"
        SourceKind.LibreLinkUp -> "LibreLinkUp"
        SourceKind.DexcomShare -> "Dexcom Share"
        SourceKind.PhoneApp -> "Juggluco"
        SourceKind.MiniMed -> "MiniMed Mobile"
        else -> "Sukrara"
    }

/** The sensor's facts under [WornRow]: which it is (when the person may say it), its source, its state, its life. */
@Composable
private fun SensorRows(
    state: SensorSettingsState,
    zone: ZoneId,
    actions: SensorSettingsActions,
    editStart: () -> Unit,
    editWear: () -> Unit,
) {
    if (state.worn.canChoose) {
        NavigationRow(
            stringResource(R.string.st_sensor_choose),
            actions.chooseSensor,
            summary = stringResource(R.string.st_sensor_choose_summary),
            icon = DsR.drawable.ds_ic_dia_sensor,
        )
    }
    // the active source, plainly: what Sukrara reads glucose from right now (Settings › Source changes it)
    NavigationRow(
        stringResource(R.string.st_sensor_reading_from),
        actions.openSource,
        summary =
            state.spec?.takeIf { state.online }?.let { stringResource(it.titleRes()) } ?: stringResource(
                if (state.source ==
                    SourceChoice.Juggluco
                ) {
                    R.string.st_sensor_reading_from_juggluco
                } else {
                    R.string.st_sensor_reading_from_direct
                },
            ),
        // Source's own icon, as everywhere
        icon = DsR.drawable.ds_ic_input,
    )
    // the line on top already says these
    val said =
        state.stopped || state.state == SensorState.Ended || noSensor(state) || (state.online && state.state is SensorState.PastEnd)
    if (!said) InfoRow(stringResource(R.string.st_sensor_status), summary = statusText(state, zone), icon = DsR.drawable.ds_ic_info)
    val life = state.life
    if (life != null) {
        LifeRowsGroup(state, life, zone, editStart, editWear)
    }
    state.sensor?.takeIf { life == null }?.let { sensor ->
        InfoRow(stringResource(R.string.st_sensor_serial), summary = sensor.serial, icon = DsR.drawable.ds_ic_edit_note)
        InfoRow(
            stringResource(R.string.st_sensor_started),
            summary = ClockText.dateTime(sensor.startedAt.epochSecond, zone = zone),
            icon = DsR.drawable.ds_ic_calendar_month,
        )
    }
    // the sensor read here has it on top; a Nightscout site's is started in its own app (its start: the Started row),
    // a pump's on the pump
    val readHere = !state.online && state.source == SourceChoice.Libre3Direct
    if (!readHere) {
        PairRow(
            state,
            actions,
            greyedUnless(!state.pump, stringResource(R.string.st_sensor_pump_reads))
                ?: greyedUnless(state.spec?.kind != SourceKind.Nightscout, stringResource(R.string.st_sensor_site_reads)),
        )
    }
    // the way back (#272): any day of the sensor's life. It is something to do, not a page: greyed, it doesn't open
    NavigationRow(
        stringResource(R.string.st_sensor_move),
        actions.moveToLibreApp,
        icon = DsR.drawable.ds_ic_logout,
        summary = stringResource(R.string.st_sensor_move_summary),
        greyed = greyedUnless(state.libre3, stringResource(R.string.st_sensor_needs_libre3)),
        opensGreyed = false,
    )
}

/** *Pair new sensor*, greyed where another device starts it (LibreLinkUp: the takeover, from the Libre app to Sukrara). */
@Composable
private fun PairRow(
    state: SensorSettingsState,
    actions: SensorSettingsActions,
    greyed: Greyed?,
) {
    NavigationRow(
        stringResource(R.string.st_sensor_pair_new),
        actions.pairNewSensor,
        icon = DsR.drawable.ds_ic_nfc,
        greyed = greyed,
        opensGreyed = false,
        summary =
            stringResource(
                if (state.source ==
                    SourceChoice.Juggluco
                ) {
                    R.string.st_sensor_pair_new_juggluco
                } else {
                    R.string.st_sensor_pair_new_summary
                },
            ),
    )
}

/**
 * What this phone does with the sensor: open Sukrara when a sensor is scanned (NFC; blocked by Android → a warning
 * row that opens Android's screen allowing the taps, its switch still turns it off) and *Forget this sensor* (asks
 * first). Not [read] here (another source): greyed whole.
 */
@Composable
private fun ThisPhoneGroup(
    state: SensorSettingsState,
    actions: SensorSettingsActions,
    read: Boolean,
) {
    SettingsGroup(
        title = stringResource(R.string.st_sensor_this_phone),
        greyed = greyedUnless(read, stringResource(R.string.st_sensor_needs_read)),
    ) {
        (state.openOnScan ?: OpenOnScan(on = false)).let {
            if (it.on && it.blocked) {
                // a warning row: the row opens Android's screen, the switch still turns it off
                SplitSwitchRow(
                    stringResource(R.string.st_sensor_open_on_scan),
                    true,
                    actions.setOpenOnScan,
                    actions.allowTaps,
                    summary = stringResource(R.string.st_sensor_open_on_scan_blocked),
                    icon = DsR.drawable.ds_ic_warning,
                    warning = true,
                )
            } else {
                SwitchRow(
                    stringResource(R.string.st_sensor_open_on_scan),
                    it.on,
                    actions.setOpenOnScan,
                    summary = stringResource(R.string.st_sensor_open_on_scan_summary),
                    icon = DsR.drawable.ds_ic_smartphone,
                    greyed = greyedUnless(state.openOnScan != null, stringResource(R.string.st_pens_needs_nfc)),
                )
            }
        }
        DangerRow(
            title = stringResource(R.string.st_sensor_forget),
            confirmTitle = stringResource(R.string.st_sensor_forget_title),
            confirmText = stringResource(R.string.st_sensor_forget_text),
            confirmAction = stringResource(R.string.st_sensor_forget_confirm),
            onConfirm = actions.forget,
            summary = stringResource(R.string.st_sensor_forget_summary),
            icon = DsR.drawable.ds_ic_link_off,
            greyed = greyedUnless(state.paired, stringResource(R.string.st_sensor_needs_paired)),
        )
    }
}

/** *Warming up · first reading at 19:45*, or the warm-up alone when the source doesn't say until when. */
@Composable
private fun warmingText(
    s: SensorState.WarmingUp,
    zone: ZoneId,
): String =
    s.readyAt?.let { stringResource(R.string.st_sensor_status_warming, ClockText.time(it.epochSecond, zone = zone)) }
        ?: stringResource(R.string.st_sensor_warming_title)

/** The sensor's state in words, for the Status row. */
@Composable
private fun statusText(
    state: SensorSettingsState,
    zone: ZoneId,
): String {
    if (state.stopped) return stringResource(R.string.st_sensor_status_stopped)
    if (state.online) {
        // the source's sensor (the hub's state): no link of this phone's own to speak of
        return when (val s = state.state) {
            // MiniMed says the warm-up, not its end
            is SensorState.WarmingUp if state.pump -> {
                stringResource(R.string.st_sensor_status_warming_pump)
            }

            is SensorState.WarmingUp -> {
                warmingText(s, zone)
            }

            SensorState.Ended -> {
                stringResource(R.string.st_sensor_status_ended)
            }

            is SensorState.Active -> {
                stringResource(
                    if (s.endsAt ==
                        null
                    ) {
                        R.string.st_sensor_status_unknown
                    } else {
                        R.string.st_sensor_status_running
                    },
                )
            }

            else -> {
                stringResource(R.string.st_sensor_status_unknown)
            }
        }
    }
    return when (val s = state.state) {
        SensorState.None -> {
            stringResource(
                if (state.source ==
                    SourceChoice.Juggluco
                ) {
                    R.string.st_sensor_status_waiting_juggluco
                } else {
                    R.string.st_sensor_status_none
                },
            )
        }

        is SensorState.WarmingUp -> {
            warmingText(s, zone)
        }

        is SensorState.Active, is SensorState.PastEnd -> {
            when (state.link) {
                SourceLink.JugglucoUnreachable -> {
                    stringResource(R.string.st_sensor_status_juggluco_unreachable)
                }

                SourceLink.JugglucoRefused -> {
                    stringResource(R.string.st_sensor_status_juggluco_refused)
                }

                SourceLink.Connecting -> {
                    stringResource(
                        if (state.source ==
                            SourceChoice.Juggluco
                        ) {
                            R.string.st_sensor_status_connecting_juggluco
                        } else {
                            R.string.st_sensor_status_connecting
                        },
                    )
                }

                SourceLink.Searching -> {
                    stringResource(R.string.st_sensor_status_searching)
                }

                SourceLink.NoValueCalibration -> {
                    stringResource(R.string.st_sensor_status_no_value_calibration)
                }

                SourceLink.NoValueTemporary -> {
                    stringResource(R.string.st_sensor_status_no_value_temporary)
                }

                SourceLink.NoValueSensorError -> {
                    stringResource(R.string.st_sensor_status_no_value_error)
                }

                SourceLink.NoValueMissing -> {
                    stringResource(R.string.st_sensor_status_no_value_missing)
                }

                SourceLink.Receiving -> {
                    stringResource(
                        if (state.source ==
                            SourceChoice.Juggluco
                        ) {
                            R.string.st_sensor_status_juggluco
                        } else {
                            R.string.st_sensor_status_active
                        },
                    )
                }
            }
        }

        SensorState.Ended -> {
            stringResource(R.string.st_sensor_status_ended)
        }

        SensorState.CoreMissing -> {
            stringResource(R.string.st_sensor_status_core_missing)
        }

        SensorState.BluetoothOff -> {
            stringResource(R.string.st_sensor_status_bluetooth_off)
        }

        is SensorState.ActionNeeded -> {
            stringResource(
                when (s.action) {
                    SensorAction.ScanSensor -> R.string.st_sensor_status_scan_again
                    SensorAction.TakeOver -> R.string.st_sensor_status_taken_over
                    SensorAction.PairAgain -> R.string.st_sensor_status_pair_again
                    SensorAction.SignInLibreView -> R.string.st_sensor_status_sign_in
                    SensorAction.GrantBluetooth -> R.string.st_sensor_status_permission
                },
            )
        }
    }
}

/** Juggluco's web-server API secret: *Set* / *Not set* (never shown), the row opens [JugglucoSecretDialog] (Settings › Source). */
@Composable
internal fun JugglucoGroup(
    isSet: Boolean,
    onEdit: () -> Unit,
) {
    SettingsGroup(title = stringResource(R.string.st_sensor_juggluco)) {
        NavigationRow(
            stringResource(R.string.st_sensor_juggluco_secret),
            onEdit,
            icon = DsR.drawable.ds_ic_key,
            summary = stringResource(if (isSet) R.string.st_sensor_juggluco_secret_set else R.string.st_sensor_juggluco_secret_none),
        )
    }
    FooterText(stringResource(R.string.st_sensor_juggluco_secret_footer))
}

/**
 * Types Juggluco's API secret (hidden; never kept in saved state, a rotation asks again): *Save* (blank = none),
 * *Remove* while one is saved, *Cancel* changes nothing.
 */
@Composable
internal fun JugglucoSecretDialog(
    isSet: Boolean,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.st_sensor_juggluco_secret)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.st_sensor_juggluco_secret_dialog_text))
                SukraraTextField(
                    typed,
                    { typed = it },
                    label = { Text(stringResource(R.string.st_sensor_juggluco_secret)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Greyable(greyedUnless(typed.isNotBlank(), stringResource(R.string.st_needs_secret))) { usable ->
                TextButton(
                    onClick = {
                        onSave(typed)
                        onClose()
                    },
                    enabled = usable,
                ) { Text(stringResource(R.string.st_sensor_juggluco_secret_save)) }
            }
        },
        dismissButton = {
            Row {
                if (isSet) {
                    TextButton(onClick = {
                        onSave("")
                        onClose()
                    }) { Text(stringResource(R.string.st_sensor_juggluco_secret_remove)) }
                }
                TextButton(onClick = onClose) { Text(stringResource(R.string.st_cancel)) }
            }
        },
    )
}

@Composable
private fun AccountGroup(
    account: LibreViewSummary?,
    actions: SensorSettingsActions,
    greyed: Greyed?,
) {
    SettingsGroup(title = stringResource(R.string.st_sensor_libreview), greyed = greyed) {
        if (account == null) {
            NavigationRow(
                stringResource(R.string.st_sensor_sign_in),
                actions.signIn,
                summary = stringResource(R.string.st_sensor_signed_out_text),
                leading = { ServiceIcon(Service.LibreView) },
                opensGreyed = false,
            )
        } else {
            // THE account screen (shared with the LibreView upload): who is signed in, *Sign out*, or the sign-in again
            NavigationRow(
                stringResource(if (account.signInAgain) R.string.st_sensor_sign_in_again else R.string.st_sensor_signed_in_as),
                actions.signIn,
                summary = account.email.ifEmpty { null },
                leading = { ServiceIcon(Service.LibreView) },
                opensGreyed = false,
            )
            account.receiverId?.let {
                InfoRow(
                    stringResource(R.string.st_sensor_receiver_id),
                    summary = it.toString(),
                    icon = DsR.drawable.ds_ic_receipt_long,
                    description = stringResource(R.string.st_sensor_receiver_what),
                )
            }
        }
    }
}
