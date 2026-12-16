// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * The exact alarm of a source's next call (non-exported: only `AndroidAlarms.sourceRead` sets it). A coroutine's delay
 * stops while the phone sleeps, so without it a 5-minute source answered every 20 minutes or later (#315). Android
 * keeps the phone awake until the broadcast ends, which is when the call did (9 s at most).
 */
class SourceReadReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_READ) return
        runAsync(ACTION_READ) {
            val host = context.monitorHost
            host.awaitReady()
            host.readSource()
        }
    }

    companion object {
        const val ACTION_READ = "app.mauri.sukrara.monitor.SOURCE_READ"
    }
}
