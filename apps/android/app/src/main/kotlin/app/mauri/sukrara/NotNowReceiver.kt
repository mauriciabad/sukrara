// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.mauri.sukrara.monitor.notify.NotificationGroups
import app.mauri.sukrara.monitor.notify.NotificationIds

/** *Not now* on *Ana allows you now*: the notification goes; the offer stays on home and in Settings › Source (#392). */
class NotNowReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) = NotificationGroups.cancel(context, NotificationIds.FOLLOWING, NotificationGroups.Group.INFO)

    companion object {
        fun intent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(context, 0, Intent(context, NotNowReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
    }
}
