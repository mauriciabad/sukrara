// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.AlertSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.monitor.notify.AboutToSound
import app.mauri.sukrara.monitor.notify.GlucoseAlert
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The treatment form's microphone gives way to an alert's sound (#200), and no alert knows of it: what Android is asked to show and to
 * sound is the same, in the same order, whether somebody listens or not, and also when the microphone's side fails or hangs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], shadows = [ToldNotifications::class])
class AlertWhileItListensTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val nm = ctx.getSystemService(NotificationManager::class.java)

    /** What the app did, in order: [AHEAD], each post ("ring …" or "show …") and each removal. */
    private val did = mutableListOf<String>()
    private val failed = CountDownLatch(1)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> failed.countDown() })
    private val hangs = CountDownLatch(1)

    @After fun tearDown() {
        hangs.countDown()
        scope.cancel()
        ToldNotifications.reset()
    }

    private inner class Shade : MirroringWatch() {
        override fun posted(id: Int, n: Notification, at: Long) {
            if (n.has(Notification.FLAG_GROUP_SUMMARY)) return
            val how = if (n.groupAlertBehavior == Notification.GROUP_ALERT_SUMMARY) "show" else "ring"
            did += "$how $id on ${n.channelId}, ${n.category}, flags ${n.flags}, at ${n.`when`}: ${n.words(Notification.EXTRA_TITLE)}"
        }

        override fun removed(id: Int, n: Notification) {
            if (!n.has(Notification.FLAG_GROUP_SUMMARY)) did += "remove $id"
        }
    }

    private inner class Card : GlucoseAlertSink {
        override fun alert(alert: GlucoseAlert?, how: GlucoseAlertSink.Post) {
            did +=
                "${if (how == GlucoseAlertSink.Post.RING) "ring" else "show"} ${NotificationIds.GLUCOSE} on ${alert?.channel}: ${alert?.title}"
        }

        override fun showing() = true
    }

    /**
     * An evening on a follower's phone: 40 minutes of a low, its value every minute and its repeats, a pump that is blocked, and the end of
     * the sensor. [ahead]: null = the app without it.
     */
    private fun evening(ahead: AboutToSound?, separate: Boolean, watch: Boolean): List<String> {
        nm.cancelAll()
        did.clear()
        ToldNotifications.reset()
        ToldNotifications.listeners += Shade()
        if (watch) readersOn(ctx, PEBBLE_APP) else readersOn(ctx)
        val rig = AlertRig()
        val presenter =
            GlucoseAlertPresenter(
                AlertNotifier(ctx, ahead = ahead),
                Card(),
                watch = { separate },
                canFullScreen = { false },
                onPage = { false },
                later = { _, _ -> },
            )
        val runtime = rig.runtime(presenter = presenter)
        runBlocking {
            rig.store.setSettings(AlertSettings(source = AlertSource.OWN))
            val start = rig.clock.now()
            for (min in 0..40) {
                runtime.onState(rig.followerState(rig.reading(62 + min % 3)).copy(monitoringStartedAt = start))
                rig.clock.advance(Duration.ofMinutes(1))
            }
            val now = rig.clock.now().epochSecond
            runtime.onPumpAlarms(PumpAlarmsNow(now, 300, listOf(PumpAlarm(AlarmKind.Occlusion, "occlusion", now))))
            runtime.onState(
                rig.followerState(rig.reading(120)).copy(
                    sensor = SensorState.PastEnd(rig.clock.now().minusSeconds(60)),
                    monitoringStartedAt = start,
                ),
            )
            rig.clock.advance(Duration.ofSeconds(901))
            runtime.tick()
        }
        return did.toList()
    }

    /** Somebody who does [what] when a sound sets out, on a thread of its own, there before the evening begins. */
    private fun AboutToSound.told(what: () -> Unit) {
        val there = CountDownLatch(1)
        scope.launch {
            now.collect {
                there.countDown()
                if (it) what()
            }
        }
        assertTrue(there.await(20, TimeUnit.SECONDS))
    }

    private fun ways() = listOf(false, true).flatMap { separate -> listOf(false, true).map { separate to it } }

    @Test fun `it is said before anything of a ring, once for each, and never for a post without sound`() {
        for ((separate, watch) in ways()) {
            val way = "separate $separate, a watch $watch"
            // it asks for the time as it is said, and nobody looks here
            val order = evening(AboutToSound({ 0L.also { did += AHEAD } }), separate, watch)
            val rings = order.filter { it.startsWith("ring") }
            assertTrue("$way: the low, its repeats, the pump and the sensor: $rings", rings.size >= 6)
            assertTrue("$way: and the value in between", order.count { it.startsWith("show") } > 20)
            assertEquals("$way: once for each", rings.size, order.count { it == AHEAD })
            order.forEachIndexed { i, ring ->
                if (!ring.startsWith("ring")) return@forEachIndexed
                val since = order.subList(0, i).takeLastWhile { it != AHEAD }
                // where a watch's app reads along, the last one is taken away first: that comes after it too, and nothing else does
                assertEquals("$way: $ring", emptyList<String>(), since.filter { it != "remove ${ring.split(' ')[1]}" })
            }
        }
    }

    @Test fun `every alert is posted the same, whatever becomes of the microphone`() {
        for ((separate, watch) in ways()) {
            val way = "separate $separate, a watch $watch"
            val without = evening(null, separate, watch)
            val time = AtomicLong()

            fun ahead() = AboutToSound({ time.incrementAndGet() })
            assertEquals("$way: no form is open", without, evening(ahead(), separate, watch))

            val heard = CountDownLatch(1)
            val listens = ahead().apply { told { heard.countDown() } }
            assertEquals("$way: it listens", without, evening(listens, separate, watch))
            assertTrue("$way: it was told", heard.await(20, TimeUnit.SECONDS))

            val throws = ahead().apply { told { error("the microphone fails") } }
            assertEquals("$way: it fails", without, evening(throws, separate, watch))
            assertTrue("$way: it did fail", failed.await(20, TimeUnit.SECONDS))
            assertEquals("$way: it is gone", without, evening(throws, separate, watch))

            val stuck = CountDownLatch(1)
            val hanging =
                ahead().apply {
                    told {
                        stuck.countDown()
                        hangs.await()
                    }
                }
            assertEquals("$way: it hangs", without, evening(hanging, separate, watch))
            assertTrue("$way: it did hang", stuck.await(20, TimeUnit.SECONDS))
        }
    }

    /** It shows what a real one would do here and now. */
    @Test fun `a test alert says it too, before its post`() {
        ToldNotifications.listeners += Shade()
        AlertNotifier(ctx, ahead = AboutToSound({ 0L.also { did += AHEAD } })).showTest(AlertKind.LOW, AlertSettings(), ownSound = false)
        assertEquals(listOf(AHEAD, "ring"), did.map { it.substringBefore(' ') })
    }

    private companion object {
        const val AHEAD = "ahead"
    }
}
