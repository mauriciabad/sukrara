// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem

import android.icu.text.DisplayContext
import android.icu.text.RelativeDateTimeFormatter
import android.icu.text.RelativeDateTimeFormatter.Direction
import android.icu.text.RelativeDateTimeFormatter.RelativeUnit
import android.icu.util.ULocale
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.mauri.sukrara.core.designsystem.R
import java.time.Duration
import java.time.Instant

/**
 * How long ago [at] was, as it reads inside a sentence (*last reading 5 minutes ago*, *hace 5 minutos*); under a minute
 * *just now*, never "0 minutes ago".
 */
@Composable
fun agoText(
    at: Instant,
    now: Instant,
): String = if (Duration.between(at, now).toMinutes() < 1) stringResource(R.string.ds_online_just_now) else relativeTime(at, now)

/**
 * *5 minutes ago*, *hace 5 minutos*: never a capital, which `DateUtils` puts first in Spanish as if the sentence began there
 * (*su última lectura fue Hace 1 hora*). From a week on, its date.
 */
internal fun relativeTime(
    at: Instant,
    now: Instant,
): String {
    val min = Duration.between(at, now).toMinutes()
    val (count, unit) =
        when {
            min < MIN_PER_H -> min to RelativeUnit.MINUTES
            min < MIN_PER_DAY -> min / MIN_PER_H to RelativeUnit.HOURS
            min < 7 * MIN_PER_DAY -> min / MIN_PER_DAY to RelativeUnit.DAYS
            else -> return DateUtils.getRelativeTimeSpanString(at.toEpochMilli(), now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS).toString()
        }
    return RelativeDateTimeFormatter
        .getInstance(ULocale.getDefault(), null, RelativeDateTimeFormatter.Style.LONG, DisplayContext.CAPITALIZATION_FOR_MIDDLE_OF_SENTENCE)
        .format(count.toDouble(), Direction.LAST, unit)
}

private const val MIN_PER_H = 60L
private const val MIN_PER_DAY = 1440L
