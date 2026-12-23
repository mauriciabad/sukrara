// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.alerts.SensorWindow
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/**
 * The end of a new sensor's warm-up through the runtime (the owner's phone, 2026-11-18: a new Libre 3 behind
 * LibreLinkUp rang *No glucose data* for a moment at its first reading). The hub shows the sensor running as soon as
 * the source has that reading, which can reach the runtime a moment later, or after the sensor in the same state.
 */
class AlertWarmupEndTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val clock = FakeClock(Instant.ofEpochSecond(1_760_000_040L))
    private val rig = AlertRig(clock)
    private val start = clock.now()
    private val ready = start.plusSeconds(3600)
    private val end = start.plusSeconds(15 * 86400L)
    private val old = rig.reading(170, start.minusSeconds(4 * 3600L))

    private fun state(
        latest: Reading,
        sensor: SensorState,
    ): GlucoseState = rig.wearerState(latest).copy(monitoringStartedAt = start.minusSeconds(10 * 60L), sensor = sensor)

    @Test
    fun `the sensor shown running before its first reading reaches the runtime never rings no data`() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.onState(state(old, SensorState.WarmingUp(ready, "0D00NEW456")))
            clock.instant = ready.plusSeconds(60)
            runtime.onState(state(old, SensorState.WarmingUp(ready, "0D00NEW456")))
            // the source has the first reading: the hub shows the sensor running, the reading comes after
            runtime.onState(state(old, SensorState.Active(end, "0D00NEW456")))
            runtime.onState(state(rig.reading(120), SensorState.Active(end, "0D00NEW456")))
            assertFalse(rig.presenter.log.joinToString(), rig.presenter.log.any { "no_data" in it })
        }

    @Test
    fun `a warm-up that brings nothing still rings 15 min after its end`() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.onState(state(old, SensorState.WarmingUp(ready, "0D00NEW456")))
            clock.instant = ready.plusSeconds(16 * 60L)
            runtime.tick()
            assertTrue(rig.presenter.log.joinToString(), rig.presenter.log.any { it == "show no_data" })
        }

    /** A sensor paired while the last one still sent: that one's last reading, from after its start, is no reading of it. */
    @Test
    fun `the last sensor's readings don't end the quiet of a new sensor's warm-up`() =
        runBlocking {
            val runtime = rig.runtime()
            val paired = start.plusSeconds(20 * 60L)
            val last = rig.reading(170, paired.minusSeconds(60))
            val warming = SensorState.WarmingUp(ready, "0D00NEW456", from = paired)
            clock.instant = paired
            runtime.onState(state(last, warming))
            clock.instant = ready
            runtime.tick()
            assertFalse(rig.presenter.log.joinToString(), rig.presenter.log.any { "no_data" in it })
            clock.instant = ready.plusSeconds(16 * 60L)
            runtime.tick()
            assertTrue(rig.presenter.log.joinToString(), rig.presenter.log.any { it == "show no_data" })
        }

    private fun noData() = rig.presenter.log.filter { "no_data" in it }

    private val said = SensorState.WarmingUp(readyAt = null, saidAt = start)

    /** MiniMed's notification (#344): quiet for the longest warm-up from its message, also right after the old sensor's reading. */
    @Test
    fun `a warm-up without a known end keeps no data quiet for 2 h 15 min, then a sensor that never starts rings`() =
        runBlocking {
            assertEquals(SensorWindow.said(start.epochSecond), AlertRuntime.windowOf(said))
            val runtime = rig.runtime()
            runtime.onState(state(rig.reading(120, start.minusSeconds(5 * 60L)), said))
            for (minute in listOf(16L, 60, 134)) {
                clock.instant = start.plusSeconds(minute * 60)
                runtime.tick()
                assertEquals("minute $minute", emptyList<String>(), noData())
            }
            clock.instant = start.plusSeconds(135 * 60L)
            runtime.tick()
            assertEquals(listOf("show no_data"), noData())
        }

    @Test
    fun `no data is back a minute after MiniMed stops saying that the sensor warms up`() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.onState(state(old, said))
            clock.instant = start.plusSeconds(30 * 60L)
            // the pump out of range, or a glucose whose reading is on its way
            runtime.onState(state(old, SensorState.Active(null)))
            runtime.tick()
            assertEquals("the reading may be on its way", emptyList<String>(), noData())
            clock.instant = clock.instant.plusSeconds(SensorWindow.SAID_OVER_S)
            runtime.tick()
            assertEquals(listOf("show no_data"), noData())
        }

    @Test
    fun `MiniMed saying it again goes on from its first message`() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.onState(state(old, said))
            clock.instant = start.plusSeconds(30 * 60L)
            runtime.onState(state(old, SensorState.Active(null)))
            clock.instant = clock.instant.plusSeconds(20)
            runtime.onState(state(old, said))
            clock.instant = start.plusSeconds(134 * 60L)
            runtime.tick()
            assertEquals(emptyList<String>(), noData())
            clock.instant = start.plusSeconds(135 * 60L)
            runtime.tick()
            assertEquals(listOf("show no_data"), noData())
        }

    @Test
    fun `the first reading of a sensor that only said it warms up never rings no data`() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.onState(state(old, said))
            clock.instant = start.plusSeconds(2 * 3600L)
            runtime.onState(state(old, SensorState.Active(null)))
            clock.instant = clock.instant.plusSeconds(10)
            runtime.onState(state(rig.reading(120), SensorState.Active(null)))
            assertEquals(emptyList<String>(), noData())
        }

    /** Nobody said when that sensor ends (#344): worked out as 15 days, it kept a real *No data* silent from then on. */
    @Test
    fun `15 days after a warm-up without an end no data still rings`() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.onState(state(old, said))
            clock.instant = start.plusSeconds(16 * 86_400L)
            runtime.onState(state(rig.reading(120), SensorState.Active(null)))
            clock.instant = clock.instant.plusSeconds(20 * 60L)
            runtime.tick()
            assertEquals(listOf("show no_data"), noData())
        }

    @Test
    fun `an end made up by an earlier version goes, one the source gives stays`() {
        val saved = SensorWindow(start.epochSecond - 3600, end.epochSecond - 3600, start.epochSecond)
        val now = end.epochSecond
        assertEquals(Rules.NEVER, AlertRuntime.windowAfter(SensorState.Active(null), saved, now)?.endEpoch)
        assertEquals(now, AlertRuntime.windowAfter(SensorState.Active(end), saved, now)?.endEpoch)
        assertEquals(Rules.NEVER, AlertRuntime.windowOf(SensorState.WarmingUp(ready, "A"))?.endEpoch)
    }

    @Test
    fun `another sensor running keeps no warm-up of the one before`() {
        val warming = AlertRuntime.windowOf(SensorState.WarmingUp(ready, "A"))
        assertEquals(
            warming?.warmupEndEpoch,
            AlertRuntime.windowAfter(SensorState.Active(end, "A"), warming, start.epochSecond)?.warmupEndEpoch,
        )
        assertEquals(0L, AlertRuntime.windowAfter(SensorState.Active(end, "B"), null, start.epochSecond)?.warmupEndEpoch)
        assertEquals(1L, AlertRuntime.windowAfter(SensorState.Ended, warming, start.epochSecond)?.endEpoch)
    }
}
