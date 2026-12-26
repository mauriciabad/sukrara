// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.KindRule
import app.mauri.sukrara.alerts.PumpAlertKind
import app.mauri.sukrara.alerts.Side
import app.mauri.sukrara.core.model.ReadingTrend
import app.mauri.sukrara.core.model.TrendFrom
import app.mauri.sukrara.core.model.TrendRate
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.monitor.R
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale
import kotlin.random.Random

/** #417: what rings, in every order, for a phone and a watch whose app reads the notifications ([AlertsOnAWatchTest]). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], shadows = [ToldNotifications::class])
class AlertsOnAWatchOrderTest {
    @get:Rule
    val sentLog = SentLog()

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private var pebble = PebbleWatch()
    private var gadgetbridge = GadgetbridgeWatch()
    private val levelId = AlertNotifier.idOf(AlertGroup.LEVEL)
    private val t0 = 1_760_000_040L

    private object NoCard : GlucoseAlertSink {
        override fun alert(alert: GlucoseAlert?, how: GlucoseAlertSink.Post) = Unit

        override fun showing() = true
    }

    @Before fun setUp() {
        Locale.setDefault(Locale.ENGLISH)
        ToldNotifications.reset()
        ToldNotifications.listeners += listOf(pebble, gadgetbridge)
    }

    @After fun tearDown() = ToldNotifications.reset()

    private fun up(id: Int) = nm.activeNotifications.firstOrNull { it.id == id }?.notification

    private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

    private fun Notification.saysWhen() = extras.getBoolean(Notification.EXTRA_SHOW_WHEN)

    private fun Notification.rings() = groupAlertBehavior == Notification.GROUP_ALERT_ALL

    /** Gadgetbridge drops one whose time isn't later than the last one's of Sukrara: a pump alarm says when it began. */
    @Test fun `a pump alarm that began before the last alert reaches Gadgetbridge, and says no wrong time on the phone`() {
        readersOn(ctx, "nodomain.freeyourgadget.gadgetbridge")
        val notifier = AlertNotifier(ctx)
        val id = NotificationIds.pumpAlert(PumpAlertKind.STOPPED.ordinal)
        val cause = PumpAlarm(AlarmKind.Occlusion, t = t0)
        notifier.showPump(PumpAlertKind.STOPPED, cause, "Ana", silent = false)
        assertTrue(up(id)!!.saysWhen())
        notifier.show(firingOf(AlertKind.HIGH, 260, t0 + 600), AlertSettings(), silent = false, who = "Ana", relaxedMin = 0, now = t0 + 600)
        notifier.showPump(PumpAlertKind.STOPPED, cause, "Ana", silent = false)
        assertEquals(3, gadgetbridge.buzzes.size)
        assertFalse("not the time of another alert", up(id)!!.saysWhen())
        notifier.showPump(PumpAlertKind.STOPPED, cause, "Ana", silent = true)
        assertEquals("its own again", t0, up(id)!!.`when` / 1000)
        assertTrue(up(id)!!.saysWhen())
    }

    /** No data rings by the time it is; the reading that ends it is a minute or two old where it comes over the internet. */
    @Test fun `a low that ends no data reaches Gadgetbridge at once`() {
        readersOn(ctx, "nodomain.freeyourgadget.gadgetbridge")
        val notifier = AlertNotifier(ctx)
        val gone = firingOf(AlertKind.NO_DATA, 90, t0, at = t0 + 1200)
        notifier.show(gone, AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0 + 1200)
        notifier.clear(AlertGroup.NO_DATA)
        notifier.show(firingOf(AlertKind.LOW, 62, t0 + 1140), AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0 + 1230)
        assertEquals(listOf("Low"), gadgetbridge.buzzes.drop(1).map { it.title })
        assertFalse("not the age of another alert", up(levelId)!!.saysWhen())
        notifier.show(firingOf(AlertKind.LOW, 63, t0 + 1200), AlertSettings(), silent = true, who = null, relaxedMin = 0, now = t0 + 1290)
        assertEquals(t0 + 1200, up(levelId)!!.`when` / 1000)
        assertTrue(up(levelId)!!.saysWhen())
    }

    /** Readings stopped, the low repeats on its last one, and Android ended the app meanwhile: the watch's app remembers what was said. */
    @Test fun `a repeat on the same reading reaches Gadgetbridge after a restart of the app too`() {
        readersOn(ctx, "nodomain.freeyourgadget.gadgetbridge")
        val low = firingOf(AlertKind.LOW, 62, t0)
        val before = AlertNotifier(ctx)
        before.show(low, AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0)
        before.show(low, AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0 + 300)
        val after = AlertNotifier(ctx)
        after.show(low, AlertSettings(), silent = true, who = null, relaxedMin = 0, now = t0 + 400)
        after.show(low, AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0 + 600)
        assertEquals(3, gadgetbridge.buzzes.size)
        assertEquals("the reading's age", t0, up(levelId)!!.`when` / 1000)
        assertTrue(up(levelId)!!.saysWhen())
    }

    /** #368: with an alarm's page in front the notification says an old time so that it doesn't come down over the page. */
    @Test fun `an alarm that rings with its page in front keeps its old time`() {
        readersOn(ctx, PEBBLE_APP)
        val notifier = AlertNotifier(ctx)
        val low = firingOf(AlertKind.VERY_LOW, 50, t0)
        notifier.show(low, AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0)
        notifier.show(low, AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0 + 300, onPage = true)
        assertTrue(up(levelId)!!.`when` <= (t0 + 300 - 24 * 3600) * 1000)
    }

    /** The note that waits for a second to take its alert off the watch must not come over what rings meanwhile, a stand-in too. */
    @Test fun `a problem notice in the second after a mute stays`() {
        readersOn(ctx, PEBBLE_APP)
        val waiting = mutableListOf<() -> Unit>()
        val notifier = AlertNotifier(ctx, later = { _, run -> waiting += run })
        notifier.show(firingOf(AlertKind.LOW, 62, t0), AlertSettings(), silent = false, who = null, relaxedMin = 0, now = t0)
        ToldNotifications.replied(levelId)
        notifier.showMuted(AlertGroup.LEVEL, Side.LOW, AlertKind.LOW, until = t0 + 1800, AlertSettings(), t0)
        notifier.showProblem(AlertGroup.LEVEL, AlertKind.HIGH, silent = false)
        waiting.forEach { it() }
        assertEquals(ctx.getString(R.string.alert_problem_title), up(levelId)!!.title())
    }

    /** What the phone shows after a step, and what rang in it. */
    private data class Step(val shown: Map<Int, String>, val rang: List<String>)

    private fun Notification.said() =
        listOf(
            title(),
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
            channelId,
            category,
            actions.orEmpty().map { it.title },
            timeoutAfter,
        ).joinToString("|")

    /**
     * Hours of a glucose that goes everywhere, with gaps, readings that come late, mutes, *Remind less*, swipes and restarts of the app,
     * the same for each [seed]; [reader]: with a watch app that reads the notifications. What the phone showed and rang at each step.
     */
    private fun walk(seed: Int, reader: Boolean): List<Step> {
        val random = Random(seed)
        ToldNotifications.reset()
        nm.cancelAll()
        pebble = PebbleWatch()
        gadgetbridge = GadgetbridgeWatch()
        ToldNotifications.listeners += listOf(pebble, gadgetbridge)
        if (reader) readersOn(ctx, PEBBLE_APP) else readersOn(ctx)
        val rig = AlertRig()
        val start = rig.clock.now().epochSecond
        val fast = KindRule(on = true, threshold = 2.0, repeatMin = 5)
        runBlocking {
            val s = AlertSettings()
            rig.store.setSettings(s.copy(rules = s.rules + mapOf(AlertKind.FALLING_FAST to fast, AlertKind.RISING_FAST to fast)))
        }

        fun begin() = rig.runtime(presenter = GlucoseAlertPresenter(AlertNotifier(ctx, canLog = { true }), NoCard, watch = { true }))
        var runtime = begin()
        val steps = mutableListOf<Step>()
        var mgdl = 100
        var drift = -2
        var gap = 0
        for (min in 0 until 240) {
            ToldNotifications.step = min
            val logged = ToldNotifications.log.size
            rig.clock.instant = Instant.ofEpochSecond(start + min * 60L)
            if (random.nextInt(12) == 0) drift = random.nextInt(-6, 7)
            mgdl = (mgdl + drift + random.nextInt(-2, 3)).coerceIn(42, 330)
            if (mgdl == 42 || mgdl == 330) drift = -drift
            if (gap == 0 && random.nextInt(60) == 0) gap = 26
            val late = if (random.nextInt(6) == 0) 40L else 0L
            val act = random.nextInt(40)
            if (act == 8) nm.cancel(levelId)
            runBlocking {
                if (gap > 0) {
                    gap--
                    runtime.tick()
                } else {
                    val r = rig.reading(mgdl, Instant.ofEpochSecond(start + min * 60L - late))
                    val rate = drift.toDouble()
                    val moving = r.copy(trend = ReadingTrend(rate, TrendRate.plainBand(rate), TrendFrom.entries.first(), held = rate))
                    runtime.onState(rig.wearerState(latest = moving).copy(monitoringStartedAt = Instant.ofEpochSecond(start)))
                }
                when (act) {
                    0 -> runtime.mute("low", 30)
                    1 -> runtime.mute("high", 60)
                    2 -> runtime.unmute("low")
                    3 -> runtime.remindLess("very_low")
                    4 -> runtime.remindLess("high")
                    5 -> runtime.reshow("low")
                    6 -> runtime.retell()
                    else -> Unit
                }
            }
            // Android ended the app and started it again: what is up stays
            if (act == 7) runtime = begin()
            val now = ToldNotifications.log.drop(logged).filter { it.id != NotificationIds.ALERTS_SUMMARY }
            val rang = now.mapNotNull { it.n }.filter { it.rings() }
            steps +=
                Step(
                    nm.activeNotifications.filter { it.id != NotificationIds.ALERTS_SUMMARY }.associate { it.id to it.notification.said() },
                    rang.map { it.said() },
                )
            if (reader) {
                val at = "seed $seed, minute $min"
                assertEquals("$at: a Pebble buzzes once for each ring", steps.sumOf { it.rang.size }, pebble.buzzes.size)
                assertEquals("$at: Gadgetbridge too", steps.sumOf { it.rang.size }, gadgetbridge.buzzes.size)
                assertTrue("$at: never two of one", pebble.shown.values.all { it.size == 1 })
                assertTrue(
                    "$at: nothing on the watch that isn't on the phone",
                    steps
                        .last()
                        .shown.keys
                        .containsAll(pebble.shown.keys),
                )
            }
        }
        return steps
    }

    @Test fun `whatever happens, the phone shows and rings the same with a watch as without`() {
        var rang = 0
        for (seed in 1..SEEDS) {
            val without = walk(seed, reader = false)
            val with = walk(seed, reader = true)
            without.zip(with).forEachIndexed { min, (a, b) -> assertEquals("seed $seed, minute $min", a, b) }
            rang += with.sumOf { it.rang.size }
        }
        assertTrue("it rings: $rang", rang > 10 * SEEDS)
    }

    private companion object {
        const val SEEDS = 12
    }
}
