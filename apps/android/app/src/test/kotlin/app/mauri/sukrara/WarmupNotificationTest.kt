// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.os.Build
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.debug.SyntheticSource
import app.mauri.sukrara.monitor.AlertCheckReceiver
import app.mauri.sukrara.monitor.AlertsHost
import app.mauri.sukrara.monitor.MonitorHost
import app.mauri.sukrara.monitor.MonitorModule
import app.mauri.sukrara.monitor.MonitoringService
import app.mauri.sukrara.monitor.alerts.AlertsModule
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * #344 on the app's own graph and service, a made-up sensor warming up: one notification has the countdown at any time. The
 * one past the sensor's end (#343) goes with its sensor too.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36], application = WarmupNotificationTest.Host::class)
class WarmupNotificationTest {
    class Host :
        Application(),
        MonitorHost,
        AlertsHost {
        val graph by lazy { AppGraph(this) }

        override val monitor: MonitorModule get() = graph.monitor

        override suspend fun awaitReady() = graph.ready.await()

        override suspend fun awaitMonitor() = graph.awaitMonitor()

        /** The alerts can't be reached (a store that fails, a phone too slow for the broadcast's time). */
        @Volatile var alertsFail = false

        override suspend fun awaitAlerts(): AlertsModule? = if (alertsFail) error("made up") else graph.runningAlerts()

        override val alertsNow: AlertsModule? get() = graph.runningAlertsNow
    }

    private val host: Host = ApplicationProvider.getApplicationContext()
    private val nm = host.getSystemService(NotificationManager::class.java)

    @After
    fun tearDown() = host.graph.end()

