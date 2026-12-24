// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomapp

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.mauri.sukrara.core.model.dexcomapp.DexcomApps
import app.mauri.sukrara.core.model.dexcomapp.DexcomHealth
import app.mauri.sukrara.core.model.notifications.AccessRestriction
import app.mauri.sukrara.core.model.notifications.AppCheck
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.RadioRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.source.dexcomStateText
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.nightscout.site.NsSensor
import app.mauri.sukrara.integrations.notifications.NotificationAccessRow
import app.mauri.sukrara.integrations.ui.since
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** What Settings › Source's Dexcom app rows can do. */
class DexcomAppSourceActions(
    /** *Status*: setup's *Read the Dexcom app* on its own (the checklist). */
    val openChecklist: () -> Unit = {},
    /** Sukrara's notification access page. Where Android may block it, the row opens [openChecklist] instead. */
    val openAccess: () -> Unit = {},
    val openDexcom: () -> Unit = {},
    /** The Dexcom app's notification settings. */
    val openNotifications: () -> Unit = {},
    /** One of several Dexcom apps: the one with the sensor. */
    val choose: (pkg: String) -> Unit = {},
    val checkAgain: () -> Unit = {},
    val sendReport: () -> Unit = {},
    /** *Check for updates*: Sukrara's. */
    val checkUpdates: () -> Unit = {},
    /** Settings › Sensor: which one, when it started and how long it lasts (the notification says none of it). */
    val openSensor: () -> Unit = {},
    /** *Read the sensor by Bluetooth*: the new-sensor flow (a G7 or ONE+ works with both). */
    val readSensor: () -> Unit = {},
    /** *Use Dexcom Share*: choosing it instead (a G6, whose sensor takes one phone). */
    val useShare: () -> Unit = {},
)

/**
 * Settings › Source for the Dexcom app's notification (docs/56 "States and exits"): *Status* in words with what to do about
 * it, *Notification access*, which app when several are here, the check of its version, then the sensor as the person set
 * it, the better way for a G7 or ONE+ (Bluetooth) or a G6 (Dexcom Share), and Dexcom's own Signal Loss alert, which Sukrara
 * can't stand in for.
 */
@Composable
fun DexcomAppSourceRows(
    page: DexcomAppPage,
    sensor: NsSensor?,
    now: Instant,
    actions: DexcomAppSourceActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val app = page.app
    SettingsGroup(title = app?.name ?: stringResource(DsR.string.ds_source_dexcom_app)) {
        StatusRow(page, now, actions)
        if (app != null) {
            // something to look at or to put right in the app itself
            if (page.health != DexcomHealth.Live && page.health != DexcomHealth.AccessNeeded) {
                OpenRow(stringResource(DsR.string.ds_dexcom_open, app.name), actions.openDexcom, leading = { ServiceIcon(Service.Dexcom) })
            }
            if (page.health == DexcomHealth.NotPosting || page.health == DexcomHealth.QuickGlanceOff) {
                OpenRow(
                    stringResource(DsR.string.ds_dexcom_notifications),
                    actions.openNotifications,
                    icon = DsR.drawable.ds_ic_notification_settings,
                )
            }
            val restricted = !page.access && page.restriction != AccessRestriction.None
            NotificationAccessRow(
                DexcomApp,
                app.pkg,
                page.access,
                page.restriction,
                if (restricted) actions.openChecklist else actions.openAccess,
            )
            CheckRows(page, app, actions)
        }
    }
    if (page.apps.size > 1 || page.choose) {
        SettingsGroup(title = stringResource(R.string.in_dxa_which), modifier = Modifier.selectableGroup()) {
            for (a in page.apps) RadioRow(a.name, selected = a.pkg == app?.pkg, onSelect = { actions.choose(a.pkg) })
        }
    }
    SettingsGroup {
        NavigationRow(
            stringResource(R.string.in_llu_sensor),
            actions.openSensor,
            summary =
                if (sensor == null) {
                    stringResource(R.string.in_dxs_sensor_none)
                } else {
                    val days = sensor.wearMin / (24 * 60)
                    stringResource(
                        R.string.in_dxs_sensor_summary,
                        since(sensor.start, now),
                        pluralStringResource(DsR.plurals.ds_days, days, days),
                    )
                },
            icon = DsR.drawable.ds_ic_dia_sensor,
        )
        // the G6 takes one phone: read by Bluetooth it would leave its app
        if (app != null && DexcomApp.layout(app.pkg) == DexcomApps.QuickGlance) {
            NavigationRow(
                stringResource(R.string.in_dxa_bluetooth),
                actions.readSensor,
                summary = stringResource(R.string.in_dxa_bluetooth_summary),
                icon = DsR.drawable.ds_ic_bluetooth,
            )
        } else if (app != null) {
            NavigationRow(
                stringResource(R.string.in_dxa_share),
                actions.useShare,
                summary = stringResource(R.string.in_dxa_share_summary),
                icon = DsR.drawable.ds_ic_cloud,
            )
        }
        if (app != null) {
            OpenRow(
                stringResource(R.string.in_dxa_signal_loss),
                actions.openDexcom,
                summary = stringResource(DsR.string.ds_dexcom_signal_loss),
                icon = DsR.drawable.ds_ic_notifications_active,
            )
        }
    }
}

