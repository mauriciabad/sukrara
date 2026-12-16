// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ServiceState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.StopReason
import app.mauri.sukrara.monitor.MonitorHost
import app.mauri.sukrara.monitor.MonitorModule
import app.mauri.sukrara.monitor.MonitoringService
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * The monitoring service's lifecycle (#82) on the real module graph: created, it is in the foreground at once with
 * the glucose notification (no I/O first: Android kills a service that doesn't call startForeground in time), every
 * start command is answered with startForeground again and asks to be restarted (START_STICKY), and destroyed it
 * leaves nothing behind: not running, the hub says so, no post still waiting. The storage never gets ready here, so
 * it stays in the state before its source starts (no Bluetooth, no relays). Refused the foreground (Android 12+ from
 * the background), it says so and stops instead of running unseen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = MonitoringServiceLifecycleTest.Host::class)
class MonitoringServiceLifecycleTest {
    /** The app's MonitorHost on the real graph, whose storage never becomes ready. */
    class Host :
        Application(),
        MonitorHost {
        val graph by lazy { AppGraph(this) }

        override val monitor: MonitorModule get() = graph.monitor

        override suspend fun awaitReady() = awaitCancellation()

        /** The thread the service's work started on (its first step waits for the graph). */
        @Volatile var workedOn: Thread? = null

        override suspend fun awaitMonitor() {
            workedOn = Thread.currentThread()
            awaitCancellation()
        }
    }

    private val host: Host = ApplicationProvider.getApplicationContext()

    @After fun tearDown() {
        host.graph.scope.cancel()
        host.monitor.notification.close()
    }

    @Test fun `created it is in the foreground with the glucose notification, destroyed it leaves nothing running`() {
        val controller = Robolectric.buildService(MonitoringService::class.java).create()
        val service = shadowOf(controller.get())

        assertEquals(NotificationIds.GLUCOSE, service.lastForegroundNotificationId)
        val n: Notification? = service.lastForegroundNotification
        assertNotNull(n)
        assertEquals(Channels.GLUCOSE, n!!.channelId)
        assertTrue(n.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE, controller.get().foregroundServiceType)
        assertTrue(MonitoringService.isRunning)

        // a second startForegroundService (the starter after a reboot, a role change) is answered the same way
        assertEquals(Service.START_STICKY, controller.get().onStartCommand(null, 0, 2))
        assertEquals(NotificationIds.GLUCOSE, service.lastForegroundNotificationId)

        controller.destroy()
        assertFalse(MonitoringService.isRunning)
        assertEquals(ServiceState.NotRunning, host.monitor.hub.state.value.service)
    }

    /**
     * #315: the health check starts the running service again every 15 minutes. The plain text of a first start took the
     * Live Update's place then, until the next reading.
     */
    @Test fun `started again while it runs, it keeps the notification it shows`() {
        val live = host.monitor.notification
        val reading = Reading(Instant.now(), 127, 0.0, SourceId("test"))
        val state = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = reading, recent = listOf(reading))

        val controller = Robolectric.buildService(MonitoringService::class.java).create()
        val service = shadowOf(controller.get())

        live.post(live.content(state, Instant.now()), Instant.now())
        val until = System.nanoTime() + 5_000_000_000L
        while (live.standing() == null && System.nanoTime() < until) Thread.sleep(10)
        val shown = requireNotNull(live.standing()) { "never posted" }

        controller.get().onStartCommand(null, 0, 2)

        val again = service.lastForegroundNotification
        val title = again.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        assertEquals(shown.extras.getCharSequence(Notification.EXTRA_TITLE).toString(), title)
        assertTrue(title, "127" in title)
        assertTrue("never rings again", again.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        controller.destroy()

        // a new service never shows an earlier one's notification: its reading may be hours old
        val next = Robolectric.buildService(MonitoringService::class.java).create()
        assertNull(live.standing())
        next.destroy()
    }

    /**
     * #315: a post on its way when the service ended stayed up: a value nothing updated any more, or *no sensor yet* beside
     * *Sukrara isn't monitoring*.
     */
    @Test fun `what it posts as it ends doesn't stay up after it`() {
        val live = host.monitor.notification
        val reading = Reading(Instant.now(), 127, 0.0, SourceId("test"))
        val state = GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = reading, recent = listOf(reading))
        val nm = host.getSystemService(NotificationManager::class.java)

        fun shown() = nm.activeNotifications.any { it.id == NotificationIds.GLUCOSE }

        fun post() = live.post(live.content(state, Instant.now()), Instant.now(), force = true)
        Robolectric
            .buildService(MonitoringService::class.java)
            .create()
            .also { post() }
            .destroy()
        // its work winds up on other threads, after it
        post()
        repeat(40) {
            Thread.sleep(50)
            assertFalse("nothing updates it", it > 2 && shown())
        }
        // the next service shows its own again
        val next = Robolectric.buildService(MonitoringService::class.java).create()
        post()
        val until = System.nanoTime() + 5_000_000_000L
        while (live.standing() == null && System.nanoTime() < until) Thread.sleep(10)
        assertNotNull(live.standing())
        next.destroy()
    }

    /**
     * #78: the work after the foreground (the source's pairing and settings, the alert runtime, the sensor-end planner)
     * runs off the main thread, so a slow Keystore or disk never holds up the app (an ANR).
     */
    @Test fun `its work runs off the main thread`() {
        val controller = Robolectric.buildService(MonitoringService::class.java).create()
        val until = System.nanoTime() + 5_000_000_000L
        while (host.workedOn == null && System.nanoTime() < until) Thread.sleep(10)
        val worker = requireNotNull(host.workedOn) { "the service's work never started" }
        assertNotEquals(Looper.getMainLooper().thread, worker)
        controller.destroy()
    }

    @Test fun `refused the foreground it stops itself and says monitoring stopped`() {
        val controller = Robolectric.buildService(MonitoringService::class.java)
        shadowOf(controller.get()).setThrowInStartForeground(ForegroundServiceStartNotAllowedException("background start"))
        controller.create()

        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertFalse(MonitoringService.isRunning)
        assertEquals(ServiceState.Stopped(StopReason.StartDenied), host.monitor.hub.state.value.service)
        controller.destroy()
    }
}
