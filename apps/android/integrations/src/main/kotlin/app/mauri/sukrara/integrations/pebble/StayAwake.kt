// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.pebble

import android.content.Context
import android.os.PowerManager

/** The phone doesn't sleep until the answer is closed, nor after [AWAKE_MS] if nobody does: an alert is on its way to the watch. */
internal fun stayAwake(context: Context): AutoCloseable {
    val lock = context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sukrara:wrist")
    // let go by itself first, it may still be closed
    lock.setReferenceCounted(false)
    lock.acquire(AWAKE_MS)
    return AutoCloseable { runCatching { lock.release() } }
}

/** Longer than any step of a ring's way takes (docs/68: 20 s until the watch has answered, and 5 to ask what is connected). */
private const val AWAKE_MS = 30_000L
