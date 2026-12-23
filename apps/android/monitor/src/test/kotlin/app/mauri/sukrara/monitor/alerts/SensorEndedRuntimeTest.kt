// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Person
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.SourceKind
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/**
 * contracts/alerts/SPEC.md §10 in the Android runtime (the rules themselves: the scenarios `sensor-ended.txt`): a phone that
 * doesn't read your own glucose says once that the sensor ended, by its own alarm, and the wearer's phone never does here.
 */
class SensorEndedRuntimeTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now()
    private var runtime = rig.runtime()
    private val log get() = rig.presenter.endedLog
    private val last = rig.reading(120)

    /** Its end was a minute before the last reading. */
    private val end = t0.minusSeconds(60)

    private fun at(s: Long) {
        rig.clock.instant = t0.plusSeconds(s)
    }

    private fun hub(
        sensor: SensorState,
        latest: Reading = last,
        state: GlucoseState = rig.followerState(latest),
    ) = runBlocking { runtime.onState(state.copy(sensor = sensor, monitoringStartedAt = t0.minusSeconds(3600))) }

    private fun tick() = runBlocking { runtime.tick() }

    @Test fun `the runtime's own alarm tells it, 15 min after the last reading, and the hub's word later adds nothing`() {
        hub(SensorState.PastEnd(end))
        assertEquals(emptyList<String>(), log)
        assertEquals("the phone sleeps until then", t0.epochSecond + 901, rig.alarm.at)
        at(901)
        tick()
        assertEquals(listOf("ring Ana"), log)
        hub(SensorState.Ended)
        at(8 * 3600)
        tick()
        assertEquals(listOf("ring Ana"), log)
    }

    @Test fun `someone else's glucose from another source says it too, your own never here`() {
        hub(SensorState.PastEnd(end), state = rig.wearerState(last).copy(spec = SourceSpec(Person.Theirs, SourceKind.LibreLinkUp)))
        at(901)
        tick()
        assertEquals(listOf("ring null"), log)
        hub(SensorState.Ended, state = rig.wearerState(last))
        assertEquals("the wearer's own notice says it", listOf("ring null", "clear"), log)
        at(3600)
        tick()
        assertEquals(2, log.size)
    }

    @Test fun `a source that has just started gets 15 min, and a restart never tells it twice`() {
        at(2400)
        hub(SensorState.PastEnd(end, sourceStart = rig.clock.now()))
        assertEquals(emptyList<String>(), log)
        assertEquals(t0.epochSecond + 2400 + 901, rig.alarm.at)
        at(2400 + 901)
        hub(SensorState.Ended)
        assertEquals(listOf("ring Ana"), log)
        runtime = rig.runtime()
        at(4000)
        hub(SensorState.PastEnd(end, sourceStart = rig.clock.now()))
        at(5000)
        hub(SensorState.Ended)
        assertEquals(listOf("ring Ana", "show Ana"), log)
        runBlocking { runtime.sensorEndedSeen() }
        runtime = rig.runtime()
        hub(SensorState.Ended)
        assertEquals("swiped: nothing more", listOf("ring Ana", "show Ana"), log)
    }

    @Test fun `a reading takes it away, and so do a new sensor and another person`() {
        hub(SensorState.Ended)
        at(60)
        hub(SensorState.PastEnd(end), rig.reading(118))
        assertEquals(listOf("ring Ana", "clear"), log)
        hub(SensorState.Ended, rig.reading(118))
        hub(SensorState.WarmingUp(rig.clock.now().plusSeconds(3600)), rig.reading(118))
        assertEquals(listOf("ring Ana", "clear", "ring Ana", "clear"), log)
        hub(SensorState.Ended, rig.reading(118))
        runBlocking { runtime.reset() }
        assertEquals("clear", log.last())
    }

    @Test fun `a sensor that ended yesterday is no news, nor one with the switch off`() {
        hub(SensorState.Ended, rig.reading(120, t0.minusSeconds(13 * 3600L)))
        assertEquals(emptyList<String>(), log)
        runBlocking { rig.store.setSettings(AlertSettings(sensorEnded = false)) }
        runtime = rig.runtime()
        hub(SensorState.Ended)
        assertEquals(emptyList<String>(), log)
    }

    /** The clock an hour back (#355): a reading since still takes it away. */
    @Test fun `a phone's clock set back changes nothing of it`() {
        rig.elapsed = 1_000
        hub(SensorState.Ended)
        rig.elapsed = 1_060
        rig.clock.instant = Instant.ofEpochSecond(t0.epochSecond + 60 - 3600)
        tick()
        assertEquals(listOf("ring Ana"), log)
        hub(SensorState.PastEnd(end.minusSeconds(3600)), rig.reading(118))
        assertEquals(listOf("ring Ana", "clear"), log)
    }
}
