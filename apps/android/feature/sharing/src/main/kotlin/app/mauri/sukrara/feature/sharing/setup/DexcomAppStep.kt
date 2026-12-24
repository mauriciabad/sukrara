// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sharing.setup

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.designsystem.banner.NoticeAction
import app.mauri.sukrara.designsystem.banner.NoticeCard
import app.mauri.sukrara.designsystem.banner.NoticeTone
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.StepRow
import app.mauri.sukrara.designsystem.rows.greyedUnless
import app.mauri.sukrara.designsystem.source.NotificationAccessSteps
import app.mauri.sukrara.designsystem.source.dexcomStateText
import app.mauri.sukrara.feature.sharing.R
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.core.designsystem.R as DsR

/**
 * *Read the Dexcom app* (docs/56): what it is good for, said before anything is asked (a G7 or ONE+ is better read by
 * Bluetooth, a G6 by Dexcom Share, each one tap away); which Dexcom app when several are here, or when the one chosen is
 * gone; then a checklist that ticks by itself: notification access (the steps past restricted settings in its place), the app's version checked on the phone, its next
 * reading (the first number is held until it changes: about 5 min). Last, Dexcom's own Signal Loss alert, which Sukrara
 * can't stand in for. *Continue* once access is on and the check passed: the source in use until then keeps reading.
 * No Dexcom app here: it says so, with Dexcom Share for one on another phone; installed meanwhile, the checklist shows.
 */
@Composable
internal fun ColumnScope.DexcomAppStep(
    u: SetupUi,
    actions: SetupActions,
) {
    val d = u.dexcomApp
    // the listener stays bound while the step shows (another source may still be the one in use)
    DisposableEffect(Unit) {
        val hold = actions.dexcomAppHold()
        onDispose { hold.close() }
    }
    LifecycleResumeEffect(Unit) {
        actions.dexcomAppRefresh()
        onPauseOrDispose { }
    }
    StepHeader(stringResource(R.string.sh_setup_dexcom_app_title), stringResource(R.string.sh_setup_dexcom_app_body), Service.Dexcom)
    ConnectingNotice(u)
    if (d.apps.isEmpty()) {
        NoticeCard(
            stringResource(DsR.string.ds_dexcom_missing),
            tone = NoticeTone.Warning,
            action =
                NoticeAction(
                    stringResource(R.string.sh_setup_dexcom_app_use_share),
                    { actions.reviewSource(SourceSpec(Person.Yours, SourceKind.DexcomShare)) },
                ),
        )
        StepButtons(
            stringResource(R.string.sh_setup_continue),
            {},
            greyed = greyedUnless(false, stringResource(R.string.sh_needs_dexcom_app)),
            secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) }),
        )
        return
    }
    val best = d.app ?: d.apps.first()
    if (best.bluetooth) {
        // the better way for this sensor, said before the person goes through the steps
        NoticeCard(
            stringResource(R.string.sh_setup_dexcom_app_better, best.name),
            action =
                NoticeAction(stringResource(R.string.sh_setup_dexcom_app_bluetooth), { actions.reviewSource(SourceSpec.YourSensor) }),
        )
    } else {
        // a G6 takes one phone, its app's: every reading with its time comes from Dexcom Share alone
        NoticeCard(
            stringResource(R.string.sh_setup_dexcom_app_better_share, best.name),
            action =
                NoticeAction(
                    stringResource(R.string.sh_setup_dexcom_app_use_share),
                    { actions.reviewSource(SourceSpec(Person.Yours, SourceKind.DexcomShare)) },
                ),
        )
    }
    if (d.choose && d.apps.size == 1) {
        // the one that was here beside the one chosen: it can be somebody else's
        NoticeCard(stringResource(DsR.string.ds_dexcom_choose_left, best.name), tone = NoticeTone.Warning)
    }
    if (d.apps.size > 1 || d.choose) {
        WideList {
            SettingsGroup(title = stringResource(R.string.sh_setup_dexcom_app_which), modifier = Modifier.selectableGroup()) {
                for (a in d.apps) RadioRow(a.name, selected = a == d.app, onSelect = { actions.dexcomAppChoose(a.pkg) })
            }
        }
    }
    NotificationAccessSteps(
        d.access,
        d.restriction,
        stringResource(R.string.sh_setup_dexcom_app_access_why),
        openAccess = { actions.dexcomAppOpen(DexcomAppScreen.Access) },
        openAppInfo = { actions.dexcomAppOpen(DexcomAppScreen.AppInfo) },
    )
    d.app?.let { CheckRow(d, it, actions) }
    ReadingRow(d, actions)
    // Dexcom's own alert is what tells an old number from a steady one
    NoticeCard(
        stringResource(DsR.string.ds_dexcom_signal_loss),
        action = NoticeAction(stringResource(DsR.string.ds_dexcom_open_app), { actions.dexcomAppOpen(DexcomAppScreen.Dexcom) }),
    )
    StepButtons(
        stringResource(R.string.sh_setup_continue),
        actions.useDexcomApp,
        greyed = greyedUnless(d.ready, stringResource(R.string.sh_needs_minimed)),
        secondary = listOf(stringResource(R.string.sh_setup_later) to { actions.skip(SetupStep.Sensor) }),
    )
}

