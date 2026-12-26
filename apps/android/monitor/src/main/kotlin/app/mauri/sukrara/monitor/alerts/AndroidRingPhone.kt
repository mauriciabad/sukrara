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
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
    /** Where a player is let go, and what its sound doesn't wait for: each may hang with Android. */
    private val background: Executor = TimedCalls.shared,
    /** Gives each ring a thread with a looper of its own. */
    private val thread: (run: (Looper) -> Unit) -> Unit = { ownThread(it) },
) : RingPhone {
    private val nm get() = ctx.getSystemService(NotificationManager::class.java)
    private val audio get() = ctx.getSystemService(AudioManager::class.java)
    private val vibrator get() = ctx.getSystemService(VibratorManager::class.java).defaultVibrator

    private val wakeLock =
        runCatching {
            ctx
                .getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sukrara:ring")
                .apply { setReferenceCounted(false) }
        }.getOrNull()

    // the lock is held only to exchange it: a call into Android may never return, and System UI's thread comes here too
    private var playing: Ring? = null

    private val rings = AtomicInteger()

    /** Held for each call to the vibrator, only by a ring's own thread or in the [background]: Android knows one vibration per app. */
    private val vibration = Any()

    /** One of Sukrara's rings vibrated, and nobody stopped it since. */
    private var vibrated = false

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
        val mode = PhoneSound.ringer(ctx)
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
            vibration = vibration(channel),
            asksUs = asksUs,
            usage = usage,
            content = channel.audioAttributes?.contentType,
            phone = phone,
            silenced = !through || !(sound || channel.shouldVibrate()),
        )
    }

    /**
     * One of the person's choices, null when Android doesn't say it. Each by itself: together, one that fails would make every alert
     * loud, also one that the person silenced.
     */
    private fun <T> read(choice: () -> T?): T? =
        runCatching(choice).onFailure { Log.w(TAG, "a choice: ${it.javaClass.simpleName}") }.getOrNull()

    /** The channel's own effect. Before Android 15 a channel has only [AlertHaptics.pattern]: null, the alert's own effect plays (#371). */
    private fun vibration(channel: NotificationChannel): VibrationEffect? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) read { channel.vibrationEffect } else null

    private fun groupOn(channel: NotificationChannel) =
        read { channel.group?.let { nm.getNotificationChannelGroup(it)?.isBlocked } } != true

    /**
     * Android plays a channel's sound with the channel's own attributes (AOSP `NotificationPlayer`). It keeps from an app whose players
     * these are, but not which is which: they are equal by a number each has for life. On Android 13 also by where it plays, which is known
     * only some 0.1 s after the start, so there it is the number alone, which only its words tell.
     */
    override fun playing(ring: RingFacts): Set<Any> =
        audio.activePlaybackConfigurations
            .filter { it.audioAttributes.usage == ring.usage && it.audioAttributes.contentType == ring.content }
            .mapTo(HashSet<Any>()) { if (Build.VERSION.SDK_INT > Build.VERSION_CODES.TIRAMISU) it else PLAYER.find("$it")?.value ?: it }

    override fun length(ring: RingFacts): Long? =
        MediaMetadataRetriever().use { reader ->
            val sound = ring.sound
            if (sound != null && RingtoneManager.isDefault(sound)) {
                val file = openPhonesOwnSound(ctx, sound) ?: return null
                file.use { reader.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            } else {
                reader.setDataSource(ctx, sound)
            }
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()?.takeIf { it > 0 }
        }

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

    /**
     * The phone may be at somebody's ear: [inCall], but not while it only rings with a call that nobody has picked up. A call that Android
     * has screened rings on in that mode. While a phone call rings Android names no other mode, so an internet call that somebody is on
     * beside it is known by its voices alone.
     */
    private fun atTheEar() =
        when (audio.mode) {
            AudioManager.MODE_RINGTONE, AudioManager.MODE_CALL_SCREENING -> voices()
            else -> inCall()
        }

    private fun talking() = audio.activeRecordingConfigurations.isNotEmpty() || voiceSounds()

    private fun voiceSounds() =
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION }

    /** Whether some app has a call's sound or microphone. Not any microphone: a ringing phone may listen for *answer*. */
    private fun voices() =
        voiceSounds() ||
            audio.activeRecordingConfigurations.any { it.clientAudioSource == MediaRecorder.AudioSource.VOICE_COMMUNICATION }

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
        now: (OwnRing) -> Unit,
    ) {
        val next = Ring(ring, sound, vibrate, now)
        take(next)?.stop("the next ring")
        SoundGap.shared.alertRang()
        thread { next.begin(it) }
    }

    /**
     * Sukrara's own ring is an alarm for Android, also the one of an alert at notification volume: at alarm volume 0, or with Do Not
     * Disturb that lets no alarms through, its player runs and nothing is heard.
     */
    private fun alarmsComeOut(): Boolean =
        read { audio.getStreamVolume(AudioManager.STREAM_ALARM) } != 0 &&
            dndLetsThrough(read { AlertCategory.Dnd.of(nm) }, alarm = true, channelBypassesDnd = false)

    /**
     * What Sukrara's own vibration says it is: an alarm's, as its sound. While Do Not Disturb lets no alarms through Android drops an app's
     * vibration of that kind, also for an alert that it lets through itself (a reminder, or a channel that overrides): then a call's, which
     * Do Not Disturb never drops and which may come from the background too (`ZenModeHelper.applyRestrictions`, `VibrationSettings`).
     */
    private fun vibrationUsage(): Int {
        val dnd = read { AlertCategory.Dnd.of(nm) }
        val noAlarms = dnd?.filter == NotificationManager.INTERRUPTION_FILTER_PRIORITY && !dnd.allowsAlarms
        return if (noAlarms) VibrationAttributes.USAGE_COMMUNICATION_REQUEST else VibrationAttributes.USAGE_ALARM
    }

    private fun focus(alarm: Boolean): AudioFocusRequest? =
        runCatching {
            val gain = if (alarm) AudioManager.AUDIOFOCUS_GAIN_TRANSIENT else AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            AudioFocusRequest
                .Builder(gain)
                .setAudioAttributes(AlertChannels.audioAttributes(alarm = true))
                .setOnAudioFocusChangeListener({ }, Handler(Looper.getMainLooper()))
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

    override fun stop(by: String) {
        take()?.stop(by)
    }

    /** What plays, no longer this phone's to stop; [next] is. */
    @Synchronized
    private fun take(next: Ring? = null): Ring? = playing.also { playing = next }

    @Synchronized
    private fun vibratesNow() = playing?.vibrate == true

    /**
     * The last ring's vibration stops, unless the one that rings now vibrates too: a new vibration takes the place of the last by itself,
     * and a stop that comes after it would end the new one (`VibratorManagerService.cancelVibrate` ends whatever this app vibrates).
     */
    private fun stopVibrating() =
        synchronized(vibration) {
            if (vibrated && !vibratesNow()) {
                vibrated = false
                runCatching { vibrator.cancel() }
            }
        }

    /**
     * One ring of Sukrara's own, from the moment it is asked for. Its player lives on a thread of its own, so nothing else is late when
     * Android is, and its events don't wait for the app's main thread. It says how far it has come by what the player did ([told]), and is
     * given up only when it stands still ([STUCK_MS]), after which the phone's own sound is tried.
     */
    private inner class Ring(
        private val facts: RingFacts,
        private val sound: Boolean,
        val vibrate: Boolean,
        private val told: (OwnRing) -> Unit,
    ) {
        private val n = rings.incrementAndGet()
        private val askedAt = SystemClock.elapsedRealtime()
        private val over = AtomicBoolean()

        // set on its thread, taken back by [stop] from any other: whichever comes second undoes it
        @Volatile private var player: MediaPlayer? = null

        @Volatile private var focus: AudioFocusRequest? = null

        // from here on only its own thread
        private lateinit var at: Handler
        private var stepAt = askedAt
        private var length = Long.MAX_VALUE
        private var started = false
        private var heardAt: Long? = null
        private var ended = false

        /** Somebody is on the phone, as it was when the sound started, or since ([pickedUp]). */
        private var onCall = false

        /** The music was asked to stop, once for all of its players: a second request would never be given back. */
        private var asksForQuiet = false

        /** How much of its sound came out (ms), and where the player stood then. */
        private var far = 0L
        private var stood = 0L

        private val sounds =
            ArrayDeque(listOf(facts.sound ?: AlertChannels.soundUri(ctx, facts.kind), Settings.System.DEFAULT_NOTIFICATION_URI).distinct())

        /** How much of its sound may come out (ms), however long that takes: in a call it may be at the ear. */
        private val window get() = if (onCall) IN_CALL_MS else LiveNotification.RING_WINDOW_MS

        fun begin(looper: Looper) {
            at = Handler(looper)
            if (over.get()) return quit()
            step("asked for")
            when {
                !sound -> {
                    if (vibrates()) {
                        step("vibrates")
                        say(OwnRing.HEARD)
                        ends(window)
                    } else {
                        none("it can't vibrate")
                    }
                }

                else -> {
                    // the sound doesn't wait for it
                    if (vibrate) background.execute { vibrates() }
                    if (alarmsComeOut()) next() else none(NO_ALARMS)
                }
            }
        }

        /** Starts the first of [sounds] that nothing was tried of yet. */
        private fun next() {
            val uri = sounds.removeFirstOrNull() ?: return none("no sound can start")
            started = false
            far = 0
            stood = 0
            length = Long.MAX_VALUE
            val p = runCatching { MediaPlayer() }.getOrElse { return failed(null, it.javaClass.simpleName) }
            player = p
            // stopped just now, and [stop] may have found no player yet
            if (over.get()) return p.release()
            runCatching {
                p.setAudioAttributes(AlertChannels.audioAttributes(alarm = true))
                p.setDataSource(ctx, uri)
                p.setOnPreparedListener { start(it) }
                p.setOnCompletionListener { completed(it) }
                p.setOnErrorListener { _, what, extra ->
                    failed(p, "error $what, $extra")
                    true
                }
                p.prepareAsync()
                step("its player prepares")
                look(p)
            }.onFailure { failed(p, it.javaClass.simpleName) }
        }

        private fun start(p: MediaPlayer) {
            if (over.get() || player !== p) return
            step("prepared")
            // hung or asleep meanwhile: by now the runtime rings again
            if (SystemClock.elapsedRealtime() - askedAt >= RingProof.LATEST_MS) return none("too late to start")
            // the phone as it is now, up to a minute after this was asked for: a call, the volume, Do Not Disturb
            onCall = read { atTheEar() } == true
            if (!alarmsComeOut()) return none(NO_ALARMS)
            runCatching {
                length = p.duration.takeIf { it > 0 }?.toLong() ?: Long.MAX_VALUE
                val volume = if (onCall) IN_CALL_VOLUME else scale(facts)
                p.setVolume(volume, volume)
                p.start()
                started = true
                step("started")
                // the music would go on in the car while the phone rings beside it: an alarm asks it to stop for its few seconds, any
                // other alert to go down, as Android's own sounds do. In a call the call keeps it. The sound doesn't wait for it
                if (!onCall && !asksForQuiet) {
                    asksForQuiet = true
                    background.execute { quieten() }
                }
            }.onFailure { failed(p, it.javaClass.simpleName) }
        }

        /**
         * How far the player [p] is. Its position stands at 0 until Android's mixer has taken some of its sound, also when the player says
         * that it plays (AOSP `NuPlayerRenderer.onNewAudioMediaTime`), and stands still when the mixer takes no more. It jumps back where a
         * tone starts over by itself, as Android's own alarm tones do (`ANDROID_LOOP`) without ever saying that they ended.
         */
        private fun look(p: MediaPlayer) {
            if (over.get() || ended || player !== p) return
            moved(p)
            pickedUp(p)
            if (far >= minOf(RingProof.ENOUGH_MS, length)) heard()
            val now = SystemClock.elapsedRealtime()
            val since = heardAt
            when {
                since != null && (far >= window || now - since >= 2 * window) -> ended(p, "its time is over", rest = 0)
                now - stepAt >= STUCK_MS && standsStill(p) -> failed(p, "stands still")
                else -> at.postDelayed({ look(p) }, LOOK_MS)
            }
        }

        /**
         * Whether [p] still stands where it stood, looked at once more right before it is given up: where all is this slow, only writing to
         * the log took 4.5 s, and its sound began meanwhile (the car test, #372).
         */
        private fun standsStill(p: MediaPlayer): Boolean {
            log("no step for long, looks once more")
            val before = stepAt
            moved(p)
            return stepAt == before
        }

        /** Somebody picks up while it sounds: it goes down at once, and never up again as they hang up, still at the ear. */
        private fun pickedUp(p: MediaPlayer) {
            if (!started || onCall || read { atTheEar() } != true) return
            onCall = true
            val volume = minOf(IN_CALL_VOLUME, scale(facts))
            runCatching { p.setVolume(volume, volume) }
            log("somebody picked up")
        }

        /** Adds what came out since the last look to [far]: each way forward, never one back. */
        private fun moved(p: MediaPlayer) {
            val position = if (started) runCatching { p.currentPosition.toLong() }.getOrDefault(stood) else 0
            if (position > stood) {
                if (far == 0L) {
                    step("moved forward")
                    say(OwnRing.COMING)
                }
                far += position - stood
                stepAt = SystemClock.elapsedRealtime()
            }
            stood = position
        }

        private fun heard() {
            if (heardAt != null) return
            heardAt = SystemClock.elapsedRealtime()
            step("heard")
            say(OwnRing.HEARD)
        }

        /**
         * All of [p]'s sound is in Android's mixer, though a slow one may still play the last of it. Android says so by the clock, also
         * when the mixer has taken none of it yet, and the position moves no more after that (AOSP `AudioTrack.getTimestamp` once stopped).
         * So nobody knows whether a sound that never moved comes out: it gets its rest, and then the next one has its turn.
         */
        private fun completed(p: MediaPlayer) {
            if (over.get() || ended || player !== p) return
            moved(p)
            if (far > 0) return ended(p, "played to its end", rest = REST_MS)
            step("ended, and nothing of it was seen to come out")
            at.postDelayed({ if (far > 0) ended(p, "played to its end", rest = 0) else failed(p, "nothing came out") }, REST_MS)
        }

        private fun ended(
            p: MediaPlayer,
            how: String,
            rest: Long,
        ) {
            if (over.get() || ended || player !== p) return
            ended = true
            heard()
            step(how)
            background.execute { letMusicOn() }
            say(OwnRing.ENDED)
            ends(rest)
        }

        /** [p] won't sound any more. One that was heard is over; else the next of [sounds] has its turn. */
        private fun failed(
            p: MediaPlayer?,
            why: String,
        ) {
            if (over.get() || ended || player !== p) return
            if (heardAt != null && p != null) return ended(p, why, rest = 0)
            // before anything else: what was seen of it holds for this moment only
            player = null
            background.execute { runCatching { p?.release() } }
            step("failed: $why")
            next()
        }

        private fun none(why: String) {
            ended = true
            step("no sound: $why")
            background.execute {
                runCatching { player?.release() }
                letMusicOn()
            }
            say(if (vibrate && why == NO_ALARMS) OwnRing.VIBRATES else OwnRing.NONE)
            ends(LiveNotification.RING_WINDOW_MS)
        }

        /** Lets everything go in [ms] by itself; a vibration goes on to its end. */
        private fun ends(ms: Long) {
            at.postDelayed({ if (letGo(this)) stop("its end", vibratesOn = true) }, ms)
        }

        private fun say(now: OwnRing) {
            if (!over.get()) told(now)
        }

        /** It came a step further: the phone stays awake for the next, and the log says when. */
        private fun step(what: String) {
            stepAt = SystemClock.elapsedRealtime()
            background.execute { awake() }
            log(what)
        }

        /** Without the alert's name: the log of a phone is no place for it. */
        private fun log(what: String) {
            Log.i(TAG, "own ring $n: $what, +${SystemClock.elapsedRealtime() - askedAt} ms")
        }

        /** Whether it vibrates now; not once it was stopped. */
        private fun vibrates(): Boolean {
            val usage = vibrationUsage()
            synchronized(vibration) {
                if (over.get()) return false
                return runCatching {
                    vibrator.vibrate(
                        facts.vibration ?: AlertHaptics.effect(ctx, facts.kind),
                        VibrationAttributes.createForUsage(usage),
                    )
                    vibrated = true
                }.isSuccess
            }
        }

        private fun quieten() {
            focus = focus(facts.alarm)
            if (over.get()) letMusicOn()
        }

        private fun letMusicOn() {
            runCatching { focus?.let(audio::abandonAudioFocusRequest) }
            focus = null
        }

        /** Silent at once, whatever its thread does: that one may be inside a call that doesn't return. */
        fun stop(
            by: String,
            vibratesOn: Boolean = false,
        ) {
            if (!over.compareAndSet(false, true)) return
            log("stopped by: $by")
            // each by itself: letting a player go took up to 2 s on the bench
            if (!vibratesOn) background.execute { stopVibrating() }
            background.execute {
                runCatching { player?.release() }
                letMusicOn()
                quit()
            }
        }

        private fun quit() {
            if (::at.isInitialized && at.looper != Looper.getMainLooper()) at.looper.quitSafely()
        }
    }

    /** [ring] is no longer what plays; false when it wasn't. */
    @Synchronized
    private fun letGo(ring: Ring): Boolean = (playing === ring).also { if (it) playing = null }

    companion object {
        private const val TAG = "Sukrara.alerts"

        /** Longer than what hangs may take before the ring, and then longer than one step of it ([STUCK_MS]). */
        private const val AWAKE_MS = 15_000L

        /**
         * A player that gets nowhere for so long (ms) stands still, and the next sound is tried. Every step starts it anew, so a slow phone
         * is never cut off: on the bench, on a very busy machine, the longest took 3 s.
         */
        const val STUCK_MS = 12_000L

        /**
         * How long the player stays after its end (ms). Android says *completed* by the clock, not by the speaker: up to 0.5 s of sound is
         * still in its mixer then (AOSP `NuPlayerRenderer`, `postEOSDelayUs`), and letting the player go cuts that off, which is all of a
         * short alert. The bench's mixer needed 2.5 times as long as the sound.
         */
        const val REST_MS = 3_000L
        private const val LOOK_MS = 100L
        private const val NO_ALARMS = "Android lets no alarm sound"

        /** A thread that [run]s with a looper and lives until that quits. */
        private fun ownThread(run: (Looper) -> Unit) {
            object : HandlerThread("own ring") {
                override fun onLooperPrepared() = run(looper)
            }.start()
        }

        /** In a call the sound may come out at the ear: as quiet as Android's own Clock then (`AsyncRingtonePlayer`), and short. */
        const val IN_CALL_VOLUME = 0.125f
        const val IN_CALL_MS = 2_500L

        /** A player's number, as Android 13 writes it (AOSP `AudioPlaybackConfiguration.toString`). */
        private val PLAYER = Regex("""piid:\d+""")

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
         * reminder where it lets those through, and any on a channel that overrides it, unless the mode takes no
         * overrides. Unknown: only an alarm.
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
                NotificationManager.INTERRUPTION_FILTER_PRIORITY -> (channelBypassesDnd && dnd.allowsOverrides) || category
                else -> false
            }
        }
    }
}
