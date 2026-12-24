// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package dev.spike.auto

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRouting
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * What of an alert is heard while Android Auto is connected (#372)? A notification whose channel sounds with [Use], the
 * same sound played by the app itself, and a vibration of the app's own.
 */
object Ring {
    /** What the sound says it is: where Android sends it, at which volume, and what may mute it. */
    enum class Use(
        val audio: Int,
        val touch: Int,
    ) {
        ALARM(AudioAttributes.USAGE_ALARM, VibrationAttributes.USAGE_ALARM),
        NOTIFICATION(AudioAttributes.USAGE_NOTIFICATION, VibrationAttributes.USAGE_NOTIFICATION),
        EVENT(AudioAttributes.USAGE_NOTIFICATION_EVENT, VibrationAttributes.USAGE_NOTIFICATION),
        RINGTONE(AudioAttributes.USAGE_NOTIFICATION_RINGTONE, VibrationAttributes.USAGE_RINGTONE),
        ASSISTANCE(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION, VibrationAttributes.USAGE_COMMUNICATION_REQUEST),
        GUIDANCE(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, VibrationAttributes.USAGE_ACCESSIBILITY),
        ACCESSIBILITY(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY, VibrationAttributes.USAGE_ACCESSIBILITY),
        MEDIA(AudioAttributes.USAGE_MEDIA, VibrationAttributes.USAGE_MEDIA),
    }

    /** Asking the others to be quieter, or to stop, while it sounds. */
    enum class Focus(
        val gain: Int,
    ) {
        NONE(0),
        DUCK(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK),
        PAUSE(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT),
    }

    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var bed: MediaPlayer? = null
    private var held: AudioFocusRequest? = null
    private var id = 40

    private fun usage(use: Use) =
        AudioAttributes
            .Builder()
            .setUsage(use.audio)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    internal fun sound(context: Context): Uri? =
        RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getValidRingtoneUri(context)

    /**
     * [insist]: it repeats until it is taken down, to see what a connection does to a ring that is sounding.
     * [again]: a new post of the last one, as a repeated alert is.
     */
    fun post(
        context: Context,
        use: Use,
        insist: Boolean,
        again: Boolean,
    ) {
        val m = context.getSystemService(NotificationManager::class.java)
        val channel = "ring_own_${use.name.lowercase()}"
        m.createNotificationChannel(
            NotificationChannel(channel, "Ring as $channel", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(RingSound.uri(channel), usage(use))
                enableVibration(true)
            },
        )
        val n =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_drop)
                .setContentTitle("Test alert (demo)")
                .setContentText(channel)
                .setCategory(if (use == Use.ALARM) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
                .build()
        if (insist) n.flags = n.flags or Notification.FLAG_INSISTENT
        m.notify(if (again) id else ++id, n)
        Log.i(TAG, "ring: posted $id in $channel insist=$insist car=${Lab.car}")
    }

    /** The alarm sound for [secs] seconds, by the app itself. */
    fun play(
        context: Context,
        use: Use,
        secs: Int,
        focus: Focus,
    ) {
        stop(context)
        val audio = context.getSystemService(AudioManager::class.java)
        if (focus != Focus.NONE) {
            val r = AudioFocusRequest.Builder(focus.gain).setAudioAttributes(usage(use)).build()
            held = r
            Log.i(TAG, "ring: focus $focus answered ${audio.requestAudioFocus(r)} (1 = granted)")
        }
        val p = MediaPlayer()
        player = p
        p.setAudioAttributes(usage(use))
        p.setDataSource(context, sound(context)!!)
        p.isLooping = true
        p.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { routed(it, "changed") }, main)
        p.setOnErrorListener { _, what, extra ->
            Log.w(TAG, "ring: player error $what $extra")
            false
        }
        p.prepare()
        p.start()
        val stream = usage(use).volumeControlStream
        Log.i(
            TAG,
            "ring: playing as $use for $secs s, stream=$stream volume=${audio.getStreamVolume(stream)}/${audio.getStreamMaxVolume(stream)} " +
                "muted=${audio.isStreamMute(stream)} ringer=${audio.ringerMode} mode=${audio.mode} car=${Lab.car}",
        )
        main.postDelayed({ if (player === p) routed(p, "after 1 s, playing=${p.isPlaying}") }, 1000)
        main.postDelayed({ if (player === p) stop(context) }, secs * 1000L)
    }

    private fun routed(
        r: AudioRouting,
        why: String,
    ) {
        val d = r.routedDevice
        Log.i(TAG, "ring: routed $why: type=${d?.type} name=${d?.productName} address=${d?.address}")
    }

    /** The app's own vibration, five times half a second. */
    fun vibrate(
        context: Context,
        use: Use,
    ) {
        val v = context.getSystemService(VibratorManager::class.java).defaultVibrator
        v.vibrate(
            VibrationEffect.createWaveform(longArrayOf(0, 500, 300, 500, 300, 500, 300, 500, 300, 500), -1),
            VibrationAttributes.createForUsage(use.touch),
        )
        Log.i(TAG, "ring: vibrating as $use, vibrator=${v.hasVibrator()} car=${Lab.car}")
    }

    /** Another app's music that is really heard, for [secs] seconds: what does an alert do to it? */
    fun music(
        context: Context,
        secs: Int,
    ) {
        bed?.release()
        bed = null
        if (secs <= 0) return
        val p = MediaPlayer()
        bed = p
        p.setAudioAttributes(usage(Use.MEDIA))
        p.setDataSource(context, sound(context)!!)
        p.isLooping = true
        p.prepare()
        p.start()
        Log.i(TAG, "ring: music for $secs s")
        main.postDelayed({ if (bed === p) music(context, 0) }, secs * 1000L)
    }

    fun stop(context: Context) {
        player?.release()
        player = null
        held?.let { context.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        held = null
    }

    /** Everything that rings ends, its notifications too. */
    fun clear(context: Context) {
        stop(context)
        val m = context.getSystemService(NotificationManager::class.java)
        m.activeNotifications.filter { it.id > 40 }.forEach { m.cancel(it.id) }
        Log.i(TAG, "ring: cleared")
    }
}