    /** Its bar: Android 16's progress card; before, the plain bar. */
    private fun counts(id: Int): Boolean =
        nm.activeNotifications.any {
            val x = it.notification.extras
            it.id == id &&
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    x.getString(Notification.EXTRA_TEMPLATE) == Notification.ProgressStyle::class.java.name
                } else {
                    x.getInt(Notification.EXTRA_PROGRESS_MAX) > 0
                }
        }

    /** The countdown is in the glucose notification ([inGlucose]), or its own: never both, never neither. */
    private suspend fun awaitCountdown(
        what: String,
        inGlucose: Boolean,
        own: Boolean = !inGlucose,
    ) {
        val there =
            withTimeoutOrNull(20_000) {
                while (counts(NotificationIds.GLUCOSE) != inGlucose || counts(NotificationIds.SENSOR_WARMUP) != own) step()
            }
        assertTrue(
            "$what: ${nm.activeNotifications.map { it.id to it.notification.extras.getCharSequence(Notification.EXTRA_TITLE) }}",
            there != null,
        )
    }

    /** The service registers its receivers on the main thread, which is this test's. */
    private suspend fun step() {
        shadowOf(Looper.getMainLooper()).idle()
        delay(50)
    }

    /** The person's switch of the *Glucose* channel (Robolectric hands out the channel it keeps). */
    private fun glucoseChannel(importance: Int) {
        nm.getNotificationChannel(Channels.GLUCOSE).importance = importance
    }

    /**
     * Monitoring has begun, as for any sensor a person forgets: its start is saved a moment after the countdown shows. Until
     * then the hub says *not monitoring* already, and waiting for that after *Forget this sensor* waits for nothing (#300).
     */
    private suspend fun awaitBegun() =
        withTimeout(20_000) {
            while (host.graph.monitor.hub.state.value.notMonitoring != null) step()
        }

    /** The service reading a made-up sensor that warms up, its countdown in the glucose notification. Not [begun]: see [awaitBegun]. */
    private suspend fun warmingUp(begun: Boolean = true): ServiceController<MonitoringService> {
        shadowOf(host.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
        val graph = host.graph
        SyntheticSource.set(host, on = true, frozen = false, shift = 0, endsAt = null, readyAt = Instant.now().plusSeconds(1800))
        graph.monitorReady.start()
        graph.ready.start()
        graph.ready.await()
        if (!begun) graph.monitor.hubImpl.expectNothing()
        graph.source.update { SourceRecord.of(SourceSpec.YourSensor) }
        val service = Robolectric.buildService(MonitoringService::class.java).create()
        awaitCountdown("warming up", inGlucose = true)
        if (begun) awaitBegun()
        return service
    }

    /** No countdown anywhere, and none that comes back. */
    private suspend fun awaitNoCountdown(what: String) {
        awaitCountdown(what, inGlucose = false, own = false)
        repeat(20) { step() }
        awaitCountdown("$what, a second later", inGlucose = false, own = false)
    }

    @Test
    fun `forgetting the sensor takes its countdown away, also as the service ends`() =
        runBlocking {
            val service = warmingUp()
            SyntheticSource.set(host, on = false, frozen = false, shift = 0, endsAt = null)
            host.graph.sensorSettings.forget()
            withTimeout(20_000) {
                while (host.graph.monitor.hub.state.value.notMonitoring == null) step()
            }
            service.destroy()
            awaitNoCountdown("forgotten")
            // the alarm that was planned, a restart
            host.awaitAlerts()!!.check()
            awaitNoCountdown("an alarm later")
        }

    @Test
    fun `a sensor forgotten before monitoring has begun takes its countdown away`() =
        runBlocking {
            warmingUp(begun = false)
            assertTrue("not begun", host.graph.monitor.hub.state.value.notMonitoring != null)
            SyntheticSource.set(host, on = false, frozen = false, shift = 0, endsAt = null)
            host.graph.sensorSettings.forget()
            awaitNoCountdown("forgotten")
            host.awaitAlerts()!!.check()
            awaitNoCountdown("an alarm later")
        }

    @Test
    fun `forgetting the sensor with the service stopped takes the countdown it left`() =
        runBlocking {
            val service = warmingUp()
            service.destroy()
            awaitCountdown("the service ended", inGlucose = false)
            SyntheticSource.set(host, on = false, frozen = false, shift = 0, endsAt = null)
            host.graph.sensorSettings.forget()
            awaitNoCountdown("forgotten")
        }

    @Test
    fun `another source takes the last one's countdown away`() =
        runBlocking {
            warmingUp()
            // it says no dates of its own
            host.graph.source.update { SourceRecord.of(SourceSpec(Person.Yours, SourceKind.MiniMed)) }
            awaitNoCountdown("another source")
        }

    /** The service reading a made-up sensor whose end was a minute ago and that still sends, its live update showing. */
    private suspend fun pastItsEnd(): ServiceController<MonitoringService> {
        shadowOf(host.getSystemService(BluetoothManager::class.java).adapter).setEnabled(true)
        val graph = host.graph
        SyntheticSource.set(host, on = true, frozen = false, shift = 0, endsAt = Instant.now().minusSeconds(60), hours = 1)
        graph.monitorReady.start()
        graph.ready.start()
        graph.ready.await()
        graph.source.update { SourceRecord.of(SourceSpec.YourSensor) }
        val service = Robolectric.buildService(MonitoringService::class.java).create()
        val there = withTimeoutOrNull(20_000) { while (!counts(NotificationIds.SENSOR_COUNTDOWN)) step() }
        assertTrue("past its end", there != null)
        awaitBegun()
        return service
    }

    @Test
    fun `a new language reaches the live update past the end at once`() =
        runBlocking {
            pastItsEnd()
            RuntimeEnvironment.setQualifiers("+es")
            host.graph.monitor.onLocaleChanged()

            fun titles() =
                nm.activeNotifications
                    .filter { it.id == NotificationIds.SENSOR_COUNTDOWN }
                    .map {
                        it.notification.extras
                            .getCharSequence(Notification.EXTRA_TITLE)
                            .toString()
                    }
            assertTrue(titles().toString(), titles().single().startsWith("Sensor en tiempo extra desde "))
        }

    /** Neither the live update nor *Sensor ended* for a sensor that isn't read any more, now and after the alarm it had. */
    private suspend fun awaitNoEnd(what: String) {
        fun ends() = nm.activeNotifications.any { it.id == NotificationIds.SENSOR_COUNTDOWN || it.id == NotificationIds.SENSOR_ENDED }
        assertTrue(what, withTimeoutOrNull(20_000) { while (ends()) step() } != null)
        host.awaitAlerts()!!.check()
        repeat(20) { step() }
        assertTrue("$what, an alarm later", !ends())
    }

    @Test
    fun `forgetting a sensor past its end takes its live update away`() =
        runBlocking {
            val service = pastItsEnd()
            SyntheticSource.set(host, on = false, frozen = false, shift = 0, endsAt = null)
            host.graph.sensorSettings.forget()
            withTimeout(20_000) {
                while (host.graph.monitor.hub.state.value.notMonitoring == null) step()
            }
            service.destroy()
            awaitNoEnd("forgotten")
        }

    @Test
    fun `forgetting a sensor past its end with the service stopped takes the live update it left`() =
        runBlocking {
            val service = pastItsEnd()
            service.destroy()
            SyntheticSource.set(host, on = false, frozen = false, shift = 0, endsAt = null)
            host.graph.sensorSettings.forget()
            awaitNoEnd("forgotten")
        }

    @Test
    fun `another source takes the live update past the end away`() =
        runBlocking {
            pastItsEnd()
            host.graph.source.update { SourceRecord.of(SourceSpec(Person.Yours, SourceKind.MiniMed)) }
            awaitNoEnd("another source")
        }

    @Test
    fun `a swipe that can't be remembered doesn't bring the countdown back`() =
        runBlocking {
            warmingUp()
            host.alertsFail = true
            AlertCheckReceiver().onReceive(host, Intent(AlertCheckReceiver.ACTION_WARMUP_DISMISSED))
            awaitNoCountdown("swiped away")
            assertTrue("the words stay", nm.activeNotifications.any { it.id == NotificationIds.GLUCOSE })
        }

    @Test
    fun `the countdown is in one notification through a channel switch, a swipe and the service's end`() =
        runBlocking {
            val service = warmingUp()

            val alerts = host.awaitAlerts()!!
            glucoseChannel(NotificationManager.IMPORTANCE_NONE)
            alerts.recheckShown()
            awaitOwn()
            glucoseChannel(NotificationManager.IMPORTANCE_DEFAULT)
            alerts.recheckShown()
            awaitCountdown("the glucose notification on again", inGlucose = true)

            AlertCheckReceiver().onReceive(host, Intent(AlertCheckReceiver.ACTION_WARMUP_DISMISSED))
            awaitCountdown("swiped away", inGlucose = false, own = false)
            assertTrue("the words stay", nm.activeNotifications.any { it.id == NotificationIds.GLUCOSE })
            alerts.sensorEnd.showAgain()
            awaitCountdown("asked back", inGlucose = true)

            service.destroy()
            awaitCountdown("the service ended", inGlucose = false)
        }

    /** With the glucose notification off in Android (which drops its posts; Robolectric keeps the last one). */
    private suspend fun awaitOwn() {
        val there = withTimeoutOrNull(20_000) { while (!counts(NotificationIds.SENSOR_WARMUP)) step() }
        assertTrue("its own while the glucose notification is off", there != null)
    }
}
