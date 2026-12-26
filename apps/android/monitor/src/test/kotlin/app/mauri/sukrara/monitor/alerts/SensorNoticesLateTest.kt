// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.ReadingSource
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.LiveNotification
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import app.mauri.sukrara.monitor.notify.AboutToSound
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.notify.SoundGap
import app.mauri.sukrara.monitor.sensorend.SensorEndMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.Instant

/**
 * #300: a sensor's countdown on a busy phone. The first change is still being worked on (the saved plan is slow to read)
 * while the hub moves on, or a source goes on for a moment after another one was chosen.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33, 36])
class SensorNoticesLateTest {
    private class Hub : GlucoseHub {
        override val state = MutableStateFlow(GlucoseState.Initial)

        override suspend fun ingest(
            readings: List<Reading>,
            from: SourceId,
        ) = Unit

        override fun setSource(status: SourceStatus) = Unit

        override fun setSensor(sensor: SensorState) = Unit

        override fun setAlerts(alerts: AlertUiState) = state.update { it.copy(alerts = alerts) }

        override fun setLink(link: LinkState?) = Unit
    }

    /** A source as the hub reads it. */
    private class Source(first: SensorState) : ReadingSource {
        override val readings = emptyFlow<List<Reading>>()
        override val sensor = MutableStateFlow(first)
        override val status = MutableStateFlow<SourceStatus>(SourceStatus.Connecting)

        override fun onBluetoothOn() = Unit

        override fun onBluetoothOff() = Unit
    }

    /** The saved plan, not read before it [answers]. */
    private class SlowPlan(private val kept: InMemoryStateStore<SensorEndMemory> = InMemoryStateStore(SensorEndMemory())) :
        StateStore<SensorEndMemory> by kept {
        val answers = MutableStateFlow(false)
        override val data = kept.data.onStart { answers.first { it } }
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val clock = FakeClock(Instant.now())
    private val hub = Hub()
    private val plan = SlowPlan()

    private val warmingUp = SensorState.WarmingUp(clock.now().plusSeconds(1800), "new")

    /** The hub reads [spec]: a new sensor that warms up, or ([sensor] none) nothing. Monitoring has not [begun]. */
    private fun reads(
        spec: SourceSpec,
        status: SourceStatus,
        sensor: SensorState = warmingUp,
        begun: Instant? = null,
    ) = hub.state.update { it.copy(spec = spec, source = status, sensor = sensor, sensorOf = spec, monitoringStartedAt = begun) }

    private fun TestScope.service(hub: GlucoseHub = this@SensorNoticesLateTest.hub): AlertsModule {
        Channels.create(ctx)
        val module =
            AlertsModule(
                context = ctx,
                hub = hub,
                alertSettings = InMemorySettingsRepository(),
                alertRecord = InMemoryStateStore(AlertRecord()),
                sensorEndRecord = plan,
                treatments = flowOf(emptyList()),
                restarter = {},
                clock = clock,
                scope = backgroundScope,
                dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler)),
                needsBluetooth = flowOf(false),
            )
        module.attach(backgroundScope)
        runCurrent()
        return module
    }

    /**
     * What gives way to a sound looks at the process's one [AboutToSound], so the app's own rings and notices must be said there (#200).
     * With a wire cut, the microphone would keep the alerts' sound away again, and nothing else would tell.
     */
    @Test
    fun `a ring, a test alert and a notice that sounds are said where the microphone hears it`() =
        runTest {
            val alerts = service()
            val ways =
                listOf<Pair<String, suspend () -> Unit>>(
                    "a ring" to { alerts.presenter.awake() },
                    "a test alert" to { alerts.notifier.showTest(AlertKind.LOW, AlertSettings()) },
                    "a notice" to { SoundGap.shared.postNow(NotificationIds.MONITORING_STOPPED, sounds = true) {} },
                )
            for ((what, says) in ways) {
                // the last one's moment is over
                ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
                assertEquals("before $what", false, AboutToSound.shared.now.first())
                says()
                assertEquals(what, true, AboutToSound.shared.now.first())
            }
        }

    private fun countdowns(id: Int = NotificationIds.SENSOR_WARMUP) =
        ctx
            .getSystemService(NotificationManager::class.java)
            .activeNotifications
            .count { it.id == id }

    @Test
    fun `the end of the last source heard late leaves the new sensor's countdown`() =
        runTest {
            reads(SourceSpec(Person.Yours, SourceKind.PhoneApp), SourceStatus.NotStarted, SensorState.None)
            service()
            reads(SourceSpec.YourSensor, SourceStatus.Connecting)
            runCurrent()
            plan.answers.value = true
            runCurrent()
            assertEquals(1, countdowns())
        }

    @Test
    fun `a sensor forgotten before its countdown was planned gets none`() =
        runTest {
            reads(SourceSpec.YourSensor, SourceStatus.NotStarted, SensorState.None)
            service()
            reads(SourceSpec.YourSensor, SourceStatus.Connecting)
            runCurrent()
            // *Forget this sensor*: its source stops, the hub keeps the last thing it said
            reads(SourceSpec.YourSensor, SourceStatus.NotStarted)
            runCurrent()
            plan.answers.value = true
            runCurrent()
            assertEquals(0, countdowns())
        }

    /** A source says that it has stopped at every restart: a retry, Bluetooth back on, a saved scan. */
    @Test
    fun `a source that restarts while its sensor is planned for keeps the countdown`() =
        runTest {
            val begun = clock.now()
            reads(SourceSpec.YourSensor, SourceStatus.NotStarted, SensorState.None)
            service()
            reads(SourceSpec.YourSensor, SourceStatus.Connecting, begun = begun)
            runCurrent()
            reads(SourceSpec.YourSensor, SourceStatus.NotStarted, begun = begun)
            runCurrent()
            plan.answers.value = true
            runCurrent()
            reads(SourceSpec.YourSensor, SourceStatus.Connecting, begun = begun)
            runCurrent()
            assertEquals(1, countdowns())
        }

    @Test
    fun `the same sensor read by another source keeps its countdown`() =
        runTest {
            plan.answers.value = true
            reads(SourceSpec(Person.Yours, SourceKind.PhoneApp), SourceStatus.Connecting)
            service()
            assertEquals("read by the first", 1, countdowns())
            reads(SourceSpec.YourSensor, SourceStatus.NotStarted)
            runCurrent()
            reads(SourceSpec.YourSensor, SourceStatus.Connecting)
            runCurrent()
            assertEquals(1, countdowns())
        }

    /** #370: what Android calls an unlock may be an alarm that lights the screen, and the reminder's sound would end the alarm's. */
    @Test
    fun `a reminder that an unlock brings forward waits until no alert sounds`() =
        runTest {
            plan.answers.value = true
            clock.instant = Instant.parse("2026-01-16T06:50:00Z")
            reads(SourceSpec.YourSensor, SourceStatus.Connecting, SensorState.Active(Instant.parse("2026-01-17T14:30:00Z"), "worn"))
            val module = service()
            // the day before the end, two hours before the reminder's own time
            clock.instant = Instant.parse("2026-01-16T07:00:00Z")

            fun reminders(): Int {
                shadowOf(ctx.mainLooper).idleFor(Duration.ofSeconds(3))
                return countdowns(NotificationIds.SENSOR)
            }
            SoundGap.shared.alertRang()
            module.sensorEnd.unlocked()
            assertEquals("it sounds", 0, reminders())
            shadowOf(ctx.mainLooper).idleFor(Duration.ofMillis(LiveNotification.RING_WINDOW_MS))
            module.sensorEnd.unlocked()
            assertEquals("it is over", 1, reminders())
        }

    /** The real hub: the source before runs on for a moment after the change, and the next one gives no dates. */
    @Test
    fun `the last word of the source before is never planned for the next one`() =
        runTest {
            plan.answers.value = true
            val spec = MutableStateFlow<SourceSpec?>(SourceSpec.YourSensor)
            val dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler))
            val scope = CoroutineScope(backgroundScope.coroutineContext + dispatchers.dispatcher)
            val hub = GlucoseHubImpl(scope, dispatchers, clock, InMemoryReadingsRepository(), InMemoryStateStore(MonitorRecord()), spec)
            hub.start()
            service(hub)
            val end = clock.now().plusSeconds(7200)
            val before = Source(SensorState.Active(end, "before"))
            val reading = scope.launch { hub.attach(before) }
            runCurrent()
            assertEquals("its own", 1, countdowns(NotificationIds.SENSOR_COUNTDOWN))

            spec.value = SourceSpec(Person.Yours, SourceKind.MiniMed)
            runCurrent()
            before.sensor.value = SensorState.Active(end.plusSeconds(60), "before")
            runCurrent()
            reading.cancel()
            runCurrent()
            scope.launch { hub.attach(Source(SensorState.Active(null))) }
            runCurrent()
            assertEquals(0, countdowns(NotificationIds.SENSOR_COUNTDOWN))
        }
}
