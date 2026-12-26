// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Bundle
import android.os.Looper
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.core.model.WatchApps
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.monitor.AlertActionReceiver
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.util.Locale

/**
 * #417, docs/36 §15: *Separate alert notifications* where the watch's app reads the notifications by rules of its own ([PebbleWatch],
 * [GadgetbridgeWatch]). The real runtime, presenter and notifier over long lows, every post and removal told to those apps: one buzz
 * for each ring of the phone, never two of an alert on the watch, the phone's own notification with the glucose of now, a mute without a
 * typed answer, and nothing left there once the alert ended or was answered. Without such an app every post is as it always was.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], shadows = [ToldNotifications::class])
class AlertsOnAWatchTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val rig = AlertRig()
    private val t0 = rig.clock.now().epochSecond
    private val pebble = PebbleWatch()
    private val gadgetbridge = GadgetbridgeWatch()
    private val levelId = AlertNotifier.idOf(AlertGroup.LEVEL)

    private object NoCard : GlucoseAlertSink {
        override fun alert(alert: GlucoseAlert?, how: GlucoseAlertSink.Post) = Unit

        override fun showing() = true
    }

    private val runtime = rig.runtime(presenter = GlucoseAlertPresenter(AlertNotifier(ctx, canLog = { true }), NoCard, watch = { true }))

    @Before fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        ToldNotifications.reset()
        ToldNotifications.listeners += listOf(pebble, gadgetbridge)
    }

    @After fun tearDown() = ToldNotifications.reset()

    /** The apps with *notification access* on this phone. */
    private fun access(vararg packages: String) =
        Settings.Secure.putString(
            ctx.contentResolver,
            "enabled_notification_listeners",
            packages.joinToString(":") { "$it/$it.Listener" },
        )

    private fun installed(pkg: String) = shadowOf(ctx.packageManager).installPackage(PackageInfo().apply { packageName = pkg })

    private fun settings(s: AlertSettings = AlertSettings()) = runBlocking { rig.store.setSettings(s) }

    /** A reading of [mgdl] at [s] seconds after t0 (the clock moves there). */
    private fun reading(mgdl: Int, s: Long) =
        runBlocking {
            ToldNotifications.step++
            rig.clock.instant = Instant.ofEpochSecond(t0 + s)
            runtime.onState(rig.wearerState(latest = rig.reading(mgdl)).copy(monitoringStartedAt = Instant.ofEpochSecond(t0)))
        }

    private fun tick(s: Long) =
        runBlocking {
            ToldNotifications.step++
            rig.clock.instant = Instant.ofEpochSecond(t0 + s)
            runtime.tick()
        }

    private fun Notification.rings() = groupAlertBehavior != Notification.GROUP_ALERT_SUMMARY

    private fun Notification.text() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    /** The phone's posts in [id]'s place. */
    private fun posts(id: Int = levelId) = ToldNotifications.log.filter { it.id == id }.mapNotNull { it.n }

    private fun rings(id: Int = levelId) = posts(id).count { it.rings() }

    private fun level() = nm.activeNotifications.firstOrNull { it.id == levelId }?.notification

    /** A low that goes on for 40 minutes, a reading a minute that hardly ever stays the same; [each] after every one. */
    private fun longLow(each: (Int) -> Unit = {}) =
        (0..40).forEach { min ->
            val mgdl = 64 + listOf(2, 1, 0, 1, 2, 0, -1, 0)[min % 8]
            reading(mgdl, min * 60L)
            each(mgdl)
        }

    @Test fun `a long low that moves buzzes a Pebble once for each ring, and the phone shows the glucose of now`() {
        access("coredevices.coreapp")
        settings()
        longLow { mgdl ->
            level()?.let { assertEquals("the phone's own", "$mgdl mg/dL ○", it.text()) }
            assertTrue("never two of it on the watch: ${pebble.shown}", pebble.shown.values.all { it.size == 1 })
        }
        assertTrue("it repeats: ${rings()}", rings() >= 6)
        assertTrue("the phone is kept up to date in between: ${posts().size}", posts().size > 3 * rings())
        assertEquals(rings(), pebble.buzzes.size)
        assertEquals(
            "what the watch says is what the ring said",
            posts().filter { it.rings() }.map { it.text() },
            pebble.buzzes.map { it.body },
        )
        assertEquals("Gadgetbridge too", rings(), gadgetbridge.buzzes.size)
    }

    /** What it was before: the same low, the phone's posts as Android's own bridges take them. */
    @Test fun `without the watch's rules the same low buzzes a Pebble at every change and leaves a copy of each`() {
        settings()
        var most = 0
        longLow { most = maxOf(most, pebble.shown.values.maxOfOrNull { it.size } ?: 0) }
        println("before #417: ${rings()} rings, ${pebble.buzzes.size} buzzes on a Pebble, $most copies of one alert there")
        assertTrue("${pebble.buzzes.size} buzzes for ${rings()} rings", pebble.buzzes.size > 3 * rings())
        assertTrue("$most copies", most > 5)
    }

    /** Pebble's app drops what says the same as the one it has: a repeat on a flat low never reached the watch. */
    @Test fun `a low that doesn't move buzzes again with each repeat`() {
        access("com.anopticlabs.gravel")
        settings()
        (0..30L).forEach { reading(62, it * 60) }
        assertTrue("it repeats: ${rings()}", rings() >= 6)
        assertEquals(rings(), pebble.buzzes.size)
        assertEquals(setOf("Low: 62 mg/dL ○"), pebble.buzzes.map { it.toString() }.toSet())
        assertEquals(1, pebble.shown[levelId]?.size)
    }

    @Test fun `a repeat on the same old reading buzzes too`() {
        access("nodomain.freeyourgadget.gadgetbridge")
        settings()
        reading(62, 0)
        (1..10L).forEach { tick(it * 60) }
        assertTrue("it repeats: ${rings()}", rings() >= 2)
        assertEquals("Gadgetbridge takes only a later one", rings(), gadgetbridge.buzzes.size)
        assertEquals(rings(), pebble.buzzes.size)
        assertEquals("the header's age stays the reading's", t0, posts().last().`when` / 1000)
    }

    @Test fun `the watch mutes with one press and offers no written answers`() {
        access("coredevices.coreapp")
        settings()
        reading(62, 0)
        val watch = pebble.shown.getValue(levelId).single()
        assertEquals(listOf("Mute 30 min", "Mute 1 h", "Remind less"), watch.buttons.map { it.title.toString() })
        assertEquals(emptyList<String>(), watch.typed)
        val lengths = watch.buttons.take(2).map { shadowOf(it.actionIntent).savedIntent }
        assertEquals(List(2) { AlertActionReceiver.MUTE }, lengths.map { it.action })
        assertEquals(listOf(30, 60), lengths.map(AlertActionReceiver::minutes))
        assertEquals("low", lengths.first().getStringExtra(AlertActionReceiver.KIND))
        assertEquals(Notification.Action.SEMANTIC_ACTION_MUTE, watch.buttons.first().semanticAction)
        // the phone's own stay as they are
        val phone = level()!!.actions
        assertEquals(listOf("Treatment", "Remind less", "Mute"), phone.map { it.title.toString() })
        assertTrue(
            phone
                .last()
                .remoteInputs
                .single()
                .allowFreeFormInput,
        )
    }

    /** The phone's *Mute* offers a Pebble no length: whichever post a watch ends up with, its own buttons are on it. */
    @Test fun `the readings after a ring keep the watch's buttons on the notification`() {
        access("coredevices.coreapp")
        settings()
        reading(62, 0)
        reading(61, 60)
        assertFalse("the last post has no sound", posts().last().rings())
        val watch = Notification.WearableExtender(level()!!).actions.map { it.title.toString() }
        assertEquals(listOf("Mute 30 min", "Mute 1 h", "Remind less"), watch)
    }

    @Test fun `the person's own length is one of the two`() {
        assertEquals(listOf(30, 60), AlertActions.onWatchMutes(AlertSettings().muteChoices()))
        assertEquals(listOf(45, 60), AlertActions.onWatchMutes(listOf(45, 15, 30, 60, 120)))
        assertEquals(listOf(60, 120), AlertActions.onWatchMutes(listOf(60, 15, 30, 120)))
        assertEquals("none longer: the next shorter", listOf(120, 240), AlertActions.onWatchMutes(listOf(240, 15, 30, 60, 120)))
        assertEquals(emptyList<Int>(), AlertActions.onWatchMutes(emptyList()))
    }

    @Test fun `a length counts only in range, named by the button or typed`() {
        fun named(min: Int) = AlertActionReceiver.minutes(Intent().putExtra(AlertActionReceiver.MINUTES, min))
        assertEquals(30, named(30))
        assertNull(named(0))
        assertNull(named(721))
        val typed = Intent()
        val input = RemoteInput.Builder(AlertActionReceiver.TYPED).build()
        RemoteInput.addResultsToIntent(arrayOf(input), typed, Bundle().apply { putCharSequence(AlertActionReceiver.TYPED, "1h") })
        assertEquals(60, AlertActionReceiver.minutes(typed))
        assertNull(AlertActionReceiver.minutes(Intent()))
    }

    @Test fun `back in range the alert leaves the watch, also after its value moved`() {
        access("coredevices.coreapp")
        settings()
        reading(62, 0)
        reading(64, 60)
        assertEquals(setOf(levelId), pebble.shown.keys)
        reading(85, 120)
        assertNull(level())
        assertEquals(emptySet<Int>(), pebble.shown.keys)
        assertEquals(emptySet<Int>(), gadgetbridge.shown.keys)
        assertEquals("nothing buzzed for it", 1, pebble.buzzes.size)
    }

    @Test fun `muted, the alert leaves the watch without a buzz and the note is on the phone only`() {
        access("coredevices.coreapp")
        settings()
        reading(62, 0)
        reading(64, 60)
        runBlocking { runtime.mute("low", 30) }
        assertEquals(
            "the phone's note",
            ctx.getString(R.string.alert_action_unmute),
            level()!!
                .actions
                .last()
                .title
                .toString(),
        )
        assertEquals(emptySet<Int>(), pebble.shown.keys)
        assertEquals(emptySet<Int>(), gadgetbridge.shown.keys)
        assertEquals(1, pebble.buzzes.size)
        assertEquals(1, gadgetbridge.buzzes.size)
        // the mute over and still low: it rings, on the watch too
        (3..40L).forEach { reading(62, it * 60) }
        assertTrue(rings() > 1)
        assertEquals(rings(), pebble.buzzes.size)
    }

    /** The phone's own *Mute* takes an answer: Android holds the notification then, until it is posted again. */
    @Test fun `muted with a length picked on the phone's notification, it leaves the watch a moment later`() {
        access("coredevices.coreapp")
        settings()
        reading(62, 0)
        ToldNotifications.replied(levelId)
        runBlocking { runtime.mute("low", 30) }
        assertEquals("not yet", setOf(levelId), pebble.shown.keys)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(emptySet<Int>(), pebble.shown.keys)
        assertEquals(emptySet<Int>(), gadgetbridge.shown.keys)
        assertEquals(
            "the note is still on the phone",
            ctx.getString(R.string.alert_action_unmute),
            level()!!
                .actions
                .last()
                .title
                .toString(),
        )
        assertEquals(1, pebble.buzzes.size)
    }

    @Test fun `an alert that rings in that moment stays`() {
        access("coredevices.coreapp")
        settings()
        reading(62, 0)
        ToldNotifications.replied(levelId)
        runBlocking { runtime.mute("low", 30) }
        reading(260, 1)
        val rang = level()!!.title()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(rang, level()!!.title())
        assertEquals(
            "the high is on the watch",
            listOf(rang),
            pebble.shown.values
                .flatten()
                .map { it.title },
        )
    }

    @Test fun `swiped away on the phone it leaves the watch, and its next ring brings it back`() {
        access("coredevices.coreapp")
        settings()
        reading(62, 0)
        nm.cancel(levelId)
        assertEquals(emptySet<Int>(), pebble.shown.keys)
        reading(63, 60)
        assertEquals(emptySet<Int>(), pebble.shown.keys)
        reading(62, 300)
        assertEquals(2, rings())
        assertEquals(2, pebble.buzzes.size)
    }

    /** A milder kind, shown without sound, isn't news for the wrist either; when that one rings, it is. */
    @Test fun `a very low that gets better doesn't buzz until it rings`() {
        access("coredevices.coreapp")
        settings()
        reading(56, 0)
        reading(54, 60)
        assertEquals(listOf("Low", "Very low"), pebble.buzzes.map { it.title })
        reading(57, 120)
        assertEquals("Low", level()!!.title())
        assertEquals(2, pebble.buzzes.size)
        (3..12L).forEach { reading(57, it * 60) }
        assertEquals(rings(), pebble.buzzes.size)
        assertEquals("Low", pebble.buzzes.last().title)
    }

    @Test fun `a pump alarm that repeats buzzes each time`() {
        access("coredevices.coreapp")
        val notifier = AlertNotifier(ctx)
        val id = NotificationIds.pumpAlert(PumpAlertKind.STOPPED.ordinal)
        val cause = PumpAlarm(AlarmKind.Occlusion, t = t0)
        notifier.showPump(PumpAlertKind.STOPPED, cause, "Ana", silent = false)
        notifier.showPump(PumpAlertKind.STOPPED, cause, "Ana", silent = true)
        notifier.showPump(PumpAlertKind.STOPPED, cause, "Ana", silent = false)
        assertEquals(2, rings(id))
        assertEquals(2, pebble.buzzes.size)
        assertEquals(1, pebble.shown[id]?.size)
        notifier.clearPump(PumpAlertKind.STOPPED)
        assertEquals(emptySet<Int>(), pebble.shown.keys)
    }

    /** The very same posts as before: nothing marked, nothing for a watch, nothing taken away before it is posted again. */
    @Test fun `without such an app nothing of it is on the notifications`() {
        settings()
        longLow()
        assertFalse(posts().isEmpty())
        for (n in posts()) {
            assertEquals(0, n.flags and Notification.FLAG_LOCAL_ONLY)
            assertEquals(emptyList<Notification.Action>(), Notification.WearableExtender(n).actions)
        }
        // never taken away right before it rings, as it is for such an app
        val steps =
            ToldNotifications.log
                .filter { it.id == levelId }
                .groupBy { it.step }
                .values
        assertTrue(steps.none { step -> step.any { it.n == null } && step.any { it.n?.rings() == true } })
    }

    @Test fun `only an app that reads the notifications counts, and none beside Android's own bridge`() {
        assertFalse(WatchReaders.on(ctx))
        installed("coredevices.coreapp")
        assertFalse("installed, without access", WatchReaders.on(ctx))
        access("com.google.android.projection.gearhead", "app.somebody.else")
        assertFalse(WatchReaders.on(ctx))
        for (reader in WatchApps.READERS) {
            access("com.google.android.projection.gearhead", reader)
            assertTrue(reader, WatchReaders.on(ctx))
        }
        installed("com.google.android.apps.wear.companion")
        assertFalse("a Wear OS watch may be the one that is worn", WatchReaders.on(ctx))
    }
}
