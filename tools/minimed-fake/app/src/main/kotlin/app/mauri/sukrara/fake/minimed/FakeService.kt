// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.minimed

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/**
 * The ongoing foreground service that owns the status notification, as MiniMed Mobile's does. Each start is one
 * command (README.md): post a status, post it twice the way MiniMed sometimes does, or take it down.
 *   adb shell am start-foreground-service -n app.mauri.sukrara.fake.minimed/.FakeService --ei mgdl 137
 */
class FakeService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var last: FakeStatus? = null
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        FakeNotification.channels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacksAndMessages(null)
        val cmd = try {
            FakeCommand.from(intent?.extras)
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "refused: ${e.message}")
            null
        }
        when {
            cmd == null -> if (!foreground) quit()
            cmd.cancel -> quit()
            else -> {
                val before = last
                if (cmd.double && before != null) {
                    // docs/49: the old glucose with the new active insulin first, the new glucose a second later
                    post(before.copy(iob = cmd.status.iob, lang = cmd.status.lang))
                    handler.postDelayed({ post(cmd.status) }, DOUBLE_GAP_MS)
                } else {
                    post(cmd.status)
                }
                last = cmd.status
            }
        }
        return START_NOT_STICKY
    }

    private fun post(s: FakeStatus) {
        startForeground(FakeNotification.ID, FakeNotification.build(this, s), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        foreground = true
        running = true
        Log.i(TAG, "posted $s")
    }

    private fun quit() {
        if (!foreground) {
            // a service started in the foreground must show a notification before it stops, or Android kills the app
            startForeground(FakeNotification.CONTROL_ID, FakeNotification.control(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        last = null
        Log.i(TAG, "cancelled")
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        running = false
        super.onDestroy()
    }

    companion object {
        const val TAG = "MMFAKE"
        private const val DOUBLE_GAP_MS = 1000L

        /** Whether the service holds the notification now (the receiver then only forwards the command). */
        @Volatile
        var running = false
            private set
    }
}
