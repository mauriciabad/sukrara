// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.NotificationChannel
import android.app.NotificationChannelGroup
import android.app.NotificationManager
import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.DeadObjectException
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.UnlockedSound
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.readiness.NotificationCooldown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.shadows.util.DataSource
import org.robolectric.util.ReflectionHelpers
import java.io.IOException
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What Sukrara's own ring goes by (#372): each choice of the person that keeps an alert quiet keeps it quiet here too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class AndroidRingPhoneTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val phone = AndroidRingPhone(ctx, background = { it.run() }, thread = { it(Looper.getMainLooper()) })

    @Before fun setUp() {
        shadowOf(nm).setNotificationPolicyAccessGranted(true)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        for (stream in listOf(AudioManager.STREAM_ALARM, AudioManager.STREAM_NOTIFICATION)) audio.setStreamVolume(stream, 5, 0)
        AlertChannels.ensure(ctx)
    }

    private fun facts(alarm: Boolean) = phone.facts(AlertChannels.id(ctx, AlertKind.LOW, alarm), AlertKind.LOW, alarm)

    private fun sounds(alarm: Boolean) = facts(alarm).sounds

    private fun vibrates(alarm: Boolean) = facts(alarm).vibrates

    /** The channel as the person changed it in Android's settings. */
    private fun changed(
        alarm: Boolean,
        change: NotificationChannel.() -> Unit,
    ) {
        val id = AlertChannels.id(ctx, AlertKind.LOW, alarm)
        nm.getNotificationChannel(id).change()
    }

    @Test fun `as Sukrara sets it up, an alert sounds and vibrates`() {
        for (alarm in listOf(true, false)) {
            val facts = facts(alarm)
            assertTrue(facts.sounds && facts.vibrates && facts.asksUs)
            assertEquals(AlertChannels.audioAttributes(alarm).usage, facts.usage)
        }
    }

    @Test fun `a channel turned off or below sound is quiet`() {
        for (importance in listOf(NotificationManager.IMPORTANCE_NONE, NotificationManager.IMPORTANCE_LOW)) {
            changed(alarm = true) { this.importance = importance }
            assertFalse(sounds(alarm = true) || vibrates(alarm = true))
        }
    }

    @Test fun `Sukrara's notifications turned off are quiet`() {
        shadowOf(nm).setNotificationsEnabled(false)
        assertFalse(sounds(alarm = true) || vibrates(alarm = true))
    }

    @Test fun `no sound on the channel only vibrates, no vibration only sounds`() {
        changed(alarm = true) { setSound(null, null) }
        assertFalse(sounds(alarm = true))
        assertTrue(vibrates(alarm = true))
        changed(alarm = false) { enableVibration(false) }
        assertTrue(sounds(alarm = false))
        assertFalse(vibrates(alarm = false))
    }

    @Test fun `Do Not Disturb and the channel keep a watch still, silent mode and a volume at nothing don't`() {
        fun silenced() = facts(alarm = false).silenced
        assertFalse(silenced())
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        assertFalse("nothing here", sounds(alarm = false) || vibrates(alarm = false))
        assertFalse("silent mode", silenced())
        audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        changed(alarm = false) { enableVibration(false) }
        audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 0, 0)
        assertFalse("nothing here", sounds(alarm = false) || vibrates(alarm = false))
        assertFalse("the volume", silenced())
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertTrue("Do Not Disturb", silenced())
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        changed(alarm = false) { setSound(null, null) }
        assertTrue("its channel without either", silenced())
    }

    @Test fun `No sound chosen in Sukrara only vibrates`() {
        val quiet = AndroidRingPhone(ctx, noSound = { it == AlertKind.LOW })
        val low = quiet.facts(AlertChannels.id(ctx, AlertKind.LOW, alarm = true), AlertKind.LOW, alarm = true)
        assertFalse(low.sounds)
        assertTrue(low.vibrates)
        assertTrue(quiet.facts(AlertChannels.id(ctx, AlertKind.HIGH, alarm = true), AlertKind.HIGH, alarm = true).sounds)
    }

    /** #371: a channel has no effect before Android 15, and asking for it there must not make a silenced alert loud. */
    @Test
    @Config(sdk = [33])
    fun `on Android 13 the alert's own vibration plays, and what is silenced stays silent`() {
        assertNull(facts(alarm = true).vibration)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertFalse(sounds(alarm = true) || vibrates(alarm = true))
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        changed(alarm = true) { importance = NotificationManager.IMPORTANCE_LOW }
        assertFalse(sounds(alarm = true) || vibrates(alarm = true))
    }

    @Test fun `a sound the person chose is played, and isn't one that asks us`() {
        val chosen = "content://media/internal/audio/media/42".toUri()
        changed(alarm = true) { setSound(chosen, AlertChannels.audioAttributes(alarm = true)) }
        val facts = facts(alarm = true)
        assertEquals(chosen, facts.sound)
        assertFalse(facts.asksUs)
    }

    /** #431: Google's recogniser beeps with the usage of an alert at notification volume, as music. */
    @Test fun `what plays as the channel does is told from another app's beep`() {
        fun sounds(
            usage: Int,
            content: Int,
        ) = AudioAttributes
            .Builder()
            .setUsage(usage)
            .setContentType(content)
            .build()

        val beep = sounds(AudioAttributes.USAGE_NOTIFICATION_EVENT, AudioAttributes.CONTENT_TYPE_MUSIC)
        val clock = sounds(AudioAttributes.USAGE_ALARM, AudioAttributes.CONTENT_TYPE_SONIFICATION)
        shadowOf(audio).setActivePlaybackConfigurationsFor(listOf(beep, clock))
        assertEquals("a clock's alarm looks like an alert's", 1, phone.playing(facts(alarm = true)).size)
        assertEquals(emptySet<Any>(), phone.playing(facts(alarm = false)))
        shadowOf(audio).setActivePlaybackConfigurationsFor(listOf(beep, AlertChannels.audioAttributes(alarm = false)))
        assertEquals(1, phone.playing(facts(alarm = false)).size)
    }

    /** Taken for another one, a short sound would never go on for long enough, and ring twice. */
    @Test
    @Config(sdk = [33])
    fun `a sound stays the same one as Android 13 tells where it plays`() {
        fun playing(
            number: Int,
            device: Int,
        ): Set<Any> {
            shadowOf(audio).setActivePlaybackConfigurationsFor(listOf(AlertChannels.audioAttributes(alarm = false)))
            val player = audio.activePlaybackConfigurations.single()
            ReflectionHelpers.setField(player, "mPlayerIId", number)
            ReflectionHelpers.setField(player, "mDeviceId", device)
            return phone.playing(facts(alarm = false))
        }
        assertEquals(1, playing(number = 7, device = 0).size)
        assertEquals(playing(number = 7, device = 0), playing(number = 7, device = 2))
        assertNotEquals(playing(number = 7, device = 2), playing(number = 8, device = 2))
    }

    /** Whatever a phone refuses to say, the rest of the choices holds. */
    @Test
    @Config(sdk = [36], shadows = [NoEffect::class, NoGroup::class])
    fun `a choice that Android can't say doesn't undo the others`() {
        val low = nm.getNotificationChannel(AlertChannels.id(ctx, AlertKind.LOW, alarm = true))
        assertThrows(NoSuchMethodError::class.java) { low.vibrationEffect }
        val facts = facts(alarm = true)
        assertTrue(facts.sounds && facts.vibrates && facts.asksUs)
        assertEquals("the alert's own then", null, facts.vibration)
        assertEquals(AlertChannels.audioAttributes(alarm = true).usage, facts.usage)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertFalse(sounds(alarm = true) || vibrates(alarm = true))
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        val chosen = "content://media/internal/audio/media/42".toUri()
        changed(alarm = true) { setSound(chosen, AlertChannels.audioAttributes(alarm = true)) }
        assertFalse("one of the person's own is waited for as such, and doesn't ring twice", facts(alarm = true).asksUs)
        changed(alarm = true) { importance = NotificationManager.IMPORTANCE_LOW }
        assertFalse(sounds(alarm = true) || vibrates(alarm = true))
    }

    @Implements(NotificationChannel::class)
    class NoEffect {
        @Implementation
        fun getVibrationEffect(): VibrationEffect? = throw NoSuchMethodError("getVibrationEffect")
    }

    @Implements(NotificationManager::class)
    class NoGroup : ShadowNotificationManager() {
        @Implementation
        public override fun getNotificationChannelGroup(
            channelGroupId: String?,
        ): NotificationChannelGroup = throw SecurityException("refused")
    }

    @Test fun `silent mode and vibrate mode quiet what rings at notification volume, not an alarm`() {
        audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        assertFalse(sounds(alarm = false))
        assertTrue(vibrates(alarm = false))
        assertTrue(sounds(alarm = true) && vibrates(alarm = true))
        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
        assertFalse(sounds(alarm = false) || vibrates(alarm = false))
        assertTrue(sounds(alarm = true))
        assertFalse(vibrates(alarm = true))
    }

    @Test fun `a volume at zero is quiet`() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        assertFalse(sounds(alarm = true))
        assertTrue(vibrates(alarm = true))
    }

    @Test fun `Do Not Disturb without the alarm exception is quiet`() {
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertFalse(sounds(alarm = true) || vibrates(alarm = true))
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertTrue(sounds(alarm = true))
        assertFalse(sounds(alarm = false) || vibrates(alarm = false))
    }

    @Test fun `Do Not Disturb lets the sound through exactly where Android lets the alert through`() {
        fun through(
            filter: Int,
            alarm: Boolean,
            bypass: Boolean = false,
            alarms: Boolean = false,
            reminders: Boolean = false,
        ) = AndroidRingPhone.dndLetsThrough(AlertCategory.Dnd(filter, alarms, reminders), alarm, bypass)
        val priority = NotificationManager.INTERRUPTION_FILTER_PRIORITY
        assertTrue(through(NotificationManager.INTERRUPTION_FILTER_ALL, alarm = false))
        assertTrue(through(NotificationManager.INTERRUPTION_FILTER_ALARMS, alarm = true))
        assertFalse(through(NotificationManager.INTERRUPTION_FILTER_ALARMS, alarm = false, bypass = true))
        assertFalse(through(NotificationManager.INTERRUPTION_FILTER_NONE, alarm = true, bypass = true))
        assertFalse("no alarm exception", through(priority, alarm = true, reminders = true))
        assertTrue(through(priority, alarm = true, alarms = true))
        assertFalse(through(priority, alarm = false, alarms = true))
        assertTrue(through(priority, alarm = false, reminders = true))
        assertTrue("the person let it through", through(priority, alarm = true, bypass = true))
        assertTrue("Android can't say: an alarm rings", AndroidRingPhone.dndLetsThrough(null, alarm = true, channelBypassesDnd = false))
        assertFalse(AndroidRingPhone.dndLetsThrough(null, alarm = false, channelBypassesDnd = false))
    }

    @Test fun `the phone is kept awake for the ring, and let go by itself`() {
        phone.awake()
        val lock = ShadowPowerManager.getLatestWakeLock()
        assertTrue(lock.isHeld)
        after(20_000)
        assertFalse(lock.isHeld)
        play(length = 4_000)
        assertTrue("for its own player too", lock.isHeld)
        // the lock's own time is 15 s: a slow player's steps make it longer
        play(length = 4_000, prepares = 9_000)
        after(16_000)
        assertTrue(lock.isHeld)
    }

    // Sukrara's own player: how far its sound has come

    private val players = mutableListOf<ShadowMediaPlayer>()
    private val vibrator = shadowOf(ctx.getSystemService(VibratorManager::class.java).defaultVibrator)

    /** What the last [play] said of itself, in order. */
    private val said = mutableListOf<OwnRing>()

    /** When its sound began to come out (ms on the phone's clock). */
    private val began = mutableListOf<Long>()

    /** Plays an alert whose sound is [length] ms long, on a player that needs [prepares] ms before it can start. */
    private fun play(
        length: Int,
        alarm: Boolean = true,
        prepares: Int = 0,
        vibrate: Boolean = false,
        on: AndroidRingPhone = phone,
        sound: Boolean = true,
        startsOver: Boolean = false,
        slow: ShadowMediaPlayer.MediaInfo.() -> Unit = {},
    ) {
        var made: MediaPlayer? = null
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(length, prepares).apply(slow) }
        ShadowMediaPlayer.setCreateListener { player, shadow ->
            made = player
            players += shadow
        }
        players.clear()
        said.clear()
        began.clear()
        on.play(facts(alarm), sound = sound, vibrate = vibrate) {
            if (it == OwnRing.COMING) began += SystemClock.elapsedRealtime() else said += it
        }
        if (startsOver) made!!.isLooping = true
    }

    private fun after(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    private fun let(player: ShadowMediaPlayer) = player.state == ShadowMediaPlayer.State.END

    @Test fun `its own ring came out after a second and a half of it, or all of a shorter one`() {
        play(length = 4_000)
        after(1_000)
        assertEquals(emptyList<OwnRing>(), said)
        after(700)
        assertEquals(listOf(OwnRing.HEARD), said)
        after(3_000)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        play(length = 300)
        after(100)
        assertEquals(emptyList<OwnRing>(), said)
        after(400)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
    }

    /** #372, the bench: 4 s until the player started, and then it was stopped as too late. */
    @Test fun `a player that is slow to start is waited for, and sounds to its end`() {
        play(length = 2_000, prepares = 9_000)
        after(8_900)
        assertEquals(emptyList<OwnRing>(), said)
        after(1_700)
        assertEquals(listOf(OwnRing.HEARD), said)
        after(600)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertEquals("the same player", 1, players.size)
    }

    /** #372, the bench: 1.2 s of sound took 3 s, and it was started anew. */
    @Test fun `a sound that comes out slowly is one sound`() {
        play(length = 4_000) { for (at in listOf(300, 700, 1_100)) scheduleBufferUnderrunAtOffset(at, 6_000) }
        after(19_000)
        assertEquals(emptyList<OwnRing>(), said)
        after(1_000)
        assertEquals(listOf(OwnRing.HEARD), said)
        assertTrue("and goes on to its end", players.last().isReallyPlaying)
        after(3_000)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertEquals(1, players.size)
    }

    @Test fun `a player that never gets on makes way for the phone's own sound, and then nothing sounds`() {
        play(length = 4_000)
        after(20)
        players.last().doStop()
        after(AndroidRingPhone.STUCK_MS - 500)
        assertEquals("maybe only slow", 1, players.size)
        after(2_500)
        assertEquals(2, players.size)
        assertTrue("two never play at once", let(players.first()))
        assertEquals(listOf(OwnRing.HEARD), said)
        // one that isn't even ready
        play(length = 4_000, prepares = 1_000_000)
        after(2 * AndroidRingPhone.STUCK_MS + 500)
        assertEquals(listOf(OwnRing.NONE), said)
        assertTrue(players.size == 2 && players.all(::let))
    }

    /** [ShadowMediaPlayer] whose position is what the test says. */
    @Implements(MediaPlayer::class)
    class Positioned : ShadowMediaPlayer() {
        @Implementation
        protected override fun getCurrentPosition(): Int = position()

        companion object {
            var position: () -> Int = { 0 }
        }
    }

    /**
     * The car test, 24 December: 12 s without a step, and in the second that it took to say so the sound came out. It was cut off
     * after 1.75 s of its 4.3 s.
     */
    @Test
    @Config(shadows = [Positioned::class])
    fun `a player that moves as it is about to be given up is left to its end, and was heard`() {
        val from = SystemClock.elapsedRealtime()
        var last = -1L
        var since: Long? = null
        // it moves between two looks of the same moment, the first of which finds that its time is over
        Positioned.position = {
            val now = SystemClock.elapsedRealtime()
            if (now == last && now - from >= AndroidRingPhone.STUCK_MS) since = since ?: now
            last = now
            since?.let { (now - it).toInt() + 200 } ?: 0
        }
        play(length = 60_000)
        after(20)
        players.last().doStop()
        after(AndroidRingPhone.STUCK_MS + 1_000)
        assertEquals("said as it begins", listOf(since), began)
        assertEquals(emptyList<OwnRing>(), said)
        after(1_000)
        assertEquals(listOf(OwnRing.HEARD), said)
        assertEquals("the same player", 1, players.size)
        assertFalse(let(players.single()))
        after(LiveNotification.RING_WINDOW_MS)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertEquals(1, players.size)
    }

    @Test fun `a player that fails makes way at once, and one that was heard is over`() {
        play(length = 4_000)
        after(20)
        players.last().invokeErrorListener(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
        after(1_700)
        assertEquals(2, players.size)
        assertEquals(listOf(OwnRing.HEARD), said)
        players.last().invokeErrorListener(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
        after(100)
        assertEquals("heard, so no second one", 2, players.size)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertTrue(players.all(::let))
        // both fail
        play(length = 4_000)
        repeat(2) {
            after(20)
            players.last().invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        }
        assertEquals(listOf(OwnRing.NONE), said)
        assertTrue(players.size == 2 && players.all(::let))
    }

    @Test fun `a start that throws tries the phone's own sound`() {
        ShadowMediaPlayer.addException(DataSource.toDataSource(ctx, AlertChannels.soundUri(ctx, AlertKind.LOW)), IOException("gone"))
        play(length = 4_000)
        after(1_700)
        assertEquals(2, players.size)
        assertEquals(listOf(OwnRing.HEARD), said)
    }

    /** Android says that a sound is complete by the clock, while a slow mixer still has up to half a second of it. */
    @Test fun `the player isn't let go before the last of its sound is out`() {
        play(length = 500)
        after(600)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertFalse(let(players.last()))
        after(AndroidRingPhone.REST_MS)
        assertTrue(let(players.last()))
        play(length = 500)
        after(600)
        phone.stop("answered")
        assertTrue("an answer doesn't wait for that", let(players.last()))
    }

    /** Asleep, or in a call into Android that didn't return, for a minute: by then the runtime has rung again. */
    @Test fun `a ring that couldn't start in time never starts late`() {
        play(length = 4_000, prepares = 5_000)
        after(1_000)
        ShadowSystemClock.advanceBy(Duration.ofMillis(RingProof.LATEST_MS))
        after(30_000)
        assertEquals(listOf(OwnRing.NONE), said)
        assertTrue(players.none { it.isReallyPlaying })
        assertTrue(players.all(::let))
    }

    @Test fun `a stopped ring is silent at once, and says nothing more`() {
        play(length = 4_000)
        after(1_000)
        phone.stop("answered")
        assertFalse(players.last().isReallyPlaying)
        after(20_000)
        assertEquals(emptyList<OwnRing>(), said)
        // while it is still on its way
        play(length = 4_000, prepares = 3_000)
        after(1_000)
        phone.stop("answered")
        after(20_000)
        assertEquals(emptyList<OwnRing>(), said)
        assertEquals("nor another one in its place", 1, players.size)
        assertTrue(let(players.last()))
    }

    /** *Low*, then *Very low* or a pump alarm: two alarms at once would leave the first without a way to stop it. */
    @Test fun `a ring takes the place of the one before it, on its way, sounding or at rest`() {
        for ((prepares, since) in listOf(5_000 to 1_000L, 0 to 1_000L, 0 to 4_500L)) {
            play(length = 4_000, prepares = prepares, vibrate = true)
            after(since)
            val before = players.single()
            assertEquals(since == 1_000L && prepares == 0, before.isReallyPlaying)
            play(length = 4_000, vibrate = true)
            assertTrue("$since", let(before))
            after(20)
            assertTrue(vibrator.isVibrating)
            after(1_700)
            assertTrue(players.single().isReallyPlaying)
            assertEquals("of the new one only", listOf(OwnRing.HEARD), said)
            phone.stop("answered")
            assertTrue(let(players.single()))
        }
    }

    /** Android knows one vibration per app, and on the bench it took 2 s to let a player go. */
    @Test fun `the ring that goes never ends the vibration of the one that comes`() {
        val waiting = mutableListOf<Runnable>()
        val slow = AndroidRingPhone(ctx, background = { waiting += it }, thread = { it(Looper.getMainLooper()) })

        fun getOn(lastFirst: Boolean = false) {
            val now = if (lastFirst) waiting.reversed() else waiting.toList()
            waiting.clear()
            now.forEach { it.run() }
        }
        for (lastFirst in listOf(false, true)) {
            play(length = 9_000, vibrate = true, on = slow)
            getOn()
            assertTrue(vibrator.isVibrating)
            play(length = 9_000, vibrate = true, on = slow)
            getOn(lastFirst)
            assertTrue("last first: $lastFirst", vibrator.isVibrating)
            // the vibration is all there is of it
            play(length = 9_000, sound = false, vibrate = true, on = slow)
            getOn(lastFirst)
            assertEquals(listOf(OwnRing.HEARD), said)
            assertTrue("last first: $lastFirst", vibrator.isVibrating)
            play(length = 9_000, vibrate = false, on = slow)
            getOn(lastFirst)
            assertFalse("the new one doesn't vibrate", vibrator.isVibrating)
            // one that is answered before its own vibration began: the last one's goes too
            play(length = 9_000, vibrate = true, on = slow)
            getOn()
            play(length = 9_000, vibrate = true, on = slow)
            slow.stop("answered")
            getOn(lastFirst)
            assertFalse("answered", vibrator.isVibrating)
        }
        play(length = 9_000, vibrate = true, on = slow)
        getOn()
        slow.stop("answered")
        waiting.removeAt(0).run()
        assertFalse("it doesn't wait for the player", vibrator.isVibrating)
        assertFalse(let(players.last()))
        getOn()
        assertTrue(let(players.last()))
    }

    /** Android's own alarm tones do (`ANDROID_LOOP`), and never say that they ended: Argon is 7 s long, Oxygen 2 s. */
    @Test fun `a tone that starts over by itself has its time as any other`() {
        play(length = 7_000, startsOver = true)
        after(LiveNotification.RING_WINDOW_MS - 300)
        assertTrue(players.last().isReallyPlaying)
        after(700)
        assertFalse(players.last().isReallyPlaying)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        audio.mode = AudioManager.MODE_IN_CALL
        play(length = 2_070, startsOver = true)
        after(AndroidRingPhone.IN_CALL_MS - 300)
        assertTrue(players.last().isReallyPlaying)
        after(700)
        assertFalse(players.last().isReallyPlaying)
        // *Close* 3 s into it (the car test, 24 December: it went on for 7 s)
        audio.mode = AudioManager.MODE_NORMAL
        play(length = 2_070, startsOver = true)
        after(3_100)
        assertEquals(listOf(OwnRing.HEARD), said)
        phone.stop("its page was closed")
        assertFalse(players.last().isReallyPlaying)
        assertTrue(let(players.single()))
        after(20_000)
        assertEquals("nothing comes after it", 1, players.size)
    }

    @Test fun `once heard it has twice its time at most, however slowly it goes on`() {
        play(length = 60_000) { for (at in 2_000..20_000 step 500) scheduleBufferUnderrunAtOffset(at, 3_000) }
        after(1_700)
        assertEquals(listOf(OwnRing.HEARD), said)
        after(2 * LiveNotification.RING_WINDOW_MS - 1_000)
        assertEquals(listOf(OwnRing.HEARD), said)
        after(1_500)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertTrue(let(players.last()))
    }

    /** Up to a minute lies between the two on a slow phone. */
    @Test fun `it sounds as the phone is when it starts, not when it was asked for`() {
        play(length = 9_000, prepares = 3_000)
        after(1_000)
        audio.mode = AudioManager.MODE_IN_CALL
        after(2_500)
        assertEquals("maybe at the ear", AndroidRingPhone.IN_CALL_VOLUME, players.last().leftVolume, 0f)
        assertTrue(players.last().isReallyPlaying)
        after(AndroidRingPhone.IN_CALL_MS)
        assertFalse(players.last().isReallyPlaying)
        play(length = 9_000, prepares = 3_000)
        after(1_000)
        audio.mode = AudioManager.MODE_NORMAL
        after(2_000 + 4_000)
        assertEquals("they have hung up", 1f, players.last().leftVolume, 0f)
        assertTrue(players.last().isReallyPlaying)
        // nobody can hear it any more
        play(length = 9_000, prepares = 3_000)
        after(1_000)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        after(6_000)
        assertEquals(listOf(OwnRing.NONE), said)
        assertTrue(players.all(::let))
    }

    /** The owner, 24 December: a phone that rings isn't at the ear yet, a second later it may be. */
    @Test fun `while the phone rings with a call it is as loud and as long as ever, until somebody picks up`() {
        audio.mode = AudioManager.MODE_RINGTONE
        play(length = 60_000)
        after(LiveNotification.RING_WINDOW_MS - 500)
        assertEquals(1f, players.last().leftVolume, 0f)
        assertTrue(players.last().isReallyPlaying)
        after(1_000)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        // picked up right away: quiet, and short from its first sound on
        play(length = 60_000)
        after(1_000)
        assertEquals(1f, players.last().leftVolume, 0f)
        audio.mode = AudioManager.MODE_IN_CALL
        after(200)
        assertEquals(AndroidRingPhone.IN_CALL_VOLUME, players.last().leftVolume, 0f)
        assertEquals(AndroidRingPhone.IN_CALL_VOLUME, players.last().rightVolume, 0f)
        assertTrue(players.last().isReallyPlaying)
        // they hang up, the phone still at the ear
        audio.mode = AudioManager.MODE_NORMAL
        after(200)
        assertEquals(AndroidRingPhone.IN_CALL_VOLUME, players.last().leftVolume, 0f)
        after(AndroidRingPhone.IN_CALL_MS)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertFalse(players.last().isReallyPlaying)
        // picked up after it has sounded for longer than it may in a call: it ends there
        audio.mode = AudioManager.MODE_RINGTONE
        play(length = 60_000)
        after(5_000)
        assertTrue(players.last().isReallyPlaying)
        audio.mode = AudioManager.MODE_IN_CALL
        after(200)
        assertFalse(players.last().isReallyPlaying)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
    }

    /** An alert at a low notification volume is below a call's eighth of the alarm volume already. */
    @Test fun `a quiet alert doesn't get louder as somebody picks up, only short`() {
        audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION, 3, 0)
        audio.mode = AudioManager.MODE_RINGTONE
        play(length = 60_000, alarm = false)
        after(1_000)
        val before = players.last().leftVolume
        assertTrue("$before", before < AndroidRingPhone.IN_CALL_VOLUME)
        audio.mode = AudioManager.MODE_IN_CALL
        after(200)
        assertEquals(before, players.last().leftVolume, 0f)
        assertTrue(players.last().isReallyPlaying)
        after(AndroidRingPhone.IN_CALL_MS)
        assertFalse(players.last().isReallyPlaying)
    }

    /** Calls that Android doesn't know as one, by the app that has them: its voices as they are heard ([audible]) or its microphone. */
    private fun internetCall(
        on: Boolean,
        audible: Boolean = true,
    ) {
        val voices = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build()
        shadowOf(audio).setActivePlaybackConfigurationsFor(listOf(voices).filter { on && audible })
        val microphone = MediaRecorder.AudioSource.VOICE_COMMUNICATION
        shadowOf(audio).setActiveRecordingConfigurations(if (on && !audible) listOf(records(microphone)) else emptyList(), false)
    }

    private fun records(source: Int) = shadowOf(audio).createActiveRecordingConfiguration(1, source, "some.app")

    /** Android says that the phone rings, also while somebody talks in another app: its own calls come first. */
    @Test fun `while a call rings beside an internet call it is quiet and short, never loud at the ear`() {
        for (audible in listOf(true, false)) {
            audio.mode = AudioManager.MODE_RINGTONE
            internetCall(on = true, audible)
            play(length = 60_000)
            after(200)
            assertEquals(AndroidRingPhone.IN_CALL_VOLUME, players.last().leftVolume, 0f)
            assertTrue(players.last().isReallyPlaying)
            after(AndroidRingPhone.IN_CALL_MS + 300)
            assertFalse(players.last().isReallyPlaying)
            // they start to talk only as it sounds
            internetCall(on = false)
            play(length = 60_000)
            after(1_000)
            assertEquals(1f, players.last().leftVolume, 0f)
            internetCall(on = true, audible)
            after(200)
            assertEquals(AndroidRingPhone.IN_CALL_VOLUME, players.last().leftVolume, 0f)
            internetCall(on = false)
        }
    }

    /** Telecom leaves the mode as it was while a screened call rings on. */
    @Test fun `a screened call that rings on is a ringing call`() {
        audio.mode = AudioManager.MODE_CALL_SCREENING
        // the phone listens for "answer"
        shadowOf(audio).setActiveRecordingConfigurations(listOf(records(MediaRecorder.AudioSource.VOICE_RECOGNITION)), false)
        play(length = 60_000)
        after(LiveNotification.RING_WINDOW_MS - 500)
        assertEquals(1f, players.last().leftVolume, 0f)
        assertTrue(players.last().isReallyPlaying)
        audio.mode = AudioManager.MODE_IN_CALL
        after(200)
        assertFalse("picked up", players.last().isReallyPlaying)
    }

    /** Half a second of sound, of which a slow mixer has taken nothing when Android says by the clock that it is complete. */
    @Test fun `a sound that is complete before any of it came out makes way for the phone's own`() {
        play(length = 511, prepares = 1_000)
        after(1_000)
        players.last().doStop()
        players.last().invokeCompletionListener()
        after(AndroidRingPhone.REST_MS - 100)
        assertEquals(emptyList<OwnRing>(), said)
        assertFalse("maybe it comes out just now", let(players.single()))
        after(100 + 1_000 + 700)
        assertEquals(2, players.size)
        assertTrue(let(players.first()))
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
    }

    @Test fun `in a call it sounds for its short time from its first sound on, however late that is`() {
        audio.mode = AudioManager.MODE_IN_CALL
        play(length = 9_000, prepares = 6_000)
        after(6_000 + 1_000)
        assertTrue(players.last().isReallyPlaying)
        after(AndroidRingPhone.IN_CALL_MS)
        assertEquals(listOf(OwnRing.HEARD, OwnRing.ENDED), said)
        assertFalse(players.last().isReallyPlaying)
        // and a long sound of the person's own for its ten seconds
        audio.mode = AudioManager.MODE_NORMAL
        play(length = 60_000)
        after(LiveNotification.RING_WINDOW_MS - 500)
        assertTrue(players.last().isReallyPlaying)
        after(1_000)
        assertFalse(players.last().isReallyPlaying)
    }

    /** #367, #372: on the bench Android took 1.8 s to say yes to the request that the music stops. */
    @Test fun `the sound waits neither for the music to stop nor for the vibration`() {
        val waiting = mutableListOf<Runnable>()
        val slow = AndroidRingPhone(ctx, background = { waiting += it }, thread = { it(Looper.getMainLooper()) })
        play(length = 4_000, vibrate = true, on = slow)
        after(1_700)
        assertEquals(listOf(OwnRing.HEARD), said)
        assertEquals("nobody was asked yet", null, shadowOf(audio).lastAudioFocusRequest)
        slow.stop("answered")
        // Android gets on with it only now, the last thing first: nothing is left behind
        while (waiting.isNotEmpty()) waiting.removeAt(waiting.lastIndex).run()
        assertTrue(let(players.last()))
        val music = shadowOf(audio)
        assertEquals(music.lastAudioFocusRequest?.audioFocusRequest, music.lastAbandonedAudioFocusRequest)
        assertFalse(vibrator.isVibrating)
        // answered as its player gets ready, which Android can't take back in time
        play(length = 4_000, prepares = 1_000, on = slow)
        after(500)
        slow.stop("answered")
        after(1_000)
        assertFalse(players.last().isReallyPlaying)
        assertEquals(emptyList<OwnRing>(), said)
    }

    @Test fun `the music goes on as the sound ends, is stopped or can't come`() {
        val music = shadowOf(audio)

        fun given(): Boolean {
            val back = music.lastAbandonedAudioFocusRequest ?: return false
            return back === music.lastAudioFocusRequest?.audioFocusRequest
        }
        play(length = 2_000)
        after(500)
        assertFalse(given())
        after(1_700)
        assertTrue("ended", given())
        play(length = 4_000)
        after(500)
        assertFalse(given())
        phone.stop("answered")
        assertTrue("stopped", given())
        play(length = 4_000)
        after(500)
        players.last().doStop()
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(4_000, 1_000_000) }
        after(2 * AndroidRingPhone.STUCK_MS + 500)
        assertEquals(listOf(OwnRing.NONE), said)
        assertTrue("stuck", given())
        // the phone's own sound in place of the alert's: the music is asked once, and given back once
        play(length = 2_000)
        after(500)
        val asked = music.lastAudioFocusRequest?.audioFocusRequest
        players.last().invokeErrorListener(MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        after(1_000)
        assertEquals(2, players.size)
        assertTrue(asked === music.lastAudioFocusRequest?.audioFocusRequest)
        after(1_500)
        assertTrue("ended", given())
    }

    @Test fun `each ring has a thread of its own, which ends with it`() {
        val made = CountDownLatch(1)
        var on = ""
        val phone = AndroidRingPhone(ctx)
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(60_000, 0) }
        ShadowMediaPlayer.setCreateListener { _, _ ->
            on = Thread.currentThread().name
            made.countDown()
        }
        phone.play(facts(alarm = true), sound = true, vibrate = false) { }
        assertTrue(made.await(20, TimeUnit.SECONDS))
        assertEquals("own ring", on)

        fun alive() = Thread.getAllStackTraces().keys.any { it.name == "own ring" }
        assertTrue(alive())
        phone.stop("answered")
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (alive() && System.nanoTime() < until) Thread.sleep(20)
        assertFalse(alive())
    }

    /** It rings as an alarm, whatever the alert is set to. */
    @Test fun `where Android lets no alarm be heard, an alert at notification volume isn't said to have rung`() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        assertTrue("Android would sound it", sounds(alarm = false))
        play(length = 4_000, alarm = false)
        assertEquals(listOf(OwnRing.NONE), said)
        assertEquals("no player that nobody hears", 0, players.size)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        play(length = 4_000, alarm = false)
        assertEquals(listOf(OwnRing.NONE), said)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        play(length = 4_000, alarm = false)
        after(1_700)
        assertEquals(listOf(OwnRing.HEARD), said)
    }

    @Test fun `an alert at notification volume is that loud on the alarm volume, never louder than it`() {
        assertEquals(1f, AndroidRingPhone.volumeFor(wantedDb = -10f, alarmDb = -10f), 0.001f)
        assertEquals(0.5f, AndroidRingPhone.volumeFor(wantedDb = -16f, alarmDb = -10f), 0.01f)
        assertEquals("the alarm volume is the quieter one", 1f, AndroidRingPhone.volumeFor(wantedDb = -5f, alarmDb = -20f), 0.001f)
        assertEquals("never silent", 0.05f, AndroidRingPhone.volumeFor(wantedDb = Float.NEGATIVE_INFINITY, alarmDb = 0f), 0.001f)
    }

    /** #129, #183: Android's answer wins when it gives one, else the person's. */
    @Test fun `whether Android only vibrates while the phone is in use`() {
        assertTrue(NotificationCooldown.appPlays(vibrateOnly = true, answer = UnlockedSound.Heard))
        assertFalse(NotificationCooldown.appPlays(vibrateOnly = false, answer = UnlockedSound.OnlyVibrated))
        assertTrue(NotificationCooldown.appPlays(vibrateOnly = null, answer = UnlockedSound.OnlyVibrated))
        assertFalse(NotificationCooldown.appPlays(vibrateOnly = null, answer = UnlockedSound.Heard))
        assertFalse(NotificationCooldown.appPlays(vibrateOnly = null, answer = UnlockedSound.Unchecked))
    }

    @Test fun `stored answers read back, anything else is not answered`() {
        UnlockedSound.entries.forEach { assertEquals(it, UnlockedSound.of(it.wire)) }
        assertEquals(UnlockedSound.Unchecked, UnlockedSound.of("app"))
    }

    /** Android Auto as other apps see it: what it answers with. */
    class Auto : ContentProvider() {
        var answers: () -> Cursor? = { null }

        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor? = answers()

        override fun getType(uri: Uri): String? = null

        override fun insert(
            uri: Uri,
            values: ContentValues?,
        ): Uri? = null

        override fun delete(
            uri: Uri,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<String>?,
        ) = 0
    }

    /** The resolver's own query, which ties the asking app to the other one's process: none may reach it. */
    @Implements(ContentResolver::class)
    class Tied : ShadowContentResolver() {
        @Implementation
        public override fun query(
            uri: Uri?,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor? = throw IllegalStateException("Android would end this app with the other one")
    }

    /** Play may update Android Auto at any moment, a ring's included. */
    @Test
    @Config(sdk = [36], shadows = [Tied::class])
    fun `Android Auto is asked in a way that can't take this app down with it`() {
        val auto = Robolectric.setupContentProvider(Auto::class.java, "androidx.car.app.connection")

        fun says(state: Int) = MatrixCursor(arrayOf("CarConnectionState")).apply { addRow(arrayOf(state)) }
        auto.answers = { says(2) }
        assertEquals(Silencer.CAR, phone.silencer())
        auto.answers = { says(0) }
        assertEquals(null, phone.silencer())
        auto.answers = { throw DeadObjectException() }
        assertEquals("it died meanwhile", null, phone.silencer())
    }

    @Test fun `from Android 17 it is heard with the service or a screen of the app in front`() {
        fun heard(
            sdk: Int,
            service: Boolean,
            inFront: Boolean,
        ) = AndroidRingPhone.heard(sdk, service) { inFront }
        assertTrue(heard(sdk = 36, service = false, inFront = false))
        assertTrue(heard(sdk = 37, service = true, inFront = false))
        assertTrue("an alarm's page", heard(sdk = 37, service = false, inFront = true))
        assertFalse(heard(sdk = 37, service = false, inFront = false))
    }

    @Test fun `a call is a call, not an app that left the phone in that mode`() {
        audio.mode = AudioManager.MODE_IN_CALL
        assertTrue(phone.inCall())
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        assertFalse("nobody talks", phone.inCall())
        audio.mode = AudioManager.MODE_NORMAL
        assertFalse(phone.inCall())
        assertEquals("no car, and Sukrara's own answer isn't given", null, phone.silencer())
    }
}
