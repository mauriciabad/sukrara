// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.designsystem.alerts.AlertSourcesChoice
import app.mauri.sukrara.designsystem.alerts.PumpApp
import app.mauri.sukrara.designsystem.alerts.PumpApps
import app.mauri.sukrara.designsystem.alerts.rememberPumpApp
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.SettingsIntro
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * Settings › Alerts › *Alert sources* (contracts/alerts/SPEC.md §2, docs/50 "Alerts and prompts"): where her alarms
 * ring (the pump, its app, Sukrara, any mix), saved at each tick; Sukrara's preset said under it; beside the pump's
 * app she unticked, its notification settings. Back leaves; unticking everything is *not chosen* (as set).
 */
@Composable
fun AlertSourcesContent(
    ui: AlertsUi,
    edit: ((AlertSettings) -> AlertSettings) -> Unit,
    onBack: () -> Unit,
    app: PumpApp? = rememberPumpApp(),
    openChoosePump: () -> Unit = {},
) {
    val context = LocalContext.current
    SettingsPage(stringResource(DsR.string.ds_rings_title), onBack) {
        SettingsIntro(stringResource(DsR.string.ds_rings_intro))
        AlertSourcesChoice(
            ui.settings.rings,
            { r, on -> edit { it.copy(rings = if (on) it.rings + r else it.rings - r) } },
            app,
            onOpenApp = { context.openPage(PumpApps.notificationSettings(it.pkg)) },
            // without a pump nothing can be ticked: an unticked Sukrara would be silent with no pump to ring instead
            greyed =
                greyedUnless(ui.settings.on, stringResource(R.string.st_needs_alerts))
                    ?: pumpRowGreyed(ui, ui.sources, yours = !ui.follower && ui.owner, openChoosePump),
        )
    }
}
