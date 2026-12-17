// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.minimed

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.minimed.AccessRestriction
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.rows.SwitchRow
import app.mauri.sukrara.designsystem.source.iconRes
import app.mauri.sukrara.designsystem.source.miniMedStateText
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.integrations.R
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** What Settings › Source's MiniMed rows can do. */
class MiniMedSourceActions(
    /** *MiniMed Mobile*: setup's *Read MiniMed Mobile* on its own (the checklist). */
    val openChecklist: () -> Unit = {},
    /**
     * Sukrara's notification access page (*Allow*; turning it off is *Also saved on this phone*'s). Where Android may block
     * it as a restricted setting, the row opens [openChecklist] instead.
     */
    val openAccess: () -> Unit = {},
    val checkAgain: () -> Unit = {},
    val sendReport: () -> Unit = {},
    /** *Check for updates*: Sukrara's (the GitHub version's About, or its store page). */
    val checkUpdates: () -> Unit = {},
    val openMiniMed: () -> Unit = {},
    /** MiniMed Mobile's notification settings (its status notification may be off). */
    val openNotifications: () -> Unit = {},
    val openDevOptions: () -> Unit = {},
    /** Settings › Sensor: the sensor's start (MiniMed doesn't say it), how long it lasts, its end. */
    val openSensor: () -> Unit = {},
    /** *Read MiniMed Mobile's notification* on or off (off: CareLink alone, *MiniMed CareLink*; the sign-in kept). */
    val readNotification: (Boolean) -> Unit = {},
)

/**
 * *Read MiniMed Mobile's notification* (schema `source.careLinkOnly`, inverted): the same choice as the picker's two
 * MiniMed rows, where the source's settings are. On = *MiniMed Mobile + CareLink*; off = CareLink alone. Turning it on
 * leads to the step that allows the access when it's needed (the caller's [onChange]).
 */
@Composable
fun MiniMedNotificationSwitch(
    on: Boolean,
    installed: Boolean,
    onChange: (Boolean) -> Unit,
) = SwitchRow(
    stringResource(R.string.in_minimed_read_notification),
    on,
    onChange,
    summary =
        stringResource(
            when {
                on -> R.string.in_minimed_read_on
                installed -> R.string.in_minimed_read_off
                else -> R.string.in_minimed_read_missing
            },
        ),
    icon = if (on) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
)

/**
 * The MiniMed Mobile section of your MiniMed's Settings › Source (docs/51 "Android, Settings › Source › MiniMed"; the
 * CareLink section follows it, the same page whichever picker row was picked): *Read MiniMed Mobile's notification*
 * ([reading]; off = CareLink alone, the picker's *MiniMed CareLink* in use), and while it's on *Status* with the
 * channel's state in words (the checklist on its own), *Notification access* (*On* / *Off*, its page; where Android may
 * block it as a restricted setting, the checklist with the steps past it), *Checked with*
 * (*Check again*, or what failed with *Send report* and *Check for updates*), the way out of each state (*Open MiniMed
 * Mobile*, *Its notifications*, *Turn off* Developer options); then the sensor.
 */
@Composable
fun MiniMedSourceRows(
    page: MiniMedPage,
    now: Instant,
    actions: MiniMedSourceActions,
    modifier: Modifier = Modifier,
    reading: Boolean = true,
) = Column(modifier) {
    val reduced = LocalReducedMotion.current
    val version = page.versionName.orEmpty()
    SettingsGroup(title = stringResource(R.string.in_minimed_title)) {
        MiniMedNotificationSwitch(on = reading, installed = page.pkg != null, onChange = actions.readNotification)
        if (reading) MiniMedChannelRows(page, now, actions, version, reduced)
    }
    SettingsGroup {
        NavigationRow(
            stringResource(R.string.in_minimed_sensor),
            actions.openSensor,
            summary = stringResource(R.string.in_minimed_sensor_summary),
            icon = SourceKind.Sensor.iconRes(),
        )
    }
}

