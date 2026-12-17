// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings.source

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.feature.settings.R
import app.mauri.sukrara.feature.settings.StateStrip
import app.mauri.sukrara.feature.settings.sensor.JugglucoGroup
import app.mauri.sukrara.feature.settings.sensor.JugglucoSecretDialog
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsActions
import app.mauri.sukrara.feature.settings.sensor.SensorSettingsState
import app.mauri.sukrara.feature.settings.sensor.SourceLink
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Settings › Source › Juggluco: why it doesn't answer, *Open Juggluco*, *Bring back your history* ([history]) and its web
 * server's API secret.
 */
@Composable
fun JugglucoRows(
    sensor: SensorSettingsState?,
    actions: SensorSettingsActions,
    history: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    var editingSecret by rememberSaveable { mutableStateOf(false) }
    val open = context.packageManager.getLaunchIntentForPackage(JUGGLUCO_PACKAGE)
    // the way out is right here (Open Juggluco): the strip only says why
    if (sensor?.link == SourceLink.JugglucoUnreachable) {
        StateStrip(
            DsR.drawable.ds_ic_link_off,
            stringResource(if (open == null) R.string.st_source_juggluco_missing else R.string.st_source_juggluco_unreachable),
            emptyList(),
            warning = true,
        )
    }
    if (sensor?.link == SourceLink.JugglucoRefused) {
        StateStrip(
            DsR.drawable.ds_ic_key,
            stringResource(R.string.st_sensor_juggluco_refused_text),
            listOf(stringResource(R.string.st_sensor_juggluco_secret_change) to { editingSecret = true }),
        )
    }
    if (open != null) {
        SettingsGroup {
            OpenRow(
                stringResource(R.string.st_sensor_two_apps_who_juggluco),
                { context.openPage(open) },
                summary = stringResource(R.string.st_source_open_juggluco_summary),
                leading = { ServiceIcon(Service.Juggluco) },
            )
        }
    }
    history()
    JugglucoGroup(sensor?.jugglucoSecret == true) { editingSecret = true }
    if (editingSecret) {
        JugglucoSecretDialog(
            isSet = sensor?.jugglucoSecret == true,
            onSave = actions.setJugglucoSecret,
            onClose = { editingSecret = false },
        )
    }
}

/** Juggluco's package (its launcher opens it so the person can turn its web server on). */
private const val JUGGLUCO_PACKAGE = "tk.glucodata"
