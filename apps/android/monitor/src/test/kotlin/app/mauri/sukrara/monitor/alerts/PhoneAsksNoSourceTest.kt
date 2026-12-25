// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.GlucoseHub
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.LinkState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceStatus
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemorySettingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.sensorend.SensorEndMemory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** The rules for a computer, which sleeps and has to ask its source ([SourceAsked]), are never a phone's. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhoneAsksNoSourceTest {
    private object Hub : GlucoseHub {
        override val state = MutableStateFlow(GlucoseState.Initial)

        override suspend fun ingest(
            readings: List<Reading>,
            from: SourceId,
        ) = Unit

        override fun setSource(status: SourceStatus) = Unit

        override fun setSensor(sensor: SensorState) = Unit

        override fun setAlerts(alerts: AlertUiState) = Unit

        override fun setLink(link: LinkState?) = Unit
    }

    @Test fun `the phone's alert runtime is given none`() =
        runTest {
            val module =
                AlertsModule(
                    context = ApplicationProvider.getApplicationContext<Context>(),
                    hub = Hub,
                    alertSettings = InMemorySettingsRepository(),
                    alertRecord = InMemoryStateStore(AlertRecord()),
                    sensorEndRecord = InMemoryStateStore(SensorEndMemory()),
                    treatments = flowOf(emptyList()),
                    restarter = {},
                    clock = FakeClock(Instant.now()),
                    scope = backgroundScope,
                    dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler)),
                    needsBluetooth = flowOf(false),
                )
            val asked = AlertRuntime::class.java.getDeclaredField("asked").apply { isAccessible = true }
            assertNull(asked.get(module.runtime))
        }
}
