// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.notify.Channels
import app.mauri.sukrara.monitor.notify.NotificationIds
import app.mauri.sukrara.monitor.sensorend.SensorEndMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * #300: a sensor's countdown on a busy phone. The first change is still being worked on (the saved plan is slow to read)
 * while the hub moves on: what is heard late must do what the hub says by then.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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

    /** The hub reads [spec]: a new sensor that warms up, or ([sensor] none) nothing. Monitoring has not begun. */
    private fun reads(
        spec: SourceSpec,
        status: SourceStatus,
        sensor: SensorState = SensorState.WarmingUp(clock.now().plusSeconds(1800), "new"),
    ) = hub.state.update { it.copy(spec = spec, source = status, sensor = sensor) }

    private fun TestScope.service() {
        Channels.create(ctx)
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
        ).attach(backgroundScope)
        runCurrent()
    }

    private fun countdowns() =
        ctx
            .getSystemService(NotificationManager::class.java)
            .activeNotifications
            .count { it.id == NotificationIds.SENSOR_WARMUP }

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
}
