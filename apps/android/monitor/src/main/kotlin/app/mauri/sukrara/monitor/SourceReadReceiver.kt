// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.delay

/**
 * THE one exact alarm of what waits for something outside the phone ([app.mauri.sukrara.core.model.wake.Wakes]: the internet
 * sources' next calls, the followers' link, the sensor's reconnection; non-exported: only `AndroidAlarms.sourceRead` sets
 * it). Android keeps the phone awake until the broadcast ends: when the rounds did (9 s at most) and their readings
 * went on ([SETTLE_MS]). It stands in for the health check, which then needs no wake-up of its own.
 */
class SourceReadReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_READ) return
        runAsync(ACTION_READ) {
            val host = context.monitorHost
            host.awaitMonitor()
            val monitor = host.monitor
            if (MonitoringService.isRunning) {
                monitor.healthCheck.schedule()
                // the alert, the notification and the followers' copy of what came are on their way: not cut short by the sleep
                if (monitor.wakes.rang()) delay(SETTLE_MS)
            } else {
                // Android had stopped it: started again, its source asks at once
                monitor.healthCheck.onFire()
                delay(START_MS)
            }
        }
    }

    companion object {
        private const val SETTLE_MS = 2_000L
        private const val START_MS = 6_000L

        const val ACTION_READ = "app.mauri.sukrara.monitor.SOURCE_READ"
    }
}