/** How it is going, in words: it changes by itself as the app posts, so it cross-fades and TalkBack hears it once. */
@Composable
private fun StatusRow(
    page: DexcomAppPage,
    now: Instant,
    actions: DexcomAppSourceActions,
) {
    val reduced = LocalReducedMotion.current
    val text =
        if (page.choose) {
            dexcomStateText(DexcomHealth.AppMissing, null, here = page.apps.map { it.name }).orEmpty()
        } else {
            dexcomStateText(
                page.health,
                page.app?.name,
                page.settingName,
                since = page.lastReading?.let { ClockText.time(it.epochSecond) },
                shows = page.shows,
                showsSince = page.shows?.takeIf { it.lasts(now) }?.let { ClockText.time(it.at.epochSecond) },
                repeats = page.repeats,
            ) ?: stringResource(R.string.in_minimed_live)
        }
    AnimatedContent(page.health to text, transitionSpec = { Motion.fadeThrough(reduced) }, label = "dexcom-app-state") { (h, t) ->
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            NavigationRow(
                stringResource(R.string.in_carelink_status),
                actions.openChecklist,
                summary = t,
                icon = h.iconRes(),
                warning = page.choose || h.toFix,
            )
        }
    }
}

/** Something the person puts right; the rest only passes, or is said in the app itself. */
private val DexcomHealth.toFix: Boolean
    get() =
        when (this) {
            DexcomHealth.AccessNeeded, DexcomHealth.AppMissing, DexcomHealth.AppChanged, DexcomHealth.QuickGlanceOff,
            DexcomHealth.NotPosting, DexcomHealth.NotRecognised, DexcomHealth.SensorEnded,
            -> true

            DexcomHealth.WarmingUp, DexcomHealth.NoReading, DexcomHealth.Waiting, DexcomHealth.Unchanged, DexcomHealth.Live -> false
        }

private fun DexcomHealth.iconRes(): Int =
    when {
        toFix -> DsR.drawable.ds_ic_link_off
        this == DexcomHealth.Live -> DsR.drawable.ds_ic_check_circle
        this == DexcomHealth.Unchanged -> DsR.drawable.ds_ic_repeat
        else -> DsR.drawable.ds_ic_hourglass_top
    }

/** The check of the installed version: running, passed (*Checked with*, again on a tap), or failed with its ways on. */
@Composable
private fun CheckRows(
    page: DexcomAppPage,
    app: DexcomOnPhone,
    actions: DexcomAppSourceActions,
) {
    val checking = page.checking
    when {
        checking != null -> {
            InfoRow(
                stringResource(R.string.in_minimed_checked_with),
                summary = stringResource(R.string.in_dxa_checking, app.name, app.version),
                icon = DsR.drawable.ds_ic_science,
            )
        }

        page.check == AppCheck.Failed -> {
            NavigationRow(
                stringResource(DsR.string.ds_minimed_send_report),
                actions.sendReport,
                summary = stringResource(R.string.in_dxa_report_summary),
                icon = DsR.drawable.ds_ic_send,
            )
            NavigationRow(
                stringResource(DsR.string.ds_minimed_check_updates),
                actions.checkUpdates,
                icon = DsR.drawable.ds_ic_update,
            )
            NavigationRow(
                stringResource(DsR.string.ds_minimed_check_again),
                actions.checkAgain,
                icon = DsR.drawable.ds_ic_restart_alt,
            )
        }

        page.check != null -> {
            NavigationRow(
                stringResource(R.string.in_minimed_checked_with),
                actions.checkAgain,
                summary = stringResource(R.string.in_dxa_checked, app.name, app.version, page.result?.total ?: 0),
                icon = DsR.drawable.ds_ic_science,
                onClickLabel = stringResource(DsR.string.ds_minimed_check_again),
            )
        }

        page.access -> {
            NavigationRow(stringResource(DsR.string.ds_minimed_check_again), actions.checkAgain, icon = DsR.drawable.ds_ic_science)
        }
    }
}
