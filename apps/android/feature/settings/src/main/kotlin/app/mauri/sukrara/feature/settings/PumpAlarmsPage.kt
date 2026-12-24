// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.designsystem.rows.FooterText
import app.mauri.sukrara.designsystem.rows.Greyed
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.rows.greyedUnless

/** Why this phone has no pump of someone else's to alert about: it follows nobody; null = it does. */
@Composable
internal fun pumpAlarmsGreyed(ui: AlertsUi): Greyed? = greyedUnless(ui.follower, stringResource(R.string.st_pump_alarms_needs))

/**
 * Settings › Alerts › Their pump (SPEC §8): the wearer's pump alarms this phone sounds, each phone's own choice. All of it
 * is greyed, with the reason once, while the phone follows nobody or its alerts are off.
 */
@Composable
fun PumpAlarmsContent(
    ui: AlertsUi,
    edit: ((AlertSettings) -> AlertSettings) -> Unit,
    onBack: () -> Unit,
) {
    SettingsPage(stringResource(R.string.st_pump_alarms_title), onBack) {
        SettingsGroup(greyed = pumpAlarmsGreyed(ui) ?: greyedUnless(ui.settings.on, stringResource(R.string.st_needs_alerts))) {
            for (kind in PumpAlertKind.entries) {
                SwitchRow(
                    stringResource(pumpAlarmName(kind)),
                    kind in ui.settings.pump,
                    { on -> edit(AlertEdits.pumpAlarm(kind, on)) },
                    summary = stringResource(pumpAlarmMeans(kind)),
                )
            }
        }
        FooterText(stringResource(R.string.st_pump_alarms_footer))
    }
}

/** A pump alarm kind's row title (SPEC §8: its headline). */
@StringRes
internal fun pumpAlarmName(kind: PumpAlertKind): Int =
    when (kind) {
        PumpAlertKind.STOPPED -> R.string.st_pump_alarm_pump_stopped
        PumpAlertKind.BLOCKED -> R.string.st_pump_alarm_pump_blocked
        PumpAlertKind.EMPTY -> R.string.st_pump_alarm_pump_empty
        PumpAlertKind.INSULIN_LOW -> R.string.st_pump_alarm_pump_insulin_low
        PumpAlertKind.BATTERY_LOW -> R.string.st_pump_alarm_pump_battery_low
        PumpAlertKind.AUTOMATION -> R.string.st_pump_alarm_pump_automation
        PumpAlertKind.BG -> R.string.st_pump_alarm_pump_bg
    }

/** What happened, for each. */
@StringRes
internal fun pumpAlarmMeans(kind: PumpAlertKind): Int =
    when (kind) {
        PumpAlertKind.STOPPED -> R.string.st_pump_alarm_pump_stopped_summary
        PumpAlertKind.BLOCKED -> R.string.st_pump_alarm_pump_blocked_summary
        PumpAlertKind.EMPTY -> R.string.st_pump_alarm_pump_empty_summary
        PumpAlertKind.INSULIN_LOW -> R.string.st_pump_alarm_pump_insulin_low_summary
        PumpAlertKind.BATTERY_LOW -> R.string.st_pump_alarm_pump_battery_low_summary
        PumpAlertKind.AUTOMATION -> R.string.st_pump_alarm_pump_automation_summary
        PumpAlertKind.BG -> R.string.st_pump_alarm_pump_bg_summary
    }
