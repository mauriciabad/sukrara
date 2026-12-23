// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceId
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.InMemoryReadingsRepository
import app.mauri.sukrara.core.testing.InMemoryStateStore
import app.mauri.sukrara.core.testing.TestDispatchers
import app.mauri.sukrara.monitor.hub.GlucoseHubImpl
import app.mauri.sukrara.monitor.hub.MonitorRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Duration

/**
 * From the history to the alert (#324): the source is silent and the person imports a file with newer readings than its last
 * one. The card has them; *No data* rings on, and only the source's own reading ends it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ImportedReadingTest {
    private val rig = AlertRig()
    private val repo = InMemoryReadingsRepository()

    @Test
    fun `an import neither ends No data nor puts it off`() =
        runTest {
            val dispatchers = TestDispatchers(StandardTestDispatcher(testScheduler))
            val hub =
                GlucoseHubImpl(
                    CoroutineScope(backgroundScope.coroutineContext + dispatchers.dispatcher),
                    dispatchers,
                    rig.clock,
                    repo,
                    InMemoryStateStore(MonitorRecord(startedAtEpochMs = rig.clock.now().toEpochMilli())),
                    MutableStateFlow(SourceSpec.YourSensor),
                )
            hub.start()
            val runtime = rig.runtime()

            suspend fun stored(
                mgdl: Int,
                ageMin: Long,
                source: SourceId,
            ) {
                repo.upsert(listOf(rig.reading(mgdl, rig.clock.now() - Duration.ofMinutes(ageMin)).copy(source = source)))
                runCurrent()
                assertEquals(
                    mgdl,
                    hub.state.value.latest
                        ?.mgdl,
                )
                assertEquals(SensorState.None, hub.state.value.sensor)
                runtime.onState(hub.state.value)
            }

            fun ringing() = rig.presenter.slots[AlertGroup.NO_DATA]
            stored(120, 0, SourceId.Libre3)
            rig.clock.advance(Duration.ofMinutes(18))
            stored(130, 15, SourceId("import-file"))
            rig.clock.advance(Duration.ofMinutes(2))
            runtime.tick()
            assertEquals("20 min after the sensor's last reading", AlertKind.NO_DATA.wire, ringing())
            rig.clock.advance(Duration.ofMinutes(5))
            stored(140, 15, SourceId("import-file"))
            assertEquals("still ringing", AlertKind.NO_DATA.wire, ringing())
            rig.clock.advance(Duration.ofMinutes(1))
            stored(125, 0, SourceId.Libre3)
            assertNull("the sensor is back", ringing())
        }
}
