// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.alerts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.time.Instant

/** The app's words for [MuteText], again when the language changes. */
@Composable
fun rememberAlertWords(): AlertWords {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(context, configuration) { AlertWords.of(context) }
}

/** [now] moved on to each minute a countdown ending at [until] shows ([MuteText.nextChangeAt]). */
@Composable
fun rememberCountdownNow(
    until: Instant?,
    now: () -> Instant,
): Instant {
    val currentNow by rememberUpdatedState(now)
    val ticking by produceState(now(), until) {
        while (true) {
            val n = currentNow()
            value = n
            val next = MuteText.nextChangeAt(until, n) ?: break
            delay((next.toEpochMilli() - n.toEpochMilli()).coerceAtLeast(1))
        }
    }
    return ticking
}
