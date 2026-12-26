// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.pump.PumpRings
import app.mauri.sukrara.designsystem.alerts.AlertSourcesChoice
import app.mauri.sukrara.designsystem.alerts.PumpApps
import app.mauri.sukrara.designsystem.alerts.rememberPumpApp
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.openPage
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.rows.greyedWhile
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * P4: the alert thresholds the runtime will use, in Settings' own rows ([SetupActions.thresholdRows]: the same names,
 * sentences and number dialog as Settings › Review alert thresholds); "Confirm thresholds" is the only way to
 * complete the step (Later → "Alerts not confirmed" on the Finish-setup card). Nothing is saved until the person
 * confirms. MiniMed as the source (docs/51 D6): one line saying the pump and MiniMed Mobile alert too, about a minute
 * before Sukrara (its defaults stay; which app rings is the person's to choose later, #290); about two through CareLink
 * alone (someone else's, or no MiniMed Mobile on this phone).
 */
@Composable
internal fun ColumnScope.AlertConfirmStep(
    u: SetupUi,
    actions: SetupActions,
) {
    StepHeader(stringResource(R.string.sh_setup_alerts_title), stringResource(R.string.sh_setup_alerts_body))
    val running = u.facts.running
    if (running?.kind == SourceKind.MiniMed) {
        val careLinkOnly = running.person == Person.Theirs || u.miniMed.careLinkOnly
        NoticeCard(stringResource(if (careLinkOnly) R.string.sh_setup_alerts_carelink else R.string.sh_setup_alerts_minimed))
    }
    // a pump user's own alarms may ring on the pump or its app already (SPEC §2 "Alert sources"), if it gets this glucose
    val rings = u.facts.pumpSystem?.let { PumpRings.hears(it, running?.kind) != null } ?: (running?.kind != SourceKind.Sensor)
    if (u.facts.pump == true && rings && running?.person != Person.Theirs) {
        val context = LocalContext.current
        AlertSourcesChoice(
            u.rings,
            actions.setRing,
            rememberPumpApp(),
            onOpenApp = { context.openPage(PumpApps.notificationSettings(it.pkg)) },
            title = stringResource(DsR.string.ds_rings_where),
        )
    }
    actions.thresholdRows(u.alerts.settings, actions.editThreshold)
    if (!u.alerts.ordered) NoticeCard(stringResource(R.string.sh_setup_alerts_order), tone = NoticeTone.Error)
    StepButtons(
        stringResource(R.string.sh_setup_alerts_confirm),
        actions.confirmAlerts,
        greyed = greyedWhile(u.busy) ?: greyedUnless(u.alerts.ordered, stringResource(R.string.sh_needs_order)),
        secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Alerts) }),
    )
}
