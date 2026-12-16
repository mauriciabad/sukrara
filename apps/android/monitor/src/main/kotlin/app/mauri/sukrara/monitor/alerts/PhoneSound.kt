// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager

/** How loud the phone was when an alert rang, for the diagnostic log: why the person may not have heard it. */
internal object PhoneSound {
    fun now(context: Context): String =
        runCatching {
            val audio = context.getSystemService(AudioManager::class.java)
            val mode =
                when (audio.ringerMode) {
                    AudioManager.RINGER_MODE_SILENT -> "phone on silent"
                    AudioManager.RINGER_MODE_VIBRATE -> "phone on vibrate"
                    else -> "phone not on silent"
                }
            val dnd = context.getSystemService(NotificationManager::class.java).currentInterruptionFilter
            listOfNotNull(
                volume(audio, AudioManager.STREAM_ALARM, "alarm"),
                volume(audio, AudioManager.STREAM_NOTIFICATION, "notification"),
                mode,
                "Do Not Disturb on".takeIf { dnd != NotificationManager.INTERRUPTION_FILTER_ALL },
            ).joinToString()
        }.getOrDefault("volume unknown")

    private fun volume(
        audio: AudioManager,
        stream: Int,
        name: String,
    ) = "$name volume ${audio.getStreamVolume(stream)} of ${audio.getStreamMaxVolume(stream)}"
}