/** The notification channel's rows while it's read: its state, the access, the check, the ways out. */
@Composable
private fun MiniMedChannelRows(
    page: MiniMedPage,
    now: Instant,
    actions: MiniMedSourceActions,
    version: String,
    reduced: Boolean,
) {
    run {
        val ago =
            page.lastReading?.let {
                if (now.toEpochMilli() - it.toEpochMilli() < DateUtils.MINUTE_IN_MILLIS) {
                    stringResource(DsR.string.ds_online_just_now)
                } else {
                    DateUtils.getRelativeTimeSpanString(it.toEpochMilli(), now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS).toString()
                }
            }
        val state =
            // the page's *Last reading* row says the age: the row says only that it's live
            if (page.channel == MiniMedChannelState.Live) {
                stringResource(R.string.in_minimed_live)
            } else {
                miniMedStateText(
                    page.channel,
                    since = page.since?.let { ClockText.time(it.epochSecond) },
                    lastPost = page.lastPost?.let { ClockText.time(it.epochSecond) },
                    ago = ago,
                    message = page.message,
                    messageKind = page.messageKind,
                    messageLang = page.messageLang,
                    version = version,
                )
            }
        val fine = page.channel == MiniMedChannelState.Live || page.channel == MiniMedChannelState.WarmingUp
        // the state changes by itself as MiniMed posts: cross-fades, and TalkBack hears it once
        AnimatedContent(page.channel to state, transitionSpec = { Motion.fadeThrough(reduced) }, label = "minimed-state") { (_, text) ->
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                NavigationRow(
                    stringResource(R.string.in_carelink_status),
                    actions.openChecklist,
                    summary = text,
                    leading = { ServiceIcon(Service.MiniMed) },
                    warning = !fine && page.channel != MiniMedChannelState.NoReading && page.channel != MiniMedChannelState.PumpOutOfRange,
                )
            }
        }
        // the state's own way out, when it has one here
        when (page.channel) {
            MiniMedChannelState.NotPosting -> {
                if (page.pkg != null) {
                    OpenRow(stringResource(DsR.string.ds_minimed_app), actions.openMiniMed, leading = { ServiceIcon(Service.MiniMed) })
                    NavigationRow(
                        stringResource(R.string.in_minimed_notifications),
                        actions.openNotifications,
                        icon = DsR.drawable.ds_ic_notifications,
                    )
                }
            }

            else -> {
                Unit
            }
        }
        // nothing to allow until MiniMed Mobile is on this phone (its row says so and opens the step's way forward);
        // where Android may block it as a restricted setting, the checklist with the steps past it
        if (page.pkg != null) {
            val restricted = !page.access && page.restriction != AccessRestriction.None
            NavigationRow(
                stringResource(R.string.in_minimed_access),
                if (restricted) actions.openChecklist else actions.openAccess,
                summary =
                    stringResource(
                        when {
                            page.access -> R.string.in_minimed_on
                            page.restriction == AccessRestriction.Restricted -> R.string.in_minimed_off_restricted
                            else -> R.string.in_minimed_off
                        },
                    ),
                icon = if (page.access) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
                warning = !page.access,
            )
        }
        if (page.pkg != null) {
            val checking = page.checking
            when {
                checking != null -> {
                    InfoRow(
                        stringResource(R.string.in_minimed_checked_with),
                        summary = stringResource(DsR.string.ds_minimed_checking, checking.versionName),
                        icon = DsR.drawable.ds_ic_science,
                    )
                }

                page.check == MiniMedCheck.Failed -> {
                    NavigationRow(
                        stringResource(DsR.string.ds_minimed_send_report),
                        actions.sendReport,
                        summary = stringResource(R.string.in_minimed_report_summary),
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
                        summary =
                            if (page.check == MiniMedCheck.Reduced) {
                                stringResource(DsR.string.ds_minimed_reduced)
                            } else {
                                stringResource(R.string.in_minimed_checked_summary, version, page.result?.total ?: 0)
                            },
                        icon = DsR.drawable.ds_ic_science,
                        onClickLabel = stringResource(DsR.string.ds_minimed_check_again),
                    )
                }

                page.access -> {
                    NavigationRow(stringResource(DsR.string.ds_minimed_check_again), actions.checkAgain, icon = DsR.drawable.ds_ic_science)
                }
            }
        }
        if (page.devOptions) {
            NavigationRow(
                stringResource(R.string.in_minimed_dev_title),
                actions.openDevOptions,
                summary = stringResource(R.string.in_minimed_dev_summary),
                icon = DsR.drawable.ds_ic_warning,
                warning = true,
            )
        }
    }
}
