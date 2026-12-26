// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.newsensor

import android.nfc.Tag
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import app.mauri.sukrara.core.data.nfc.ReaderMode
import app.mauri.sukrara.core.data.nfc.ReaderModeHost

/**
 * The Libre 3 scan's reader mode while [enabled] and the activity is resumed, through the activity's one owner
 * ([ReaderMode]): only sensors are looked for here (a pen held to the phone never cuts a scan), and when this leaves,
 * the activity looks for pens again if it did before.
 */
@Composable
fun NfcReaderMode(enabled: Boolean, onTag: (Tag) -> Unit) {
    val reader = (LocalActivity.current as? ReaderModeHost)?.readerMode ?: return
    val currentOnTag by rememberUpdatedState(onTag)
    DisposableEffect(reader, enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val search = ReaderMode.Search(ReaderMode.SENSOR, PRESENCE_CHECK_DELAY_MS) { tag -> currentOnTag(tag) }
        reader.page(search)
        onDispose { reader.leave(search) }
    }
}

/** The Libre 3 exchange is several commands long: a slow presence check keeps it from being cut off mid-way. */
private const val PRESENCE_CHECK_DELAY_MS = 1_000
