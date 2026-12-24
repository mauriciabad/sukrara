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
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.DeadObjectException
import android.os.Looper
import android.os.VibrationEffect
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.UnlockedSound
import app.mauri.sukrara.monitor.readiness.NotificationCooldown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.Duration

/** What Sukrara's own ring goes by (#372): each choice of the person that keeps an alert quiet keeps it quiet here too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidRingPhoneTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val phone = AndroidRingPhone(ctx, background = { it.run() })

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

    @Test fun `No sound chosen in Sukrara only vibrates`() {
        val quiet = AndroidRingPhone(ctx, noSound = { it == AlertKind.LOW })
        val low = quiet.facts(AlertChannels.id(ctx, AlertKind.LOW, alarm = true), AlertKind.LOW, alarm = true)
        assertFalse(low.sounds)
        assertTrue(low.vibrates)
        assertTrue(quiet.facts(AlertChannels.id(ctx, AlertKind.HIGH, alarm = true), AlertKind.HIGH, alarm = true).sounds)
    }

    @Test fun `a sound the person chose is played, and isn't one that asks us`() {
        val chosen = "content://media/internal/audio/media/42".toUri()
        changed(alarm = true) { setSound(chosen, AlertChannels.audioAttributes(alarm = true)) }
        val facts = facts(alarm = true)
        assertEquals(chosen, facts.sound)
        assertFalse(facts.asksUs)
    }

    /** Android 13 and 14 have no effect of a channel; whatever else a phone refuses to say, the rest of the choices holds. */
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
    }

    // Sukrara's own player: whether its sound came out

    private val players = mutableListOf<ShadowMediaPlayer>()
    private var over = 0

    /** Plays an alert whose sound is [length] ms long. */
    private fun play(
        length: Int,
        alarm: Boolean = true,
    ): Boolean {
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(length, 0) }
        ShadowMediaPlayer.setCreateListener { _, shadow -> players += shadow }
        players.clear()
        over = 0
        return phone.play(facts(alarm), sound = true, vibrate = false, inCall = false) { over++ }
    }

    private fun after(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test fun `its own ring came out after a second and a half of it, or all of a shorter one`() {
        assertTrue(play(length = 4_000))
        after(1_000)
        assertFalse(phone.cameOut())
        after(600)
        assertTrue(phone.cameOut())
        assertEquals(0, over)
        after(3_000)
        assertEquals("ended", 1, over)
        play(length = 300)
        after(100)
        assertFalse(phone.cameOut())
        after(300)
        assertTrue(phone.cameOut())
        assertEquals(1, over)
    }

    @Test fun `a player that starts and stands still, or fails, hasn't sounded`() {
        assertTrue(play(length = 4_000))
        after(20)
        players.last().doStop()
        after(5_000)
        assertFalse(phone.cameOut())
        assertTrue(play(length = 4_000))
        after(20)
        players.last().invokeErrorListener(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
        after(5_000)
        assertFalse(phone.cameOut())
        assertEquals("nobody heard it to its end", 0, over)
    }

    @Test fun `a stopped ring is silent at once, and says nothing more`() {
        play(length = 4_000)
        after(1_000)
        phone.stop()
        assertFalse(players.last().isReallyPlaying)
        after(20_000)
        assertEquals(0, over)
        assertFalse(phone.cameOut())
    }

    /** It rings as an alarm, whatever the alert is set to. */
    @Test fun `where Android lets no alarm be heard, an alert at notification volume isn't said to have rung`() {
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        assertTrue("Android would sound it", sounds(alarm = false))
        assertFalse(play(length = 4_000, alarm = false))
        assertEquals("no player that nobody hears", 0, players.size)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 5, 0)
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertFalse(play(length = 4_000, alarm = false))
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertTrue(play(length = 4_000, alarm = false))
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
