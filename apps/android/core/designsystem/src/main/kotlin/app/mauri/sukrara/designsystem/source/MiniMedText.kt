// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.source

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.intl.LocaleList
import app.mauri.sukrara.core.designsystem.R
import app.mauri.sukrara.core.model.minimed.MiniMedChannelState
import app.mauri.sukrara.core.model.minimed.MiniMedMessageKind

/**
 * THE words of MiniMed's notification channel (docs/51 "States and exits", contracts/sources/minimed/health.json), the
 * same on home, Settings › Source and setup's *Read MiniMed Mobile*: what is happening, in a sentence. Times come as
 * clock times (`ClockText`): [since] when the state began (the pump out of range since), [lastPost] MiniMed's newest
 * post, [ago] the newest reading's age (*2 min ago*); [message] is MiniMed's own words, quoted as it shows them, in the
 * language [messageLang] (a locale span: TalkBack reads them in MiniMed's language, the rest in Sukrara's); [version]
 * MiniMed Mobile's version (*3.5.0*).
 */
@Composable
fun miniMedStateText(
    channel: MiniMedChannelState,
    since: String? = null,
    lastPost: String? = null,
    ago: String? = null,
    message: String? = null,
    messageKind: MiniMedMessageKind? = null,
    messageLang: String? = null,
    version: String? = null,
): AnnotatedString {
    if (channel == MiniMedChannelState.NoReading && message != null && messageKind != MiniMedMessageKind.WarmUp) {
        return quoted(stringResource(R.string.ds_minimed_says, message), message, messageLang)
    }
    val text =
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
                lastPost?.let { stringResource(R.string.ds_minimed_quiet, it) }
                    ?: stringResource(R.string.ds_minimed_quiet_never)
            }

            MiniMedChannelState.PumpOutOfRange -> {
                since?.let { stringResource(R.string.ds_minimed_out_of_range_since, it) }
                    ?: stringResource(R.string.ds_minimed_out_of_range)
            }

            MiniMedChannelState.NotRecognised -> {
                lastPost?.let { stringResource(R.string.ds_minimed_not_recognised, it) }
                    ?: stringResource(R.string.ds_minimed_not_recognised_now)
            }

            MiniMedChannelState.WarmingUp -> {
                stringResource(R.string.ds_minimed_warming)
            }

            MiniMedChannelState.NoReading -> {
                stringResource(R.string.ds_minimed_no_reading)
            }

            MiniMedChannelState.Live -> {
                ago?.let { stringResource(R.string.ds_online_live, it) }
                    ?: stringResource(R.string.ds_minimed_waiting)
            }
        }
    return AnnotatedString(text)
}

/** [text] with [message] in it marked as said in [lang] (null = Sukrara's language). */
private fun quoted(
    text: String,
    message: String,
    lang: String?,
): AnnotatedString {
    val at = text.indexOf(message)
    if (lang == null || at < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(localeList = LocaleList(lang)), at, at + message.length)
    }
}
