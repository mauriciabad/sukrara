// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.ui

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.graph.ClockText
import app.mauri.sukrara.integrations.R
import app.mauri.sukrara.integrations.upload.UploadStatus
import java.time.Duration
import java.time.Instant
import app.mauri.sukrara.core.designsystem.R as DsR

/** "5 min ago" in the phone's language; under a minute *just now*, never "0 minutes ago". */
@Composable
fun ago(
    at: Instant,
    now: Instant,
): String =
    if (Duration.between(at, now) < Duration.ofMinutes(1)) {
        stringResource(DsR.string.ds_online_just_now)
    } else {
        DateUtils.getRelativeTimeSpanString(at.toEpochMilli(), now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS).toString()
    }

/** "14:05" within the last 12 hours, else the date and time ("Nov 12, 14:05"), as home says when a silence began. */
@Composable
fun since(
    at: Instant,
    now: Instant,
): String {
    if (Duration.between(at, now) < Duration.ofHours(12)) return ClockText.time(at.epochSecond)
    val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
    return DateUtils.formatDateTime(LocalContext.current, at.toEpochMilli(), flags)
}

/** A day with its year, *3 Mar 2025* in the phone's language: how far back a read-back of years got. */
@Composable
fun dayWithYear(at: Instant): String =
    DateUtils.formatDateTime(
        LocalContext.current,
        at.toEpochMilli(),
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
    )

/** What [UploadStatus.Behind] adds after "since …": the reason, or that it is tried again by itself. */
@Composable
fun behindWhy(status: UploadStatus.Behind): String = stringResource(status.why?.text ?: R.string.in_status_retrying)

/** One upload's state in words, the same on every upload page and in Share with apps. */
@Composable
fun uploadStatusText(
    status: UploadStatus,
    now: Instant,
): String =
    when (status) {
        UploadStatus.Off -> stringResource(R.string.in_status_off)
        UploadStatus.Setup -> stringResource(R.string.in_status_setup)
        UploadStatus.AuthFailed -> stringResource(R.string.in_status_auth)
        UploadStatus.CredentialUnreadable -> stringResource(R.string.in_status_unreadable)
        is UploadStatus.Paused -> stringResource(R.string.in_status_paused, status.other)
        UploadStatus.Waiting -> stringResource(R.string.in_status_waiting)
        is UploadStatus.Ok -> pluralStringResource(R.plurals.in_status_ok, status.count, ago(status.at, now), status.count)
        is UploadStatus.Failing -> stringResource(R.string.in_status_failing, stringResource(status.why.text))
        is UploadStatus.Behind -> stringResource(R.string.in_status_behind, since(status.since, now), behindWhy(status))
        UploadStatus.SameAsSource -> stringResource(R.string.in_status_same_as_source)
        UploadStatus.OfficialAppUploads -> stringResource(R.string.in_status_official_app_uploads)
        is UploadStatus.LibreAppStopped -> stringResource(R.string.in_status_libre_app_stopped, since(status.since, now))
    }
