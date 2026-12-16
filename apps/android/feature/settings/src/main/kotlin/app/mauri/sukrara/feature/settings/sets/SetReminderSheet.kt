// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.sets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.designsystem.form.DayStepper
import app.mauri.sukrara.designsystem.form.FormError
import app.mauri.sukrara.designsystem.form.ResultLine
import app.mauri.sukrara.designsystem.form.ResultText
import app.mauri.sukrara.designsystem.form.TimeOfDayPicker
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.sheet.FormSheet
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.settings.SettingsSpec
import java.time.Instant
import java.time.ZoneId
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *New reminder* / *Edit reminder* of the infusion set (#315): the due day or up to 14 days before it, the time, and when
 * that comes for the set she wears ([at] = a reminder's time for it, null = no set) or that it has passed for this one.
 * One already in the list ([others]) can't be saved.
 */
@Composable
internal fun SetReminderSheet(
    reminder: SensorReminder?,
    others: List<SensorReminder>,
    now: Instant,
    zone: ZoneId,
    at: (SensorReminder) -> Long?,
    onSave: (SensorReminder) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val res = LocalContext.current.resources
    var days by rememberSaveable { mutableIntStateOf(reminder?.daysBefore ?: 0) }
    var minute by rememberSaveable { mutableIntStateOf(reminder?.minuteOfDay ?: SetReminderConfig.EVENING) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var valid by remember { mutableStateOf(true) }
    val candidate = SensorReminder(days, minute)
    val twice = candidate in others
    FormSheet(
        title = stringResource(if (reminder == null) DsR.string.ds_reminder_new else DsR.string.ds_reminder_edit),
        onSave = { onSave(candidate) },
        onClose = onClose,
        confirmGreyed =
            greyedUnless(valid, stringResource(DsR.string.ds_needs_time))
                ?: greyedUnless(!twice, stringResource(DsR.string.ds_reminder_twice)),
        onDelete = onDelete.takeIf { reminder != null },
        deleteLabel = stringResource(DsR.string.ds_reminder_delete),
    ) {
        DayStepper(days, { days = it }, 0..SettingsSpec.REMINDER_DAYS.max.toInt(), words = { reminderDay(it) })
        TimeOfDayPicker(minute, { minute = it }, ClockText.hour24, typing, { typing = it }, onValid = { valid = it })
        FormError(if (twice && valid) stringResource(DsR.string.ds_reminder_twice) else null)
        ResultLine(
            at(candidate)?.takeIf { valid && !twice }?.let {
                val t = Instant.ofEpochSecond(it)
                if (t.isAfter(now)) {
                    ResultText.next(res, t, ClockText.time(it, zone = zone), now, zone)
                } else {
                    ResultText(res.getString(R.string.st_set_reminder_passed), "")
                }
            },
        )
    }
}
