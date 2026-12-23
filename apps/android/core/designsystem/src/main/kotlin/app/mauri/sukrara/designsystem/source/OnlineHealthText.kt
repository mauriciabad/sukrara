// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.OnlineHealth
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.designsystem.agoText
import java.time.Instant

/**
 * THE words of an online source's health (contracts/sources/health.json), the same on home, Settings › Source and
 * setup's Connect step: what is happening and, when the person can do something, what. [host] names the site;
 * [kind] the source (a Nightscout site's uploader, or the Libre app behind LibreLinkUp, is where to look); [readyAt]
 * the source's sensor's warm-up end as a clock time (`ClockText`), null once it has passed (*almost ready*); [until]
 * LibreView's maintenance end as a clock time, null when not known.
 */
@Composable
fun onlineHealthText(
    health: OnlineHealth,
    newest: Instant?,
    now: Instant,
    host: String,
    kind: SourceKind = SourceKind.Nightscout,
    readyAt: String? = null,
    until: String? = null,
    /** CareLink's: since when nothing new came (the blank answer's last upload, as a clock time). */
    since: String? = null,
): String {
    val llu = kind == SourceKind.LibreLinkUp
    // the MiniMed source's CareLink channel: Medtronic's words (the Mac's CareLinkStatus)
    if (kind == SourceKind.MiniMed) careLinkText(health, since)?.let { return it }
    val ago = newest?.let { agoText(it, now) }
    if (kind == SourceKind.DexcomShare) dexcomShareText(health, ago)?.let { return it }
    return when (health) {
        OnlineHealth.Connecting -> {
            stringResource(R.string.ds_online_connecting)
        }

        OnlineHealth.Live -> {
            ago?.let { stringResource(R.string.ds_online_live, it) } ?: stringResource(R.string.ds_online_connecting)
        }

        OnlineHealth.Late -> {
            ago?.let { stringResource(R.string.ds_online_late, it) } ?: stringResource(R.string.ds_online_connecting)
        }

        OnlineHealth.NoNewReadings -> {
            ago?.let { stringResource(if (llu) R.string.ds_online_llu_no_new else R.string.ds_online_no_new, it) }
                ?: stringResource(if (llu) R.string.ds_online_llu_no_glucose else R.string.ds_online_no_glucose)
        }

        OnlineHealth.Offline -> {
            stringResource(R.string.ds_online_offline)
        }

        OnlineHealth.Unreachable -> {
            if (llu) stringResource(R.string.ds_online_llu_unreachable) else stringResource(R.string.ds_online_unreachable, host)
        }

        OnlineHealth.SignedOut -> {
            stringResource(if (llu) R.string.ds_online_llu_signed_out else R.string.ds_online_signed_out)
        }

        OnlineHealth.RateLimited -> {
            stringResource(if (llu) R.string.ds_online_llu_rate_limited else R.string.ds_online_rate_limited)
        }

        OnlineHealth.ActionNeeded -> {
            stringResource(R.string.ds_online_llu_terms)
        }

        OnlineHealth.NotShared -> {
            stringResource(R.string.ds_online_llu_not_shared)
        }

        OnlineHealth.Stopped -> {
            stringResource(R.string.ds_online_llu_stopped)
        }

        OnlineHealth.WarmingUp -> {
            readyAt?.let { stringResource(R.string.ds_online_warming_up, it) } ?: stringResource(R.string.ds_online_almost_ready)
        }

        OnlineHealth.Maintenance -> {
            until?.let { stringResource(R.string.ds_online_llu_maintenance_until, it) }
                ?: stringResource(R.string.ds_online_llu_maintenance)
        }
    }
}

/** CareLink's own words for [health] (null = the shared words). */
@Composable
private fun careLinkText(
    health: OnlineHealth,
    since: String?,
): String? =
    when (health) {
        OnlineHealth.NoNewReadings -> {
            since?.let { stringResource(R.string.ds_online_carelink_no_new, it) } ?: stringResource(R.string.ds_online_carelink_no_glucose)
        }

        OnlineHealth.SignedOut -> {
            stringResource(R.string.ds_online_carelink_signed_out)
        }

        OnlineHealth.Unreachable -> {
            stringResource(R.string.ds_online_carelink_unreachable)
        }

        OnlineHealth.RateLimited -> {
            stringResource(R.string.ds_online_carelink_rate_limited)
        }

        OnlineHealth.NotShared -> {
            stringResource(R.string.ds_online_carelink_not_shared)
        }

        OnlineHealth.ActionNeeded -> {
            stringResource(R.string.ds_online_carelink_whose)
        }

        OnlineHealth.Stopped, OnlineHealth.Maintenance -> {
            stringResource(R.string.ds_online_carelink_stopped)
        }

        OnlineHealth.WarmingUp -> {
            stringResource(R.string.ds_online_carelink_warming_up)
        }

        else -> {
            null
        }
    }

/** Dexcom Share's own words for [health] (null = the shared words): the wearer's phone and its app are where to look. */
@Composable
private fun dexcomShareText(
    health: OnlineHealth,
    ago: String?,
): String? =
    when (health) {
        OnlineHealth.NoNewReadings -> {
            ago?.let { stringResource(R.string.ds_online_dexcom_no_new, it) } ?: stringResource(R.string.ds_online_dexcom_no_glucose)
        }

        OnlineHealth.SignedOut -> {
            stringResource(R.string.ds_online_dexcom_signed_out)
        }

        OnlineHealth.Unreachable -> {
            stringResource(R.string.ds_online_dexcom_unreachable)
        }

        OnlineHealth.RateLimited -> {
            stringResource(R.string.ds_online_dexcom_rate_limited)
        }

        // Share has neither terms to accept nor people to pick, and no announced maintenance
        OnlineHealth.Stopped, OnlineHealth.ActionNeeded, OnlineHealth.NotShared, OnlineHealth.Maintenance -> {
            stringResource(R.string.ds_online_dexcom_stopped)
        }

        OnlineHealth.Connecting, OnlineHealth.Live, OnlineHealth.Late, OnlineHealth.Offline, OnlineHealth.WarmingUp -> {
            null
        }
    }

/** The health's mark: a link while readings come, an hourglass in a warm-up, a broken link or a key when they don't. */
@DrawableRes
fun OnlineHealth.iconRes(): Int =
    when (this) {
        OnlineHealth.Connecting, OnlineHealth.Live, OnlineHealth.Late -> R.drawable.ds_ic_public

        OnlineHealth.WarmingUp -> R.drawable.ds_ic_hourglass_top

        // a scheduled pause, not a broken link
        OnlineHealth.Maintenance -> R.drawable.ds_ic_schedule

        OnlineHealth.SignedOut, OnlineHealth.ActionNeeded -> R.drawable.ds_ic_key

        OnlineHealth.Offline -> R.drawable.ds_ic_public_off

        OnlineHealth.NoNewReadings, OnlineHealth.Unreachable, OnlineHealth.RateLimited, OnlineHealth.NotShared,
        OnlineHealth.Stopped,
        -> R.drawable.ds_ic_link_off
    }
