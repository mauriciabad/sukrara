// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.time

import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.mauri.sukrara.core.model.DurationWords
import app.mauri.sukrara.core.model.Durations
import java.util.Locale
import android.icu.text.MeasureFormat as IcuMeasureFormat

/**
 * A length in full words for TalkBack ("15 minutes", "1 hour", "1 hour, 30 minutes"; Spanish "15 minutos", "1 hora"):
 * the platform's wide unit names, so a compact "15m" on screen is never read as metres.
 */
fun spokenLength(
    minutes: Int,
    locale: Locale,
): String {
    val m = minutes.coerceAtLeast(0)
    val format = IcuMeasureFormat.getInstance(locale, IcuMeasureFormat.FormatWidth.WIDE)
    val h = m / 60
    val rest = m % 60
    return when {
        h == 0 -> format.format(Measure(rest, MeasureUnit.MINUTE))
        rest == 0 -> format.format(Measure(h, MeasureUnit.HOUR))
        else -> format.formatMeasures(Measure(h, MeasureUnit.HOUR), Measure(rest, MeasureUnit.MINUTE))
    }
}

/** [spokenLength] in the app's current language. */
@Composable
fun spokenLength(minutes: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    return remember(minutes, locale) { spokenLength(minutes, locale) }
}

/**
 * THE row of lengths side by side (#181: "(5m) (15m) (30m) (1h)", so more fit on one line): one M3 filter chip per
 * length in the card's compact words ([Durations.compact]: "5m", "1h", "1h 30m"; Spanish "5 min", "1 h": "m" is the
 * metre there), TalkBack hearing the full words ([spokenLength]). [selected] marks the chosen length (null = these
 * are actions, none chosen); the caller gives the haptic its pick deserves. Wraps to a second line when they don't fit (large fonts).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LengthChips(
    minutes: List<Int>,
    words: DurationWords,
    onPick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    selected: Int? = null,
) {
    FlowRow(
        modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (m in minutes) {
            val spoken = spokenLength(m)
            FilterChip(
                selected = m == selected,
                onClick = { onPick(m) },
                label = { Text(Durations.compact(m.toLong(), words), maxLines = 1) },
                modifier = Modifier.semantics { contentDescription = spoken }.testTag("length-$m"),
            )
        }
    }
}
