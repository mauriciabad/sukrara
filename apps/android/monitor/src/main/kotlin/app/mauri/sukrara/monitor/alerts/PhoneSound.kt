// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.provider.Settings

/** How loud the phone was when an alert rang, for the diagnostic log: why the person may not have heard it. */
internal object PhoneSound {
    /**
     * Ring, vibrate or silent, as Android's own notifications go by it. While Do Not Disturb is on Android tells every app that the phone
     * is on silent, also when it rings (`ZenModeHelper.RingerModeDelegate`, Android 13 to 17); what is really set is in
     * [Settings.Global.MODE_RINGER] (*Alarms only* sets it to silent itself). Where a phone doesn't say: it rings unless the notification
     * volume is 0, as Android puts it on silent and vibrate.
     */
    fun ringer(context: Context): Int {
        val audio = context.getSystemService(AudioManager::class.java)
        val told = runCatching { audio.ringerMode }.getOrDefault(AudioManager.RINGER_MODE_NORMAL)
        if (told != AudioManager.RINGER_MODE_SILENT || runCatching { dndOff(context) }.getOrDefault(false)) return told
        val settings = context.contentResolver
        val set = runCatching { Settings.Global.getInt(settings, Settings.Global.MODE_RINGER, UNKNOWN) }.getOrDefault(UNKNOWN)
        return when {
            set != UNKNOWN -> set
            runCatching { audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) }.getOrDefault(0) != 0 -> AudioManager.RINGER_MODE_NORMAL
            else -> told
        }
    }

    private fun dndOff(context: Context) =
        context.getSystemService(NotificationManager::class.java).currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL

    fun now(context: Context): String =
        runCatching {
            val audio = context.getSystemService(AudioManager::class.java)
            val mode =
                when (ringer(context)) {
                    AudioManager.RINGER_MODE_SILENT -> "phone on silent"
                    AudioManager.RINGER_MODE_VIBRATE -> "phone on vibrate"
                    else -> "phone not on silent"
                }
            listOfNotNull(
                volume(audio, AudioManager.STREAM_ALARM, "alarm"),
                volume(audio, AudioManager.STREAM_NOTIFICATION, "notification"),
                mode,
                "Do Not Disturb on".takeIf { !dndOff(context) },
            ).joinToString()
        }.getOrDefault("volume unknown")

    private fun volume(
        audio: AudioManager,
        stream: Int,
        name: String,
    ) = "$name volume ${audio.getStreamVolume(stream)} of ${audio.getStreamMaxVolume(stream)}"

    private const val UNKNOWN = -1
}
