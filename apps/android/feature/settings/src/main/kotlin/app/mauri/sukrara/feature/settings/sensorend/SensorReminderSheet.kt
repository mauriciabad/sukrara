// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sensorend

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.designsystem.form.ButtonChoice
import app.mauri.sukrara.designsystem.form.ChoiceButtons
import app.mauri.sukrara.designsystem.form.DayStepper
import app.mauri.sukrara.designsystem.form.DayWords
import app.mauri.sukrara.designsystem.form.FormError
import app.mauri.sukrara.designsystem.form.NumberPicker
import app.mauri.sukrara.designsystem.form.ResultLine
import app.mauri.sukrara.designsystem.form.ResultText
import app.mauri.sukrara.designsystem.form.TimeOfDayPicker
import app.mauri.sukrara.designsystem.haptics.rememberHaptics
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.sheet.FormSheet
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.settings.SettingsSpec
import java.time.Instant
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *New reminder* / *Edit reminder* of the sensor's end (#226, #315): *Days before* (the end day or up to 14 days before
 * it, at a time) or *Hours before* (1 to 72), everything in the sheet itself. Under it what that does for this sensor:
 * when it comes, that it has passed, or that the end countdown says it then. One already in the list ([others]) can't be
 * saved.
 */
@Composable
internal fun SensorReminderSheet(
    reminder: SensorReminder?,
    others: List<SensorReminder>,
    sensor: ReminderSensor,
    onClose: () -> Unit,
    onDelete: () -> Unit,
    onSave: (SensorReminder) -> Unit,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    var byHours by rememberSaveable { mutableStateOf(reminder?.relative == true) }
    var days by rememberSaveable { mutableIntStateOf(reminder?.takeUnless { it.relative }?.daysBefore ?: 1) }
    var minute by rememberSaveable { mutableIntStateOf(reminder?.takeUnless { it.relative }?.minuteOfDay ?: (9 * 60)) }
    var hours by rememberSaveable {
        mutableIntStateOf(reminder?.hoursBefore?.takeIf { it > 0 } ?: SettingsSpec.REMINDER_HOURS.default.toInt())
    }
    var typing by rememberSaveable { mutableStateOf(false) }
    var valid by remember { mutableStateOf(true) }
    val haptics = rememberHaptics()
    val reduced = LocalReducedMotion.current
    val candidate = if (byHours) SensorReminder.hours(hours) else SensorReminder(days, minute)
    val fate = reminderFate(candidate, others, sensor, zone)
    FormSheet(
        title = stringResource(if (reminder == null) DsR.string.ds_reminder_new else DsR.string.ds_reminder_edit),
        onSave = { onSave(candidate) },
        onClose = onClose,
        confirmGreyed =
            greyedUnless(
                valid,
                if (byHours) {
                    stringResource(
                        DsR.string.ds_number_range,
                        SettingsSpec.REMINDER_HOURS.min.toInt(),
                        SettingsSpec.REMINDER_HOURS.max.toInt(),
                    )
                } else {
                    stringResource(DsR.string.ds_needs_time)
                },
            ) ?: greyedUnless(fate.first != ReminderFate.DUPLICATE, stringResource(DsR.string.ds_reminder_twice)),
        onDelete = onDelete.takeIf { reminder != null },
        deleteLabel = stringResource(DsR.string.ds_reminder_delete),
    ) {
        ChoiceButtons(
            listOf(
                ButtonChoice(listOf(stringResource(R.string.st_sensorend_days))),
                ButtonChoice(listOf(stringResource(R.string.st_sensorend_hours))),
            ),
            chosen = if (byHours) 1 else 0,
            onPick = {
                if (byHours != (it == 1)) haptics.tick()
                byHours = it == 1
                typing = false
            },
        )
        AnimatedContent(byHours, transitionSpec = { Motion.fadeThrough(reduced) }, label = "kind") { inHours ->
            if (inHours) {
                NumberPicker(
                    hours,
                    { hours = it },
                    SettingsSpec.REMINDER_HOURS.min.toInt()..SettingsSpec.REMINDER_HOURS.max.toInt(),
                    name = stringResource(R.string.st_sensorend_hours),
                    after = pluralStringResource(R.plurals.st_sensorend_hours_after, hours),
                    typing = typing,
                    onTyping = { typing = it },
                    onValid = { valid = it },
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DayStepper(days, { days = it }, 0..SettingsSpec.REMINDER_DAYS.max.toInt(), words = { reminderDays(it) })
                    TimeOfDayPicker(minute, { minute = it }, ClockText.hour24, typing, { typing = it }, onValid = { valid = it })
                }
            }
        }
        FormError(if (valid && fate.first == ReminderFate.DUPLICATE) stringResource(DsR.string.ds_reminder_twice) else null)
        ResultLine(if (valid) fateText(fate, sensor, zone) else null)
    }
}

@Composable
private fun fateText(
    fate: Pair<ReminderFate, Long?>,
    sensor: ReminderSensor,
    zone: ZoneId,
): ResultText? {
    val res = LocalContext.current.resources
    val now = Instant.ofEpochSecond(sensor.now)
    val at = fate.second?.let(Instant::ofEpochSecond)
    val clock = fate.second?.let { ClockText.time(it, zone = zone) }.orEmpty()
    return when (fate.first) {
        ReminderFate.NONE, ReminderFate.DUPLICATE -> {
            null
        }

        ReminderFate.COMES -> {
            ResultText.next(res, at!!, clock, now, zone)
        }

        ReminderFate.PASSED -> {
            ResultText(stringResource(R.string.st_sensorend_fate_passed), "")
        }

        ReminderFate.COUNTDOWN -> {
            val time = DayWords.time(res, at!!, clock, now, zone, alone = true)
            ResultText(stringResource(R.string.st_sensorend_fate_countdown, time), time)
        }
    }
}
