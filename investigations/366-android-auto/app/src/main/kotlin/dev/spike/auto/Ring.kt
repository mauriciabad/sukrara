// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * What of an alert is heard while Android Auto is connected (#372)? A notification whose channel sounds as an alarm or as
 * a notification, and the same sound played by the app itself.
 */
object Ring {
    private var player: MediaPlayer? = null
    private var id = 40

    private fun usage(alarm: Boolean) =
        AudioAttributes
            .Builder()
            .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    private fun sound(context: Context): Uri? =
        RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getValidRingtoneUri(context)

    fun post(
        context: Context,
        alarm: Boolean,
    ) {
        val m = context.getSystemService(NotificationManager::class.java)
        val channel = if (alarm) "ring_alarm" else "ring_notification"
        m.createNotificationChannel(
            NotificationChannel(channel, "Ring as $channel", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(sound(context), usage(alarm))
                enableVibration(true)
            },
        )
        val n =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_drop)
                .setContentTitle("Test alert (demo)")
                .setContentText(channel)
                .setCategory(if (alarm) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
                .build()
        m.notify(++id, n)
        Log.i(TAG, "ring: posted $id in $channel, sound=${sound(context)}")
    }

    /** Six seconds of the alarm sound at alarm volume, by the app itself. */
    fun play(context: Context) {
        player?.release()
        player =
            MediaPlayer().apply {
                setAudioAttributes(usage(alarm = true))
                setDataSource(context, sound(context)!!)
                isLooping = true
                prepare()
                start()
            }
        Log.i(TAG, "ring: playing ${sound(context)} for 6 s")
        android.os.Handler(context.mainLooper).postDelayed({
            player?.release()
            player = null
        }, 6000)
    }
}
