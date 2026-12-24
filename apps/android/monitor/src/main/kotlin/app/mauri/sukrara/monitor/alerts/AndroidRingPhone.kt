// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.ActivityManager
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
import java.util.concurrent.Executor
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
    /** Where a player is let go, which may hang with Android. */
    private val background: Executor = TimedCalls.shared,
) : RingPhone {
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val audio get() = ctx.getSystemService(AudioManager::class.java)
    private val vibrator get() = ctx.getSystemService(VibratorManager::class.java).defaultVibrator
    private val main = Handler(Looper.getMainLooper())

    private val wakeLock =
        runCatching {
            ctx
                .getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sukrara:ring")
                .apply { setReferenceCounted(false) }
        }.getOrNull()

    /** The sound of one ring, and whether enough of it [cameOut]. */
    private class Sound(
        val player: MediaPlayer,
    ) {
        @Volatile var cameOut = false

        /** It ended, or failed, maybe before anybody could wait for it. */
        @Volatile var over = false
    }

    private class Playing(
        val sound: Sound?,
        val focus: AudioFocusRequest?,
        val vibrates: Boolean,
        val ended: () -> Unit,
    )

    // the lock is held only to exchange these: a call into Android may never return, and System UI's thread comes here too
    private var playing: Playing? = null

    /** The last ring's sound, also once it is over. */
    @Volatile private var last: Sound? = null

    override fun awake() {
        runCatching { wakeLock?.acquire(AWAKE_MS) }
    }

    override fun facts(
        channelId: String,
        kind: AlertKind,
        alarm: Boolean,
    ): RingFacts {
        val phone = PhoneSound.now(ctx)
        val channel = read { nm.getNotificationChannel(channelId) } ?: return RingFacts(kind, alarm, phone = phone)
        val mode = read { audio.ringerMode } ?: AudioManager.RINGER_MODE_NORMAL
        val usage = channel.audioAttributes?.usage
        val stream = if (usage == AudioAttributes.USAGE_ALARM) AudioManager.STREAM_ALARM else AudioManager.STREAM_NOTIFICATION
        val through =
            channel.importance >= NotificationManager.IMPORTANCE_DEFAULT && read { nm.areNotificationsEnabled() } != false &&
                groupOn(channel) && dndLetsThrough(AlertCategory.Dnd.of(nm), alarm, channel.canBypassDnd())
        val rings = stream == AudioManager.STREAM_ALARM || mode == AudioManager.RINGER_MODE_NORMAL
        val loud = rings && read { audio.getStreamVolume(stream) } != 0
        val asksUs = channel.sound?.authority == AlertChannels.soundUri(ctx, kind).authority
        val sound = channel.sound != null && channel.sound != Uri.EMPTY && !(asksUs && read { noSound(kind) } == true)
        return RingFacts(
            kind = kind,
            alarm = alarm,
            sounds = through && sound && loud,
            vibrates = through && channel.shouldVibrate() && mode != AudioManager.RINGER_MODE_SILENT,
            sound = channel.sound,
            vibration = read { channel.vibrationEffect },
            asksUs = asksUs,
            usage = usage,
            phone = phone,
        )
    }

    /**
     * One of the person's choices, null when Android doesn't say it (it refuses, or is older than the question: a channel's effect is
     * Android 15's). Each by itself: together, one that fails would make every alert loud, also one that the person silenced.
     */
    private fun <T> read(choice: () -> T?): T? =
        runCatching(choice).onFailure { Log.w(TAG, "a choice: ${it.javaClass.simpleName}") }.getOrNull()

    private fun groupOn(channel: NotificationChannel) =
        read { channel.group?.let { nm.getNotificationChannelGroup(it)?.isBlocked } } != true

    override fun playing(usage: Int): Int = audio.activePlaybackConfigurations.count { it.audioAttributes.usage == usage }

    override fun silencer(): Silencer? =
        when {
            inCar() -> Silencer.CAR
            NotificationCooldown.userPresent(ctx) && runCatching(onlyVibratesUnlocked).getOrDefault(false) -> Silencer.UNLOCKED
            else -> null
        }

    /**
     * A phone call, or an internet call that somebody is on. An app that left the phone in that mode without a call (some do)
     * makes Android quiet too, and an alert must not be quiet for it.
     */
    override fun inCall(): Boolean =
        when (audio.mode) {
            AudioManager.MODE_NORMAL -> false
            AudioManager.MODE_IN_COMMUNICATION -> talking()
            else -> true
        }

    private fun talking() =
        audio.activeRecordingConfigurations.isNotEmpty() || playing(AudioAttributes.USAGE_VOICE_COMMUNICATION) > 0

    /**
     * What Android Auto says of itself to any app (`androidx.car.app.connection.CarConnection`): 2 = on a car's screen. Asked through an
     * unstable client: `ContentResolver.query` ties this app to the other one while its answer is read, and Android ends both when the
     * other one's process dies then, as when Play updates it. Here that is only an answer that doesn't come.
     */
    private fun inCar(): Boolean =
        runCatching {
            ctx.contentResolver.acquireUnstableContentProviderClient(CAR.toUri())?.use { auto ->
                auto.query(CAR.toUri(), arrayOf(CAR_STATE), null, null, null)?.use {
                    it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(CAR_STATE)) == CAR_PROJECTION
                }
            }
        }.getOrNull() == true

    override fun audible(): Boolean = heard(Build.VERSION.SDK_INT, MonitoringService.isRunning) { inFront() }

    /** A screen of Sukrara is what the person sees: the app, or an alarm's page over the lock screen. */
    private fun inFront(): Boolean =
        ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance ==
            ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    override fun play(
        ring: RingFacts,
        sound: Boolean,
        vibrate: Boolean,
        inCall: Boolean,
        ended: () -> Unit,
    ): Boolean {
        // again, for the ring itself
        awake()
        take()?.let { finish(it, vibration = true) }
        last = null
        val out =
            if (sound && alarmsComeOut()) {
                val volume = if (inCall) IN_CALL_VOLUME else scale(ring)
                start(ring.sound ?: AlertChannels.soundUri(ctx, ring.kind), volume)
                    ?: start(Settings.System.DEFAULT_NOTIFICATION_URI, volume)
            } else {
                null
            }
        last = out
        // the music would go on in the car while the phone rings beside it: an alarm asks it to stop for its few seconds, any other
        // alert to go down, as Android's own sounds do. Given back as the ring ends ([finish]). In a call the call keeps it
        val focus = if (out != null && !inCall) focus(ring.alarm) else null
        val vibrated =
            vibrate &&
                runCatching {
                    vibrator.vibrate(
                        ring.vibration ?: AlertHaptics.effect(ctx, ring.kind),
                        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
                    )
                }.isSuccess
        val now = Playing(out, focus, vibrated, ended)
        take(now)?.let { finish(it, vibration = false) }
        if (out?.over == true) over(now)
        SoundGap.shared.alertRang()
        main.postDelayed({ over(now) }, if (inCall) IN_CALL_MS else LiveNotification.RING_WINDOW_MS)
        return if (sound) out != null else vibrated
    }

    /**
     * Sukrara's own ring is an alarm for Android, also the one of an alert at notification volume: at alarm volume 0, or with Do Not
     * Disturb that lets no alarms through, its player runs and nothing is heard.
     */
    private fun alarmsComeOut(): Boolean =
        runCatching { audio.getStreamVolume(AudioManager.STREAM_ALARM) > 0 }.getOrDefault(true) &&
            dndLetsThrough(AlertCategory.Dnd.of(nm), alarm = true, channelBypassesDnd = false)

    private fun start(
        uri: Uri,
        volume: Float,
    ): Sound? {
        val p = MediaPlayer()
        val sound = Sound(p)
        return runCatching {
            p.setAudioAttributes(AlertChannels.audioAttributes(alarm = true))
            p.setDataSource(ctx, uri)
            p.setVolume(volume, volume)
            p.setOnCompletionListener {
                sound.cameOut = true
                over(sound)
            }
            p.setOnErrorListener { _, _, _ ->
                over(sound)
                true
            }
            p.prepare()
            p.start()
            sound
        }.onFailure {
            Log.w(TAG, "own ring: ${it.javaClass.simpleName}")
            runCatching { p.release() }
        }.getOrNull()
    }

    /** By how far the player has come, which stands still when Android takes no more of its sound. */
    override fun cameOut(): Boolean {
        val sound = last ?: return false
        if (!sound.cameOut && !sound.over) {
            val far =
                runCatching {
                    val all = sound.player.duration.takeIf { it > 0 } ?: Int.MAX_VALUE
                    sound.player.currentPosition >= minOf(RingProof.ENOUGH_MS, all.toLong())
                }
            if (far.getOrDefault(false)) sound.cameOut = true
        }
        return sound.cameOut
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

    private fun over(sound: Sound) {
        sound.over = true
        synchronized(this) { playing?.takeIf { it.sound === sound } }?.let { over(it) }
    }

    /** [which] is over by itself; one that failed before it was heard is left to [RingProof], which looks for it. */
    private fun over(which: Playing) {
        synchronized(this) {
            if (playing !== which) return
            playing = null
        }
        background.execute { finish(which, vibration = false) }
        if (which.sound == null || which.sound.cameOut || !which.sound.over) which.ended()
    }

    override fun stop() {
        take()?.let { background.execute { finish(it, vibration = true) } }
    }

    /** What plays, no longer this phone's to stop; [next] is. */
    @Synchronized
    private fun take(next: Playing? = null): Playing? = playing.also { playing = next }

    private fun finish(
        p: Playing,
        vibration: Boolean,
    ) {
        runCatching { p.sound?.player?.release() }
        runCatching { p.focus?.let(audio::abandonAudioFocusRequest) }
        if (vibration && p.vibrates) runCatching { vibrator.cancel() }
    }

    companion object {
        private const val TAG = "Sukrara.alerts"

        /** Longer than what hangs may take before the ring, and then longer than a ring. */
        private const val AWAKE_MS = 15_000L

        /** In a call the sound may come out at the ear: as quiet as Android's own Clock then (`AsyncRingtonePlayer`), and short. */
        const val IN_CALL_VOLUME = 0.125f
        const val IN_CALL_MS = 2_500L

        private const val CAR = "content://androidx.car.app.connection"
        private const val CAR_STATE = "CarConnectionState"
        private const val CAR_PROJECTION = 2

        /** From Android 17 an app is heard only with a foreground service or a screen in front, and nothing says that it isn't. */
        fun heard(
            sdk: Int,
            service: Boolean,
            inFront: () -> Boolean,
        ): Boolean = sdk < Build.VERSION_CODES.CINNAMON_BUN || service || inFront()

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
