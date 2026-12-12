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
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedCheck
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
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
    /** Sukrara's notification access page (*Allow*; turning it off is *Also saved on this phone*'s). */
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
    /** The CareLink page: its sign-in, or how it's going, the account, the switch and *Sign out of CareLink*. */
    val openCareLink: () -> Unit = {},
)

/**
 * Settings › Source for MiniMed (docs/51 "Android, Settings › Source › MiniMed"): *MiniMed Mobile* with the channel's
 * state in words (the checklist on its own), *Notification access* (*On* / *Off*, its page), *Checked with* (*Check
 * again*, or what failed with *Send report* and *Check for updates*), the way out of each state (*Open MiniMed Mobile*,
 * *Its notifications*, *Turn off* Developer options), *CareLink* (the second channel: *Signed in as …* with its state, or
 * *Add CareLink*; its page) and the sensor.
 */
@Composable
fun MiniMedSourceRows(
    page: MiniMedPage,
    now: Instant,
    actions: MiniMedSourceActions,
    modifier: Modifier = Modifier,
    careLink: CareLinkView? = null,
) = Column(modifier) {
    val reduced = LocalReducedMotion.current
    val version = page.versionName.orEmpty()
    SettingsGroup(title = stringResource(R.string.in_minimed_title)) {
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
                    "MiniMed Mobile",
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
                    NavigationRow(stringResource(DsR.string.ds_minimed_open), actions.openMiniMed, icon = DsR.drawable.ds_ic_open_in_new)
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
        NavigationRow(
            stringResource(R.string.in_minimed_access),
            actions.openAccess,
            summary = stringResource(if (page.access) R.string.in_minimed_on else R.string.in_minimed_off),
            icon = if (page.access) DsR.drawable.ds_ic_notifications else DsR.drawable.ds_ic_notifications_off,
            warning = !page.access,
        )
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
        careLink?.let { c ->
            val health = c.health
            val problem = c.username.isNotEmpty() && (c.signInAgain || (health != null && !health.fine))
            NavigationRow(
                stringResource(R.string.in_carelink_row),
                actions.openCareLink,
                summary =
                    when {
                        c.username.isEmpty() -> {
                            stringResource(R.string.in_carelink_add_text)
                        }

                        problem -> {
                            careLinkHealthText(
                                c,
                                if (c.signInAgain) OnlineHealth.SignedOut else health ?: OnlineHealth.Connecting,
                                now,
                            )
                        }

                        else -> {
                            stringResource(R.string.in_carelink_row_signed_in, c.username)
                        }
                    },
                icon = if (c.username.isEmpty()) DsR.drawable.ds_ic_add else DsR.drawable.ds_ic_cloud,
                warning = problem,
            )
        }
        NavigationRow(
            stringResource(R.string.in_minimed_sensor),
            actions.openSensor,
            summary = stringResource(R.string.in_minimed_sensor_summary),
            icon = SourceKind.Sensor.iconRes(),
        )
    }
}
