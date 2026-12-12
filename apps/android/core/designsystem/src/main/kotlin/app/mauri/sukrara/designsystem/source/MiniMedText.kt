// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind

/**
 * THE words of MiniMed's notification channel (docs/51 "States and exits", contracts/sources/minimed/health.json), the
 * same on home, Settings › Source and setup's *Read MiniMed Mobile*: what is happening, in a sentence. Times come as
 * clock times (`ClockText`): [since] when the state began (the pump out of range since), [lastPost] MiniMed's newest
 * post, [ago] the newest reading's age (*2 min ago*); [message] is MiniMed's own words, quoted as it shows them;
 * [version] MiniMed Mobile's version (*3.5.0*).
 */
@Composable
fun miniMedStateText(
    channel: MiniMedChannelState,
    since: String? = null,
    lastPost: String? = null,
    ago: String? = null,
    message: String? = null,
    messageKind: MiniMedMessageKind? = null,
    version: String? = null,
): String =
    when (channel) {
        MiniMedChannelState.AccessNeeded -> {
            stringResource(R.string.ds_minimed_access)
        }

        MiniMedChannelState.AppMissing -> {
            stringResource(R.string.ds_minimed_missing)
        }

        MiniMedChannelState.AppChanged -> {
            stringResource(R.string.ds_minimed_changed, version ?: "")
        }

        MiniMedChannelState.NotPosting -> {
            lastPost?.let { stringResource(R.string.ds_minimed_quiet, it) } ?: stringResource(R.string.ds_minimed_quiet_never)
        }

        MiniMedChannelState.PumpOutOfRange -> {
            since?.let { stringResource(R.string.ds_minimed_out_of_range_since, it) } ?: stringResource(R.string.ds_minimed_out_of_range)
        }

        MiniMedChannelState.NotRecognised -> {
            lastPost?.let { stringResource(R.string.ds_minimed_not_recognised, it) }
                ?: stringResource(R.string.ds_minimed_not_recognised_now)
        }

        MiniMedChannelState.WarmingUp -> {
            stringResource(R.string.ds_minimed_warming)
        }

        MiniMedChannelState.NoReading -> {
            if (message != null && messageKind != MiniMedMessageKind.WarmUp) {
                stringResource(R.string.ds_minimed_says, message)
            } else {
                stringResource(R.string.ds_minimed_no_reading)
            }
        }

        MiniMedChannelState.Live -> {
            ago?.let { stringResource(R.string.ds_online_live, it) } ?: stringResource(R.string.ds_minimed_waiting)
        }
    }
