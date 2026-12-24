// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.MonitoringService
import app.mauri.sukrara.monitor.notify.SoundGap
import app.mauri.sukrara.monitor.readiness.NotificationCooldown
import kotlin.math.pow

/**
 * [RingPhone] on Android. Sukrara's own ring is always `USAGE_ALARM`, also for an alert set to notification volume (as quiet as
 * that one then, [scale]): what asks Android to silence notifications (Android Auto: `HINT_HOST_DISABLE_NOTIFICATION_EFFECTS`)
 * silences every sound and vibration of a notification's usage, an app's own too (`ZenModeHelper.applyRestrictions`), and
 * Android 17 lets an app sound from the background only like this (a foreground service, and `USE_EXACT_ALARM`:
 * https://developer.android.com/about/versions/17/changes/bg-audio). The phone's own speaker plays it, whatever else does.
 */
class AndroidRingPhone(
    private val ctx: Context,
    /** *Vibrate only when unlocked* is on, as Android or the person says ([NotificationCooldown.appPlays]). */
    private val onlyVibratesUnlocked: () -> Boolean = { false },
    /** *No sound* is chosen in Sukrara for this alert: its channel plays a silent file, which no music should stop for. */
    private val noSound: (AlertKind) -> Boolean = { false },
) : RingPhone {
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val audio get() = ctx.getSystemService(AudioManager::class.java)
    private val vibrator get() = ctx.getSystemService(VibratorManager::class.java).defaultVibrator
    private val main = Handler(Looper.getMainLooper())

    // the phone may fall asleep between the post and the proof; let go by itself
    private val awake =
        runCatching {
            ctx
                .getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sukrara:ring")
                .apply { setReferenceCounted(false) }
        }.getOrNull()

    private class Playing(
        val player: MediaPlayer?,
        val focus: AudioFocusRequest?,
        val vibrates: Boolean,
    )

    private var playing: Playing? = null

    override fun facts(
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
    ): RingFacts {
        runCatching { awake?.acquire(AWAKE_MS) }
        val channel = nm.getNotificationChannel(channelId) ?: return RingFacts(kind, alarm, phone = PhoneSound.now(ctx))
        val mode = audio.ringerMode
        val usage = channel.audioAttributes?.usage
        val stream = if (usage == AudioAttributes.USAGE_ALARM) AudioManager.STREAM_ALARM else AudioManager.STREAM_NOTIFICATION
        val through =
            nm.areNotificationsEnabled() && groupOn(channel) && channel.importance >= NotificationManager.IMPORTANCE_DEFAULT &&
                dndLetsThrough(AlertCategory.Dnd.of(nm), alarm, channel.canBypassDnd())
        val loud = audio.getStreamVolume(stream) > 0 && (stream == AudioManager.STREAM_ALARM || mode == AudioManager.RINGER_MODE_NORMAL)
        val asksUs = channel.sound?.authority == AlertChannels.soundUri(ctx, kind).authority
        val sound = channel.sound != null && channel.sound != Uri.EMPTY && !(asksUs && noSound(kind))
        return RingFacts(
            kind = kind,
            alarm = alarm,
            sounds = through && sound && loud,
            vibrates = through && channel.shouldVibrate() && mode != AudioManager.RINGER_MODE_SILENT,
            sound = channel.sound,
            vibration = channel.vibrationEffect,
            asksUs = asksUs,
            usage = usage,
            phone = PhoneSound.now(ctx),
        )
    }

    private fun groupOn(channel: NotificationChannel) = channel.group?.let { nm.getNotificationChannelGroup(it)?.isBlocked } != true

    override fun playing(usage: Int): Int = audio.activePlaybackConfigurations.count { it.audioAttributes.usage == usage }

    override fun silencer(): Silencer? =
        when {
            inCall() -> Silencer.CALL
            inCar() -> Silencer.CAR
            NotificationCooldown.userPresent(ctx) && runCatching(onlyVibratesUnlocked).getOrDefault(false) -> Silencer.UNLOCKED
            else -> null
        }

    /**
     * A phone call, or an internet call that somebody is on. An app that left the phone in that mode without a call (some do)
     * makes Android quiet too, and an alert must not be quiet for it.
     */
    private fun inCall(): Boolean =
        when (audio.mode) {
            AudioManager.MODE_NORMAL -> false
            AudioManager.MODE_IN_COMMUNICATION -> talking()
            else -> true
        }

    private fun talking() =
        audio.activeRecordingConfigurations.isNotEmpty() || playing(AudioAttributes.USAGE_VOICE_COMMUNICATION) > 0

    /** What Android Auto says of itself to any app (`androidx.car.app.connection.CarConnection`): 2 = on a car's screen. */
    private fun inCar(): Boolean =
        runCatching {
            ctx.contentResolver.query(CAR.toUri(), arrayOf(CAR_STATE), null, null, null)?.use {
                it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(CAR_STATE)) == CAR_PROJECTION
            }
        }.getOrNull() == true

    /** Without a foreground service Android 17 plays an app's sound without sounding, and says nothing. */
    override fun audible(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN || MonitoringService.isRunning

    @Synchronized
    override fun play(
        ring: RingFacts,
        sound: Boolean,
        vibrate: Boolean,
        inCall: Boolean,
        heard: () -> Unit,
    ): Boolean {
        stop()
        val player =
            if (sound) {
                val volume = if (inCall) IN_CALL_VOLUME else scale(ring)
                start(ring.sound ?: AlertChannels.soundUri(ctx, ring.kind), volume, heard)
                    ?: start(Settings.System.DEFAULT_NOTIFICATION_URI, volume, heard)
            } else {
                null
            }
        // the music would go on in the car while the phone rings beside it: an alarm asks it to stop for its few seconds, any other
        // alert to go down, as Android's own sounds do. Given back as the ring ends ([end]). In a call the call keeps it
        val focus = if (player != null && !inCall) focus(ring.alarm) else null
        val vibrated =
            vibrate &&
                runCatching {
                    vibrator.vibrate(
                        ring.vibration ?: AlertHaptics.effect(ctx, ring.kind),
                        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
                    )
                }.isSuccess
        val now = Playing(player, focus, vibrated)
        playing = now
        SoundGap.shared.alertRang()
        main.postDelayed({ over(now) }, if (inCall) IN_CALL_MS else LiveNotification.RING_WINDOW_MS)
        return if (sound) player != null else vibrated
    }

    private fun start(
        sound: Uri,
        volume: Float,
        heard: () -> Unit,
    ): MediaPlayer? {
        val p = MediaPlayer()
        return runCatching {
            p.setAudioAttributes(AlertChannels.audioAttributes(alarm = true))
            p.setDataSource(ctx, sound)
            p.setVolume(volume, volume)
            p.setOnCompletionListener {
                heard()
                over(it)
            }
            p.setOnErrorListener { mp, _, _ ->
                over(mp)
                true
            }
            p.prepare()
            p.start()
            p
        }.onFailure {
            Log.w(TAG, "own ring: ${it.javaClass.simpleName}")
            runCatching { p.release() }
        }.getOrNull()
    }

    private fun focus(alarm: Boolean): AudioFocusRequest? =
        runCatching {
            val gain = if (alarm) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            AudioFocusRequest
                .Builder(gain)
                .setAudioAttributes(AlertChannels.audioAttributes(alarm = true))
                .setOnAudioFocusChangeListener({ }, main)
                .build()
                .also { audio.requestAudioFocus(it) }
        }.getOrNull()

    /**
     * How loud on the alarm volume a [ring] is that belongs on the notification volume: the difference of the two as the
     * phone's speaker plays them. Never louder than the alarm volume.
     */
    private fun scale(ring: RingFacts): Float {
        if (ring.usage == AudioAttributes.USAGE_ALARM || (ring.usage == null && ring.alarm)) return 1f
        return runCatching {
            fun db(stream: Int) = audio.getStreamVolumeDb(stream, audio.getStreamVolume(stream), AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
            volumeFor(db(AudioManager.STREAM_NOTIFICATION), db(AudioManager.STREAM_ALARM))
        }.getOrDefault(1f)
    }

    @Synchronized
    private fun over(player: MediaPlayer) {
        playing?.takeIf { it.player === player }?.let { end(it, vibration = false) }
    }

    @Synchronized
    private fun over(which: Playing) {
        if (playing === which) end(which, vibration = false)
    }

    @Synchronized
    override fun stop() {
        playing?.let { end(it, vibration = true) }
    }

    private fun end(
        p: Playing,
        vibration: Boolean,
    ) {
        playing = null
        runCatching { p.player?.release() }
        runCatching { p.focus?.let(audio::abandonAudioFocusRequest) }
        if (vibration && p.vibrates) runCatching { vibrator.cancel() }
    }

    companion object {
        private const val TAG = "Sukrara.alerts"

        /** Longer than a post and its proof take. */
        private const val AWAKE_MS = 15_000L

        /** In a call the sound may come out at the ear: as quiet as Android's own Clock then (`AsyncRingtonePlayer`), and short. */
        const val IN_CALL_VOLUME = 0.125f
        const val IN_CALL_MS = 2_500L

        private const val CAR = "content://androidx.car.app.connection"
        private const val CAR_STATE = "CarConnectionState"
        private const val CAR_PROJECTION = 2

        /** The player's volume (0 to 1) that makes [alarmDb] sound like [wantedDb]. */
        fun volumeFor(
            wantedDb: Float,
            alarmDb: Float,
        ): Float = 10f.pow((wantedDb - alarmDb) / 20f).takeIf { it.isFinite() }?.coerceIn(0.05f, 1f) ?: 1f

        /**
         * Whether Do Not Disturb lets this alert's sound through, as Android decides it for the notification
         * ([AlertCategory]): off lets everything; *Alarms only* an alarm; Priority an alarm where it lets alarms through, a
         * reminder where it lets those through, and any on a channel that overrides it. Unknown: only an alarm.
         */
        fun dndLetsThrough(
            dnd: AlertCategory.Dnd?,
            alarm: Boolean,
            channelBypassesDnd: Boolean,
        ): Boolean {
            // Android couldn't say: an alarm passes Do Not Disturb as it comes
            if (dnd == null) return alarm
            val category = if (alarm) dnd.allowsAlarms else dnd.allowsReminders
            return when (dnd.filter) {
                NotificationManager.INTERRUPTION_FILTER_ALL -> true
                NotificationManager.INTERRUPTION_FILTER_ALARMS -> alarm
                NotificationManager.INTERRUPTION_FILTER_PRIORITY -> channelBypassesDnd || category
                else -> false
            }
        }
    }
}
