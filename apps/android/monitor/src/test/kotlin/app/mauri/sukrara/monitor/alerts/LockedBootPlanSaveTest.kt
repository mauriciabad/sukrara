// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertInput
import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.Rules
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.testing.SentLog
import app.mauri.sukrara.monitor.lockedboot.LockedBootPlan
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/** The alert runtime keeps the plan for the time before the first unlock in step with every save. */
class LockedBootPlanSaveTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()

    @Test fun everyReadingKeepsItsTimeButNotItsValue() =
        runTest {
            val r = rig.reading(140)
            rig.runtime().onState(rig.wearerState(latest = r))
            val plan = requireNotNull(rig.lockedBoot)
            assertTrue(plan.monitoring)
            assertEquals(r.t.epochSecond, plan.lastReadingAt)
            assertEquals(20, plan.noDataMin)
            assertEquals(60, plan.repeatMin)
            assertFalse("no glucose value in it", rig.lockedBoot.toString().contains("140"))
        }

    @Test fun beforeMonitoringStartsNothingIsSaidBeforeTheUnlock() =
        runTest {
            rig.runtime().onState(rig.wearerState(latest = null, monitoring = false))
            assertEquals(LockedBootPlan(), rig.lockedBoot)
        }

    /** #362: a phone that restarts and stays locked rings once past the end, unless what stopped was already told. */
    @Test fun pastTheEndThePlanSaysWhetherTheStopWasTold() =
        runTest {
            for (wearer in listOf(false, true)) {
                val rig = AlertRig()
                val t = rig.clock.now()
                val r = rig.reading(120)
                val hub = (if (wearer) rig.wearerState(r) else rig.followerState(r)).copy(monitoringStartedAt = t.minusSeconds(3600))
                val runtime = rig.runtime()
                runtime.onState(hub.copy(sensor = SensorState.Active(t.plusSeconds(600))))
                assertEquals("wearer $wearer: before the end", true, rig.lockedBoot?.pastEnd)
                runtime.onState(hub.copy(sensor = SensorState.PastEnd(t.minusSeconds(60))))
                assertEquals("wearer $wearer: it still sends", true, rig.lockedBoot?.pastEnd)
                rig.clock.instant = t.plusSeconds(901)
                runtime.tick()
                assertEquals("wearer $wearer: its notice rang", false, rig.lockedBoot?.pastEnd)
            }
        }

    @Test fun heldByMuteAllItIsStillToTellAndWithSensorEndedOffItIsNot() =
        runTest {
            val t = rig.clock.now()
            val hub =
                rig.followerState(rig.reading(120)).copy(
                    sensor = SensorState.PastEnd(t.minusSeconds(60)),
                    monitoringStartedAt = t.minusSeconds(3600),
                )
            val runtime = rig.runtime()
            runtime.onState(hub)
            runtime.process(AlertInput.MuteAll(t.epochSecond + 7200))
            rig.clock.instant = t.plusSeconds(901)
            runtime.tick()
            assertEquals(true, rig.lockedBoot?.pastEnd)
            assertEquals(t.epochSecond + 7200, rig.lockedBoot?.firstAlarm(t.epochSecond + 1200))
            runtime.onSettings(AlertSettings(sensorEnded = false))
            assertEquals(false, rig.lockedBoot?.pastEnd)
        }

    /** Shown without sound until the night ends, or begins: a phone that restarts and stays locked rings then, once. */
    @Test fun heldForTheNightOrTheDayItRingsWhenThatEnds() =
        runTest {
            for (offAtNight in listOf(true, false)) {
                val rig = AlertRig() // 08:54 UTC
                val t = rig.clock.now()
                val set = AlertSettings()
                val on = set.rule(AlertKind.NO_DATA)
                val off = on.copy(on = false)
                // in force now: *No data* off; from 12:00 on, or until then
                val (from, to) = if (offAtNight) 8 * 60 to 12 * 60 else 12 * 60 to 20 * 60
                val night = set.night.copy(on = true, fromMin = from, toMin = to).withRule(AlertKind.NO_DATA, if (offAtNight) off else on)
                rig.store.setSettings((if (offAtNight) set else set.withRule(AlertKind.NO_DATA, off)).copy(night = night))
                val runtime = rig.runtime()
                runtime.onState(
                    rig.followerState(rig.reading(120)).copy(
                        sensor = SensorState.PastEnd(t.minusSeconds(60)),
                        monitoringStartedAt = t.minusSeconds(3600),
                    ),
                )
                rig.clock.instant = t.plusSeconds(901)
                runtime.tick()
                val noon = Instant.parse("${t.toString().substringBefore('T')}T12:00:00Z").epochSecond
                val plan = rig.lockedBoot
                assertEquals("off at night $offAtNight", noon, plan?.firstAlarm(t.epochSecond + 1800))
                assertEquals("once", null, plan?.afterRing(noon)?.firstAlarm(noon + 60))
                runtime.sensorEndedSeen()
                assertEquals("swiped away it has told the person", false, rig.lockedBoot?.pastEnd)
            }
        }

    /** The readings stopped 40 min before the end, so the wearer's own notice rings at the end's very second. */
    @Test fun toldInTheSecondOfTheEndItIsToldAlready() =
        runTest {
            val t = rig.clock.now()
            val end = t.plusSeconds(2400)
            val runtime = rig.runtime()
            runtime.onState(
                rig.wearerState(rig.reading(120)).copy(sensor = SensorState.Active(end), monitoringStartedAt = t.minusSeconds(3600)),
            )
            rig.clock.instant = end
            runtime.tick()
            assertEquals(null, rig.lockedBoot?.firstAlarm(end.epochSecond + 7200))
        }

    @Test fun muteAllAndStartFreshReachThePlan() =
        runTest {
            val runtime = rig.runtime()
            runtime.onState(rig.wearerState(latest = rig.reading(120)))
            runtime.process(AlertInput.MuteAll(Rules.NEVER))
            assertEquals(Rules.NEVER, rig.lockedBoot?.muteAllUntil)
            runtime.reset()
            assertEquals(LockedBootPlan(), rig.lockedBoot)
        }
}
