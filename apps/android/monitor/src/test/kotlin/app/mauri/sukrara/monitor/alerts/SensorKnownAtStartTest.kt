// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The app starts again after the sensor's end, or while a new one warms up: until its source is attached the hub says *no sensor*
 * ([GlucoseState.sensorOf] is null then), which nobody has said. No data is quiet for that sensor (SPEC §1) and must not ring for that moment.
 */
class SensorKnownAtStartTest {
    private val rig = AlertRig()
    private val t0 = rig.clock.now()

    /** What rings as the app starts an hour after the last reading; [before]: the hub in the last process, [now]: once its source is there. */
    private fun rings(state: (Reading) -> GlucoseState, before: SensorState, now: SensorState): List<String> =
        runBlocking {
            val last = rig.reading(120, t0)
            val was = state(last).copy(monitoringStartedAt = t0.minusSeconds(86_400))
            rig.runtime().onState(was.copy(sensor = before, sensorOf = was.spec))
            rig.presenter.log.clear()
            rig.clock.instant = t0.plusSeconds(3600)
            val started = rig.runtime()
            started.onState(was.copy(sensor = SensorState.None, sensorOf = null))
            started.onState(was.copy(sensor = now, sensorOf = was.spec))
            rig.presenter.log.filter { it == "show no_data" }
        }

    private val ended = SensorState.Active(t0.plusSeconds(60)) to SensorState.PastEnd(t0.plusSeconds(60))
    private val warming = SensorState.WarmingUp(t0.plusSeconds(3900)).let { it to it }

    @Test fun `your own glucose, after the sensor's end`() = assertEquals(emptyList<String>(), rings({ rig.wearerState(it) }, ended.first, ended.second))

    @Test fun `your own glucose, a new sensor warming up`() = assertEquals(emptyList<String>(), rings({ rig.wearerState(it) }, warming.first, warming.second))

    @Test fun `someone you follow, after the sensor's end`() = assertEquals(emptyList<String>(), rings({ rig.followerState(it) }, ended.first, ended.second))

    @Test fun `someone you follow, a new sensor warming up`() =
        assertEquals(emptyList<String>(), rings({ rig.followerState(it) }, warming.first, warming.second))
}
