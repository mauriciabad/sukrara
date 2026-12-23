// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.dexcomshare

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.designsystem.icons.Service
import app.mauri.sukrara.designsystem.icons.ServiceIcon
import app.mauri.sukrara.designsystem.motion.LocalReducedMotion
import app.mauri.sukrara.designsystem.motion.Motion
import app.mauri.sukrara.designsystem.openWeb
import app.mauri.sukrara.designsystem.rows.InfoRow
import app.mauri.sukrara.designsystem.rows.NavigationRow
import app.mauri.sukrara.designsystem.rows.OpenRow
import app.mauri.sukrara.designsystem.rows.SettingsGroup
import app.mauri.sukrara.designsystem.source.iconRes
import app.mauri.sukrara.designsystem.source.onlineHealthText
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.ui.since
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** What Settings › Source's Dexcom Share rows can do. */
class DexcomShareSourceActions(
    /** The account, or *Sign in again*: setup's Connect step on its own. */
    val editAccount: () -> Unit = {},
    /** *Try again* now (offline, no answer, stopped). */
    val retry: () -> Unit = {},
    val signOut: () -> Unit = {},
    /** Settings › Sensor: which one, when it started and how long it lasts (Share says none of it). */
    val openSensor: () -> Unit = {},
)

/**
 * Settings › Source for Dexcom Share (docs/56 "States and exits"): the account (setup's Connect step changes it or signs
 * in again), the health in words with its one exit, the sensor as the person set it, and *Sign out*, confirmed (glucose
 * stops until a new sign-in). The password is never shown.
 */
@Composable
fun DexcomShareSourceRows(
    view: DexcomShareView,
    person: Person,
    now: Instant,
    actions: DexcomShareSourceActions,
    modifier: Modifier = Modifier,
) = Column(modifier) {
    val reduced = LocalReducedMotion.current
    val context = LocalContext.current
    var signingOut by rememberSaveable { mutableStateOf(false) }
    SettingsGroup(title = stringResource(R.string.in_dxs_title)) {
        NavigationRow(
            stringResource(R.string.in_llu_account),
            actions.editAccount,
            summary = view.name.ifEmpty { stringResource(R.string.in_llu_account_none) },
            leading = { ServiceIcon(Service.Dexcom) },
        )
        val health = if (view.signInAgain) OnlineHealth.SignedOut else view.health
        val readyAt =
            view.sensor
                ?.warmupEnd
                ?.takeIf { it.isAfter(now) }
                ?.let { ClockText.time(it.epochSecond) }
        // the state changes by itself as calls come back: cross-fades, and TalkBack hears it once
        AnimatedContent(
            health to onlineHealthText(health, view.newest, now, "Dexcom Share", SourceKind.DexcomShare, readyAt = readyAt),
            transitionSpec = { Motion.fadeThrough(reduced) },
            label = "dexcom-share-health",
        ) { (h, text) ->
            Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                when (h) {
                    OnlineHealth.SignedOut -> {
                        NavigationRow(
                            stringResource(DsR.string.ds_online_sign_in),
                            actions.editAccount,
                            summary = text,
                            icon = h.iconRes(),
                            warning = true,
                        )
                    }

                    // nothing new: that phone is the place to look, and once it is right nobody waits 5 minutes to see it
                    OnlineHealth.Unreachable, OnlineHealth.Offline, OnlineHealth.Stopped, OnlineHealth.NoNewReadings -> {
                        NavigationRow(
                            stringResource(DsR.string.ds_online_try_again),
                            actions.retry,
                            summary = text,
                            icon = h.iconRes(),
                            warning = h != OnlineHealth.NoNewReadings,
                        )
                    }

                    // asked to wait: no *Try again*, a try now makes the wait longer; a sensor warming up: when it's ready
                    OnlineHealth.RateLimited, OnlineHealth.WarmingUp -> {
                        InfoRow(stringResource(R.string.in_nss_status), summary = text, icon = h.iconRes())
                    }

                    // live, late, connecting: the page's *Last reading* says it already
                    else -> {
                        Unit
                    }
                }
            }
        }
        if (health == OnlineHealth.Unreachable) {
            OpenRow(
                stringResource(R.string.in_dxs_status_page),
                { context.openWeb(DEXCOM_STATUS) },
                icon = DsR.drawable.ds_ic_public,
            )
        }
        val sensor = view.sensor
        // someone else's: they started it, so there is nothing to say of it here
        if (person == Person.Yours || sensor != null) {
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
        }
    }
    if (view.name.isNotEmpty()) {
        SettingsGroup {
            NavigationRow(
                stringResource(R.string.in_dxs_sign_out),
                { signingOut = true },
                summary = stringResource(R.string.in_llu_sign_out_summary),
                icon = DsR.drawable.ds_ic_logout,
            )
        }
    }
    if (signingOut) {
        AlertDialog(
            onDismissRequest = { signingOut = false },
            title = { Text(stringResource(R.string.in_dxs_sign_out_title)) },
            text = { Text(stringResource(R.string.in_llu_sign_out_text)) },
            confirmButton = {
                TextButton({
                    signingOut = false
                    actions.signOut()
                }) { Text(stringResource(R.string.in_dxs_sign_out)) }
            },
            dismissButton = { TextButton({ signingOut = false }) { Text(stringResource(DsR.string.ds_cancel)) } },
        )
    }
}

/** Dexcom's own page about its servers: in the browser, only when the person taps it. */
private const val DEXCOM_STATUS = "https://status.dexcom.com"