/** The next reading: received, or why it is still waited for (once the app can be read at all). */
@Composable
private fun ReadingRow(
    d: DexcomAppSetup,
    actions: SetupActions,
) {
    val received = d.health == DexcomHealth.Live && d.newest != null
    val text =
        if (received || !d.ready) {
            null
        } else {
            dexcomStateText(
                d.health,
                d.app?.name,
                d.setting,
                since = d.newest?.let { ClockText.time(it.epochSecond) },
                shows = d.shows,
                repeats = d.repeats,
            )
        }
    val silent = d.ready && (d.health == DexcomHealth.QuickGlanceOff || d.health == DexcomHealth.NotPosting)
    StepRow(
        stringResource(if (received) R.string.sh_setup_minimed_received else R.string.sh_setup_dexcom_app_waiting),
        text,
        done = received,
    ) {
        if (silent) {
            TextButton({ actions.dexcomAppOpen(DexcomAppScreen.Dexcom) }) { Text(stringResource(DsR.string.ds_dexcom_open_app)) }
            TextButton({ actions.dexcomAppOpen(DexcomAppScreen.Notifications) }) {
                Text(stringResource(DsR.string.ds_dexcom_notifications))
            }
        }
    }
}

/** The check of the app's version: to do, running (the ring fills, the count beside it), passed (its count), failed. */
@Composable
private fun CheckRow(
    d: DexcomAppSetup,
    app: DexcomSetupApp,
    actions: SetupActions,
) {
    val running = d.checking
    val failed = d.check == AppCheck.Failed
    StepRow(
        stringResource(
            when {
                running != null -> R.string.sh_setup_app_checking
                d.trusted -> R.string.sh_setup_app_checked
                else -> R.string.sh_setup_app_check
            },
            app.name,
            app.version,
        ),
        when {
            running != null -> null
            failed -> stringResource(DsR.string.ds_dexcom_changed, app.name)
            d.trusted -> stringResource(R.string.sh_setup_dexcom_app_checks, d.total)
            else -> stringResource(R.string.sh_setup_minimed_check_why)
        },
        done = d.trusted && running == null,
        progress = running,
        failed = failed && running == null,
    ) {
        if (running != null) {
            // the count up beside the ring: visual only, as MiniMed's
            val reduced = LocalReducedMotion.current
            val shown by animateIntAsState(running.first, if (reduced) tween(0) else tween(150), label = "checks")
            Text(
                stringResource(R.string.sh_setup_minimed_counting, shown, running.second),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        if (failed && running == null) {
            TextButton({ actions.dexcomAppOpen(DexcomAppScreen.Report) }) { Text(stringResource(DsR.string.ds_minimed_send_report)) }
            TextButton({ actions.dexcomAppOpen(DexcomAppScreen.Update) }) { Text(stringResource(DsR.string.ds_minimed_check_updates)) }
            TextButton(actions.dexcomAppCheckAgain) { Text(stringResource(DsR.string.ds_minimed_check_again)) }
        }
    }
}
