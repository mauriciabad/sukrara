// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.Treatment
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.PumpAlarm
import app.mauri.sukrara.core.model.pump.PumpAlarmsNow
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * #361: the rules note a ring before it sounds, and a check has a time limit, so what they decided is done to the end. Only
 * what comes before (its turn, reading what was saved) can be cut off, and then nothing counts as rung.
 */
class AlertCutOffTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now()

    /** The check's time is over after 100 ms, while the ring waits a second for its turn. */
    private suspend fun TestScope.cutOff(check: suspend () -> Unit) {
        rig.presenter.turn = 1_000
        assertNull("the time was over", withTimeoutOrNull(100) { check() })
        assertEquals("it ended with the ring", 1_000L, currentTime)
    }

    @Test fun `no data that the rules noted rings, although the check's time is over`() =
        runTest {
            rig.runtime().onState(rig.wearerState(rig.reading(120)))
            rig.clock.instant = t0.plusSeconds(20 * 60)
            val receiver = rig.runtime() // the alarm woke a dead app
            cutOff { receiver.tick() }
            assertEquals(listOf("show no_data"), rig.presenter.log)
            // it is saved as rung: the next start shows it without sound, and the alarm is its repeat's
            assertEquals(t0.epochSecond + 80 * 60, rig.alarm.at)
            rig.runtime().tick()
            assertEquals(listOf("show no_data", "resume no_data"), rig.presenter.log)
        }

    @Test fun `so do a low, Sensor ended and a pump alarm when the service stops at that moment`() =
        runTest {
            suspend fun stopped(
                before: GlucoseState = rig.followerState(rig.reading(120)),
                input: suspend (AlertRuntime) -> Unit,
            ): FakePresenter {
                val rig = AlertRig()
                val runtime = rig.runtime()
                runtime.onState(before)
                rig.presenter.turn = 1_000
                rig.clock.instant = t0.plusSeconds(60)
                val service = launch { input(runtime) }
                delay(500)
                service.cancelAndJoin()
                return rig.presenter
            }
            val low = stopped(rig.wearerState(rig.reading(120))) { it.onState(rig.wearerState(rig.reading(60, t0.plusSeconds(60)))) }
            assertEquals(listOf("show low"), low.log)
            val old = rig.reading(120, t0.minusSeconds(3600))
            val ended = SensorState.PastEnd(t0.minusSeconds(4000))
            val sensor = stopped { it.onState(rig.followerState(old).copy(sensor = ended, monitoringStartedAt = t0.minusSeconds(7200))) }
            assertEquals(listOf("ring Ana, not sure"), sensor.endedLog)
            val alarm = PumpAlarm(AlarmKind.Occlusion, "occlusion", t0.epochSecond)
            val pump = stopped { it.onPumpAlarms(PumpAlarmsNow(t0.epochSecond, 3600, listOf(alarm))) }
            assertEquals(listOf("ring pump_blocked"), pump.pumpLog)
        }

    @Test fun `cut off while it reads what was saved nothing counts as rung, and the log says what took the time`() =
        runTest {
            rig.runtime().onState(rig.wearerState(rig.reading(120)))
            rig.clock.instant = t0.plusSeconds(20 * 60)
            val slow = MutableSharedFlow<List<Treatment>>(replay = 1)
            val receiver = rig.runtime(stored = slow)
            assertNull(withTimeoutOrNull(100) { receiver.tick() })
            assertEquals(emptyList<String>(), rig.presenter.log)
            assertEquals("it looks again, also on a sleeping phone", t0.epochSecond + 21 * 60, rig.alarm.at)
            assertTrue(rig.logged.toString(), "start cut off while reading the treatments" in rig.logged)
            slow.emit(emptyList())
            receiver.tick()
            assertEquals(listOf("show no_data"), rig.presenter.log)
        }

    /** Until a ring has sounded the alarm is a minute away, not at the repeat: a dead process would leave it for an hour. */
    @Test fun `an app that Android ends before the ring rings a minute later`() =
        runTest {
            rig.runtime().onState(rig.wearerState(rig.reading(120)))
            rig.clock.instant = t0.plusSeconds(20 * 60)
            val saved = rig.record.data.first()
            rig.alarm.sets.clear()
            rig.runtime().tick()
            assertEquals(listOf<Long?>(t0.epochSecond + 21 * 60, t0.epochSecond + 80 * 60), rig.alarm.sets.distinct())
            // as Android left it: nothing shown, nothing saved, the first alarm
            rig.record.update { saved }
            rig.presenter.log.clear()
            rig.clock.instant = t0.plusSeconds(21 * 60)
            rig.runtime().tick()
            assertEquals(listOf("show no_data"), rig.presenter.log)
        }
}
