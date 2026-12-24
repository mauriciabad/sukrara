// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.Doses
import app.mauri.sukrara.alerts.PumpSetNow
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * SPEC §9 through the Android runtime (the scenarios run the rules; this runs their wiring): her pump, her bolus 90 min
 * ago, a high that stays: it asks once with sound, a restart shows it again without sound, the high ending takes it
 * away; on a follower's phone it never asks. The Mac's `theUnexplainedHighChecklistAsksOnceAndGoes`.
 */
class HighCheckRuntimeTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val bolus = rig.clock.now().epochSecond

    private fun at(min: Long) {
        rig.clock.instant = java.time.Instant.ofEpochSecond(bolus + min * 60)
    }

    private suspend fun AlertRuntime.high(mgdl: Int, follower: Boolean = false) =
        onState(if (follower) rig.followerState(rig.reading(mgdl)) else rig.wearerState(rig.reading(mgdl)))

    private suspend fun AlertRuntime.herPumpAndBolus() {
        val doses = Doses(rapid = listOf(bolus))
        rig.treatments.value = treatmentsOf(doses)
        onDoses(doses)
        onPumpSet(PumpSetNow(start = bolus - 3 * 86_400))
    }

    @Test fun asksOnceWithSoundResumesSilentlyAndGoesWithTheHigh() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.herPumpAndBolus()
            for (m in 69L..89L step 5) {
                at(m)
                runtime.high(280)
            }
            assertEquals("89 min after her bolus: not yet", emptyList<Boolean?>(), rig.highCheck.calls)
            at(90)
            runtime.high(280)
            assertEquals(listOf<Boolean?>(true), rig.highCheck.calls)
            at(95)
            runtime.high(282)
            assertEquals("once per high", listOf<Boolean?>(true), rig.highCheck.calls)
            // a process death: a new runtime over the same stores shows it again without sound
            val restarted = rig.runtime()
            restarted.start()
            assertEquals(listOf(true, false), rig.highCheck.calls)
            restarted.onPumpSet(PumpSetNow(start = bolus - 3 * 86_400))
            at(100)
            restarted.high(150)
            assertEquals("the high is over", listOf(true, false, null), rig.highCheck.calls)
        }

    /** #359: the clock is set back an hour, half an hour after her bolus: it asks 90 min after it all the same. */
    @Test fun asksOnTimeWithTheClockSetBack() =
        runBlocking {
            val runtime = rig.runtime()

            suspend fun highAt(min: Long, clock: Long) {
                at(min + clock)
                rig.elapsed = 1_000 + min * 60
                runtime.high(280)
            }
            highAt(0, 0)
            runtime.herPumpAndBolus()
            for (m in 5L..30L step 5) highAt(m, 0)
            for (m in 35L..85L step 5) highAt(m, -60)
            assertEquals("85 min after her bolus: not yet", emptyList<Boolean?>(), rig.highCheck.calls)
            highAt(90, -60)
            assertEquals(listOf<Boolean?>(true), rig.highCheck.calls)
        }

    @Test fun aFollowersPhoneNeverAsks() =
        runBlocking {
            val runtime = rig.runtime()
            runtime.herPumpAndBolus()
            for (m in 70L..120L step 5) {
                at(m)
                runtime.high(280, follower = true)
            }
            assertEquals(emptyList<Boolean?>(), rig.highCheck.calls)
        }
}
