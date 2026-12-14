// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.fake.minimed

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Bundle
import android.util.Log
import android.widget.RemoteViews
import java.text.DateFormat
import java.util.Date

/**
 * A pump alert the way docs/49 lists MiniMed Mobile's (#288): an alerting post (not ongoing) on a high-importance
 * channel, the custom big view `alarm_alert_notification_big` filled by view id. Its header is the command's text
 * (`--es alert`), never a word of MiniMed's; `--ei alertId` picks the post (several at once), `--ez alertCancel` takes it
 * down.
 *   adb shell am broadcast -n app.mauri.sukrara.fake.minimed/.FakeReceiver --es alert "Some alert" --ei alertId 2
 */
object FakeAlert {
    const val CHANNEL = "PUMP_NOTIFICATIONS_FAKE"
    private const val DEFAULT_ID = 1001

    /** Whether [extras] is an alert command. */
    fun handles(extras: Bundle?): Boolean = extras?.containsKey("alert") == true || extras?.containsKey("alertCancel") == true

    fun run(
        ctx: Context,
        extras: Bundle,
    ) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, ctx.getString(R.string.fake_channel_alerts), NotificationManager.IMPORTANCE_HIGH),
        )
        val id = extras.getInt("alertId", DEFAULT_ID)
        if (extras.getBoolean("alertCancel", false)) {
            nm.cancel(id)
            Log.i(FakeService.TAG, "alert $id cancelled")
            return
        }
        val header = extras.getString("alert").orEmpty()
        val rv = RemoteViews(ctx.packageName, R.layout.alarm_alert_notification_big)
        rv.setTextViewText(R.id.notification_header, header)
        rv.setTextViewText(R.id.notification_detail, extras.getString("alertDetail").orEmpty())
        rv.setTextViewText(R.id.notification_time, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date()))
        rv.setTextViewText(R.id.notification_sg_value, extras.getString("alertSg").orEmpty())
        rv.setTextViewText(R.id.notification_sg_units, if (extras.containsKey("alertSg")) "mg/dL" else "")
        val n =
            Notification
                .Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_fake)
                .setCustomBigContentView(rv)
                .setCustomContentView(rv)
                .setWhen(System.currentTimeMillis())
                .build()
        nm.notify(id, n)
        Log.i(FakeService.TAG, "alert $id posted: $header")
    }
}
