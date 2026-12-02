// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensorend

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.mauri.sukrara.core.data.settings.SurfaceSettings
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.storage.SettingsRepository
import app.mauri.sukrara.designsystem.dialog.DialogButtons
import app.mauri.sukrara.designsystem.dialog.DialogRadio
import app.mauri.sukrara.designsystem.dialog.NumberDialog
import app.mauri.sukrara.designsystem.dialog.NumberInput
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.SectionButton
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.ValueRow
import app.mauri.sukrara.feature.settings.AlertSettingsStore
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.SchemaPrefs
import app.mauri.sukrara.feature.settings.SeeAlso
import app.mauri.sukrara.feature.settings.SeeAlsoLink
import app.mauri.sukrara.feature.settings.SettingsPage
import app.mauri.sukrara.feature.settings.graph.SensorTimeRow
import app.mauri.sukrara.feature.settings.search.Section
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.graph.GraphPlace
import app.mauri.sukrara.graph.GraphSettings
import app.mauri.sukrara.settings.SettingsSpec
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.widget.dialog.SettingsDialog
import com.android.settingslib.spa.widget.ui.SettingsBody
import com.android.settingslib.spa.widget.ui.SettingsDialogItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Everything Settings › Sensor end shows. [sensor] = the wearer's sensor as the hub knows it; [config]'s night is THE
 * night (the night alerts' window, docs/35 §7); [sensorTime] = whether a card shows the sensor's time left
 * (`graph.sensorTime`, the app's) and [sensorPlace] the places with their own (the same row as Graph's, docs/38).
 */
data class SensorEndPrefs(
    val config: SensorEndConfig,
    val countdownHours: Int,
    val sensor: SensorState,
    val sensorTime: Boolean = true,
    val sensorPlace: Map<GraphPlace, Boolean> = emptyMap(),
)

class SensorEndViewModel(
    private val settings: SettingsRepository,
    sensor: Flow<SensorState>,
    private val alerts: AlertSettingsStore,
) : ViewModel() {
    private val sensorTime: Flow<Pair<Boolean, Map<GraphPlace, Boolean>>> =
        GraphSettings.config(settings).map { it.appSensorTime to it.sensorPlace }.distinctUntilChanged()

    val prefs: StateFlow<SensorEndPrefs?> =
        combine(
            SurfaceSettings.sensorEnd(settings),
            alerts.settings.map { it.night.fromMin to it.night.toMin },
            settings.flow(SurfaceSettings.CountdownHours),
            sensor,
            sensorTime,
        ) { c, night, h, s, time ->
            SensorEndPrefs(c.withNight(night.first, night.second), h.toInt(), s, time.first, time.second)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** THE night's start or end (the night alerts' `night.from` / `to`): one time range, edited here and in Night alerts. */
    fun setNight(
        from: Int? = null,
        to: Int? = null,
    ) {
        viewModelScope.launch {
            alerts.update { s -> s.copy(night = s.night.copy(fromMin = from ?: s.night.fromMin, toMin = to ?: s.night.toMin)) }
        }
    }

    /** The sensor's time left: the app's, every place follows it (the places are on its own page). */
    fun setSensorTime(on: Boolean) {
        viewModelScope.launch { settings.set(GraphSettings.SensorTime, on) }
    }

    /** Applies [transform] to the stored settings (never to a stale copy). */
    fun change(transform: (SensorEndConfig) -> SensorEndConfig) {
        viewModelScope.launch {
            val now = SurfaceSettings.sensorEnd(settings).first()
            SurfaceSettings.setSensorEnd(settings, transform(now).normalized())
        }
    }

    fun setCountdownHours(hours: Double) {
        viewModelScope.launch { settings.set(SurfaceSettings.CountdownHours, hours) }
    }
}

/** The page's actions. */
class SensorEndActions(
    val change: ((SensorEndConfig) -> SensorEndConfig) -> Unit = {},
    val setCountdownHours: (Double) -> Unit = {},
    /** THE night's start ([from]) or end ([to]): the night alerts' window. */
    val setNight: (from: Int?, to: Int?) -> Unit = { _, _ -> },
    val setSensorTime: (Boolean) -> Unit = {},
    /** The sensor time's page with its places (docs/38). */
    val openSensorPlaces: () -> Unit = {},
    /** *See also*: Settings › Sensor and Alerts › Night alerts. */
    val openSensor: () -> Unit = {},
    val openNight: () -> Unit = {},
)

/** "On the end day" / "1 day before". */
@Composable
fun reminderDays(d: Int): String =
    if (d == 0) stringResource(R.string.st_sensorend_end_day) else pluralStringResource(R.plurals.st_sensorend_days_before, d, d)

/** "3 hours before the end". */
@Composable
fun reminderHours(h: Int): String = pluralStringResource(R.plurals.st_sensorend_hours_before, h, h)

/** A reminder's row: "3 days before" · "09:00", or "3 hours before the end" · when it comes for this sensor. */
@Composable
private fun reminderRow(
    r: SensorReminder,
    end: Long?,
): Pair<String, String> =
    if (r.relative) {
        reminderHours(r.hoursBefore) to (end?.let { weekdayTime(r.at(it, ZoneId.systemDefault())) } ?: "")
    } else {
        reminderDays(r.daysBefore) to ClockText.minuteOfDay(r.minuteOfDay)
    }

/** "Sun 18:13": a moment within the coming days. */
internal fun weekdayTime(
    t: Long,
    locale: Locale = Locale.getDefault(),
    zone: ZoneId = ZoneId.systemDefault(),
): String =
    Instant
        .ofEpochSecond(t)
        .atZone(zone)
        .dayOfWeek
        .getDisplayName(TextStyle.SHORT, locale) + " " + ClockText.time(t, zone = zone)

/** The sensor's end as the page knows it (epoch s), or null. */
private fun SensorState.endS(): Long? = (this as? SensorState.Active)?.endsAt?.epochSecond

/**
 * Settings › Sensor end (the wearer): this sensor's end, the reminders (rows; a row opens its dialog with Remove,
 * *Add reminder* below the list up to six), first-unlock delivery, the night (evening reminder, bedtime, wake-up:
 * Android doesn't share its Bedtime schedule), the live countdowns (end countdown and its hours, warm-up), the
 * sensor's time left per place under *On the graph* (its home; Graph has the same row, where the page says it), *After
 * the end*, the sensor's end in the calendar ([calendar]: null = not offered) and *See also* Sensor and Night alerts.
 * The night is THE night (docs/35 §7): the same time
 * range as Night alerts, edited from either page. [countdownReadOnly] = a follower not in Custom: the countdown's hours
 * and the night are mirrored (*Settings from*), shown in use under [countdownNote] (why, and the way to change it).
 */
@Composable
fun SensorEndContent(
    prefs: SensorEndPrefs,
    now: Instant,
    actions: SensorEndActions,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    calendar: Pair<SensorCalendarState, SensorCalendarPort>? = null,
    countdownReadOnly: Boolean = false,
    countdownNote: @Composable () -> Unit = {},
) {
    val c = prefs.config
    // null = closed; -1 = a new reminder
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var choosingHours by rememberSaveable { mutableStateOf(false) }
    var choosingAgain by rememberSaveable { mutableStateOf(false) }
    // the night's time picker: true = bedtime, false = wake-up, null = closed
    var pickingNight by rememberSaveable { mutableStateOf<Boolean?>(null) }
    SettingsPage(stringResource(R.string.st_sensorend_title), onBack, modifier) {
        SettingsGroup {
            InfoRow(
                stringResource(R.string.st_sensorend_current),
                summary = currentSensor(prefs.sensor, now),
                icon = DsR.drawable.ds_ic_dia_sensor,
            )
        }
        SettingsGroup(title = stringResource(R.string.st_sensorend_reminders)) {
            // no icons: a list of reminders under its title (one icon on every row would tell nothing apart)
            if (c.reminders.isEmpty()) InfoRow(stringResource(R.string.st_sensorend_no_reminders))
            c.reminders.forEachIndexed { i, r ->
                val (title, value) = reminderRow(r, prefs.sensor.endS())
                ValueRow(title, value, { editing = i })
            }
        }
        // adding is a button under the list (SettingsLib's SectionButtonPreference), not a row of it
        if (c.reminders.size < SensorEndConfig.MAX_REMINDERS) {
            SectionButton(DsR.drawable.ds_ic_add, stringResource(R.string.st_sensorend_add), { editing = -1 })
        }
        SettingsGroup {
            SwitchRow(
                stringResource(R.string.st_sensorend_unlock),
                c.unlock,
                { v -> actions.change { it.copy(unlock = v) } },
                summary = stringResource(R.string.st_sensorend_unlock_summary),
                icon = DsR.drawable.ds_ic_lock_open,
            )
        }
        // the night and the countdown's hours are mirrored: why they can't be changed, and the way to change that
        if (countdownReadOnly) countdownNote()
        SettingsGroup(title = stringResource(R.string.st_sensorend_night)) {
            val evening = (c.nightStart - EVENING_BEFORE_MIN + SensorReminder.MINUTES_PER_DAY) % SensorReminder.MINUTES_PER_DAY
            SwitchRow(
                stringResource(R.string.st_sensorend_evening),
                c.evening,
                { v -> actions.change { it.copy(evening = v) } },
                summary = stringResource(R.string.st_sensorend_evening_summary, ClockText.minuteOfDay(evening)),
                icon = DsR.drawable.ds_ic_notifications,
            )
            ValueRow(
                stringResource(R.string.st_sensorend_bedtime),
                ClockText.minuteOfDay(c.nightStart),
                { pickingNight = true },
                enabled = c.evening || c.endedRepeatHours > 0,
                icon = DsR.drawable.ds_ic_bedtime,
                readOnly = countdownReadOnly,
            )
            ValueRow(
                stringResource(R.string.st_sensorend_wakeup),
                ClockText.minuteOfDay(c.nightEnd),
                { pickingNight = false },
                enabled = c.evening || c.endedRepeatHours > 0,
                icon = DsR.drawable.ds_ic_sunny,
                readOnly = countdownReadOnly,
            )
        }
        FooterText(stringResource(R.string.st_sensorend_night_footer))
        SettingsGroup(title = stringResource(R.string.st_sensorend_countdowns)) {
            SwitchRow(
                stringResource(R.string.st_sensorend_countdown),
                c.countdown,
                { v -> actions.change { it.copy(countdown = v) } },
                summary = stringResource(R.string.st_sensorend_countdown_summary),
                icon = DsR.drawable.ds_ic_timelapse,
            )
            ValueRow(
                stringResource(R.string.st_sensorend_countdown_hours),
                pluralStringResource(R.plurals.st_sensorend_hours_before, prefs.countdownHours, prefs.countdownHours),
                { choosingHours = true },
                enabled = c.countdown,
                icon = DsR.drawable.ds_ic_schedule,
                readOnly = countdownReadOnly,
            )

            SwitchRow(
                stringResource(R.string.st_sensorend_warmup),
                c.warmup,
                { v -> actions.change { it.copy(warmup = v) } },
                summary = stringResource(R.string.st_sensorend_warmup_summary),
                icon = DsR.drawable.ds_ic_timer,
            )
        }
        // the sensor's time left on the graph: its home is here, Graph shows the same row; here its group says where it
        // shows (on Graph the page does)
        SettingsGroup(title = stringResource(R.string.st_sensorend_on_graph)) {
            SensorTimeRow(prefs.sensorTime, prefs.sensorPlace, actions.setSensorTime, actions.openSensorPlaces)
        }
        SettingsGroup(title = stringResource(R.string.st_sensorend_after)) {
            ValueRow(
                stringResource(R.string.st_sensorend_again),
                againText(c.endedRepeatHours),
                { choosingAgain = true },
                icon = DsR.drawable.ds_ic_repeat,
            )
        }
        calendar?.let { (state, port) -> SensorCalendarGroup(state, port) }
        FooterText(stringResource(R.string.st_sensorend_footer))
        SeeAlso(
            listOf(
                SeeAlsoLink(
                    stringResource(R.string.st_sensor),
                    stringResource(R.string.st_sensor_summary),
                    Section.Sensor,
                    actions.openSensor,
                ),
                SeeAlsoLink(stringResource(R.string.st_night_title), null, Section.Alerts, actions.openNight),
            ),
        )
    }
    editing?.let { i ->
        ReminderDialog(
            c.reminders.getOrNull(i),
            others = c.reminders.filterIndexed { j, _ -> j != i },
            sensor = ReminderSensor(prefs.sensor.endS(), now.epochSecond, if (c.countdown) prefs.countdownHours else 0),
            onClose = { editing = null },
            onRemove = { actions.change { cfg -> cfg.copy(reminders = cfg.reminders.filterIndexed { j, _ -> j != i }) } },
        ) { r ->
            actions.change { cfg ->
                cfg.copy(reminders = if (i < 0) cfg.reminders + r else cfg.reminders.mapIndexed { j, o -> if (j == i) r else o })
            }
        }
    }
    if (choosingHours) {
        val spec = SchemaPrefs.spec("sensor.countdownHours")
        val res = LocalContext.current.resources
        NumberDialog(
            stringResource(R.string.st_sensorend_countdown_hours),
            NumberInput(spec),
            prefs.countdownHours.toDouble(),
            { res.getQuantityString(R.plurals.st_sensorend_hours_before, it.toInt(), it.toInt()) },
            { choosingHours = false },
        ) { actions.setCountdownHours(it) }
    }
    if (choosingAgain) {
        val res = LocalContext.current.resources
        NumberDialog(
            stringResource(R.string.st_sensorend_again),
            NumberInput(SettingsSpec.ENDED_REPEAT_HOURS),
            c.endedRepeatHours.toDouble(),
            { againText(res, it.toInt()) },
            { choosingAgain = false },
        ) { v -> actions.change { it.copy(endedRepeatHours = v.toInt()) } }
    }
    pickingNight?.let { bed ->
        TimeDialog(
            stringResource(if (bed) R.string.st_sensorend_bedtime else R.string.st_sensorend_wakeup),
            if (bed) c.nightStart else c.nightEnd,
            onClose = { pickingNight = null },
        ) { m ->
            // THE night (the night alerts' window): equal times would be no night, so the other end's time is ignored
            when {
                bed && m != c.nightEnd -> actions.setNight(m, null)
                !bed && m != c.nightStart -> actions.setNight(null, m)
            }
        }
    }
}

/** *Sensor ended* again: "Every 2 hours" / "Off". */
@Composable
private fun againText(hours: Int): String = againText(LocalContext.current.resources, hours)

private fun againText(
    res: android.content.res.Resources,
    hours: Int,
): String =
    if (hours <=
        0
    ) {
        res.getString(R.string.st_sensorend_again_off)
    } else {
        res.getQuantityString(R.plurals.st_sensorend_again_every, hours, hours)
    }

/** The evening reminder comes this long before bedtime (the planner's rule). */
private const val EVENING_BEFORE_MIN = 2 * 60

/** "Ends 17 Jan 2026, 14:30" / "Ended …" / "Warming up, readings at 19:45" / "No sensor yet". */
@Composable
private fun currentSensor(
    sensor: SensorState,
    now: Instant,
): String =
    when (sensor) {
        is SensorState.Active -> {
            sensor.endsAt?.let { end ->
                val at = ClockText.dateTime(end.epochSecond)
                if (end <=
                    now
                ) {
                    stringResource(R.string.st_sensorend_current_ended, at)
                } else {
                    stringResource(R.string.st_sensorend_current_ends, at)
                }
            } ?: stringResource(R.string.st_sensorend_current_unknown)
        }

        is SensorState.WarmingUp -> {
            stringResource(R.string.st_sensorend_current_warming, ClockText.time(sensor.readyAt.epochSecond))
        }

        SensorState.Ended -> {
            stringResource(R.string.st_sensorend_current_ended_now)
        }

        SensorState.None -> {
            stringResource(R.string.st_sensorend_current_none)
        }

        else -> {
            stringResource(R.string.st_sensorend_current_unknown)
        }
    }

/** The M3 time picker in a dialog (a reminder's time, bedtime, wake-up, the night alerts' hours). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(
    title: String,
    minute: Int,
    onClose: () -> Unit,
    onPick: (Int) -> Unit,
) {
    val state = rememberTimePickerState(minute / 60, minute % 60, is24Hour = ClockText.hour24)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = { TimePicker(state) },
        confirmButton = {
            TextButton(onClick = {
                onPick(state.hour * 60 + state.minute)
                onClose()
            }) { Text(stringResource(R.string.st_sensorend_ok)) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.st_sensorend_cancel)) } },
    )
}

/** What the reminder dialog says about this sensor: its [end] (null = not known), [now], the end countdown's [countdownHours] (0 = off). */
internal data class ReminderSensor(
    val end: Long?,
    val now: Long,
    val countdownHours: Int,
)

/** What a reminder being edited does for this sensor (the dialog's line under the choice). */
internal enum class ReminderFate { NONE, COMES, PASSED, COUNTDOWN, DUPLICATE }

/** [r]'s fate: the same as one of [others], already past, inside the end countdown (it shows then instead), or coming. */
internal fun reminderFate(
    r: SensorReminder,
    others: List<SensorReminder>,
    sensor: ReminderSensor,
    zone: ZoneId = ZoneId.systemDefault(),
): Pair<ReminderFate, Long?> {
    if (r in others) return ReminderFate.DUPLICATE to null
    val end = sensor.end ?: return ReminderFate.NONE to null
    val at = r.at(end, zone)
    return when {
        at <= sensor.now || at >= end -> ReminderFate.PASSED to at
        sensor.countdownHours > 0 && at >= end - sensor.countdownHours * 3600L -> ReminderFate.COUNTDOWN to at
        else -> ReminderFate.COMES to at
    }
}

/**
 * A reminder's dialog, SPA's SettingsDialog (#226, the owner: "pick an arbitrary amount of days before … and also hours
 * before"): two radio rows choose the kind, *On a day, at a time* or *Hours before the end*; under the chosen one its
 * rows open the one number input (`reminderDays`: the end day, 1–14 days; `reminderHours`: 1–72 h) and, for a day,
 * the time picker. A line says what it does for this sensor in words (*Sun 18:13*), or that it already passed, falls
 * in the end countdown (which shows then instead), or repeats a reminder in the list (*Save* off). Then *Remove* (an
 * existing reminder, in the error colour), *Cancel* and *Save*.
 */
@Composable
private fun ReminderDialog(
    r: SensorReminder?,
    others: List<SensorReminder>,
    sensor: ReminderSensor,
    onClose: () -> Unit,
    onRemove: () -> Unit,
    onSave: (SensorReminder) -> Unit,
) {
    var hoursMode by rememberSaveable { mutableStateOf(r?.relative == true) }
    var days by rememberSaveable { mutableStateOf(r?.takeUnless { it.relative }?.daysBefore ?: 1) }
    var minute by rememberSaveable { mutableStateOf(r?.takeUnless { it.relative }?.minuteOfDay ?: (9 * 60)) }
    var hours by rememberSaveable { mutableStateOf(r?.hoursBefore?.takeIf { it > 0 } ?: SettingsSpec.REMINDER_HOURS.default.toInt()) }
    var picking by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val haptics = rememberHaptics()
    val res = LocalContext.current.resources
    val candidate = if (hoursMode) SensorReminder.hours(hours) else SensorReminder(days, minute)
    val (fate, at) = reminderFate(candidate, others, sensor)
    SettingsDialog(
        title = stringResource(if (r == null) R.string.st_sensorend_reminder_new else R.string.st_sensorend_reminder_edit),
        onDismissRequest = onClose,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Column(Modifier.selectableGroup()) {
                for (h in listOf(false, true)) {
                    DialogRadio(
                        stringResource(if (h) R.string.st_sensorend_kind_hours else R.string.st_sensorend_kind_day),
                        null,
                        h == hoursMode,
                        enabled = true,
                    ) {
                        if (h != hoursMode) haptics.tick()
                        hoursMode = h
                    }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = SettingsDimension.paddingSmall))
            DialogValue(
                stringResource(if (hoursMode) R.string.st_sensorend_hours else R.string.st_sensorend_day),
                if (hoursMode) reminderHours(hours) else reminderDays(days),
            ) { choosing = true }
            if (!hoursMode) DialogValue(stringResource(R.string.st_sensorend_time), ClockText.minuteOfDay(minute)) { picking = true }
            val note =
                when (fate) {
                    ReminderFate.NONE -> null
                    ReminderFate.COMES -> stringResource(R.string.st_sensorend_fate_comes, weekdayTime(at!!))
                    ReminderFate.PASSED -> stringResource(R.string.st_sensorend_fate_passed)
                    ReminderFate.COUNTDOWN -> stringResource(R.string.st_sensorend_fate_countdown, weekdayTime(at!!))
                    ReminderFate.DUPLICATE -> stringResource(R.string.st_sensorend_fate_duplicate)
                }
            if (note != null) {
                Text(
                    note,
                    style = MaterialTheme.typography.bodyMedium,
                    color =
                        if (fate == ReminderFate.DUPLICATE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(SettingsDimension.dialogItemPadding).testTag("reminder-fate"),
                )
            }
            DialogButtons(
                dismiss = stringResource(R.string.st_sensorend_cancel),
                onDismiss = onClose,
                confirm = stringResource(R.string.st_sensorend_save),
                confirmEnabled = fate != ReminderFate.DUPLICATE,
                onConfirm = {
                    haptics.confirm()
                    onSave(candidate)
                    onClose()
                },
                other = r?.let { stringResource(R.string.st_sensorend_remove) },
                otherDanger = true,
                onOther = {
                    onRemove()
                    onClose()
                },
            )
        }
    }
    if (picking) TimeDialog(stringResource(R.string.st_sensorend_time), minute, onClose = { picking = false }) { minute = it }
    if (choosing) {
        if (hoursMode) {
            NumberDialog(
                stringResource(R.string.st_sensorend_hours),
                NumberInput(SettingsSpec.REMINDER_HOURS),
                hours.toDouble(),
                { res.getQuantityString(R.plurals.st_sensorend_hours_before, it.toInt(), it.toInt()) },
                { choosing = false },
            ) { hours = it.toInt() }
        } else {
            NumberDialog(
                stringResource(R.string.st_sensorend_day),
                NumberInput(SettingsSpec.REMINDER_DAYS),
                days.toDouble(),
                {
                    val d = it.toInt()
                    if (d ==
                        0
                    ) {
                        res.getString(R.string.st_sensorend_end_day)
                    } else {
                        res.getQuantityString(R.plurals.st_sensorend_days_before, d, d)
                    }
                },
                { choosing = false },
            ) { days = it.toInt() }
        }
    }
}

/** A dialog row with its value under it that opens a picker (the reminder's day, hours, time). */
@Composable
private fun DialogValue(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(SettingsDimension.dialogItemPadding),
    ) {
        SettingsDialogItem(title)
        SettingsBody(value)
    }
}
