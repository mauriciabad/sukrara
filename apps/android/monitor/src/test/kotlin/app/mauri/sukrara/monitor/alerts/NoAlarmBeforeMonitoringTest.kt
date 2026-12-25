// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.alerts.NightProfile
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.model.SourceSpec
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

/** no "no data" alarm before monitoring has started, and it arrives on time once it has. */
class NoAlarmBeforeMonitoringTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()

    @Test fun freshInstallWithoutRoleNeverAlertsOrSchedules() =
        runTest {
            val runtime = rig.runtime()
            runtime.onState(GlucoseState.Initial)
            repeat(6) {
                rig.clock.advance(Duration.ofHours(1))
                runtime.tick()
            }
            assertTrue(rig.presenter.log.isEmpty())
            assertNull(rig.alarm.at)
        }

    @Test fun setupSkippedWithoutASensorNeverAlerts() =
        runTest {
            val runtime = rig.runtime()
            runtime.onState(rig.wearerState(latest = null, monitoring = false))
            repeat(6) {
                rig.clock.advance(Duration.ofHours(1))
                runtime.tick()
                runtime.onState(rig.wearerState(latest = null, monitoring = false))
            }
            assertTrue(rig.presenter.log.isEmpty())
            assertNull(rig.alarm.at)
        }

    @Test fun firstReadingThenSilenceAlertsNoDataOnTime() =
        runTest {
            val runtime = rig.runtime()
            val first = rig.reading(120)
            runtime.onState(rig.wearerState(latest = first))
            val deadline = first.t.epochSecond + 20 * 60 // the default no-data threshold
            assertEquals(deadline, followAlarmsUntilNoData(runtime))
            assertTrue("no_data" in rig.published.firingKinds)
        }

    @Test fun monitoringStoppedClearsNoDataAndDisarms() =
        runTest {
            val runtime = rig.runtime()
            runtime.onState(rig.wearerState(latest = rig.reading(120)))
            rig.clock.advance(Duration.ofMinutes(25))
            runtime.tick()
            assertEquals("no_data", rig.presenter.slots[AlertGroup.NO_DATA])
            // the source reports no sensor (removed / monitoring stopped on purpose): the hub clears monitoringStartedAt
            runtime.onState(GlucoseState.Initial.copy(spec = SourceSpec.YourSensor, latest = null, monitoringStartedAt = null))
            assertNull(rig.presenter.slots[AlertGroup.NO_DATA])
            assertNull(rig.alarm.at)
        }

    /** Signed out in the evening, with night alerts on: the night's rules have a no data of their own, and nobody is read then either. */
    @Test fun monitoringStoppedBeforeTheNightStaysQuietThroughIt() =
        runTest {
            val runtime = rig.runtime()
            runtime.onSettings(AlertSettings().copy(night = NightProfile(on = true)))
            val last = rig.reading(120)
            runtime.onState(rig.wearerState(latest = last))
            runtime.onState(rig.wearerState(latest = last, monitoring = false))
            repeat(24) {
                assertNull("after $it h", runtime.noDataRingsAt())
                rig.clock.advance(Duration.ofHours(1))
                runtime.tick()
                runtime.onState(rig.wearerState(latest = last, monitoring = false))
                assertNull("after ${it + 1} h", rig.presenter.slots[AlertGroup.NO_DATA])
            }
            assertTrue("${rig.presenter.log}", rig.presenter.log.none { "no_data" in it })
            // read again, it counts from there: the same night, 20 min after the last reading
            rig.clock.advance(Duration.ofHours(14))
            val again = rig.reading(120)
            runtime.onState(rig.wearerState(latest = again))
            assertEquals(again.t.epochSecond + 20 * 60, followAlarmsUntilNoData(runtime))
        }

    /** Wakes at every alarm the runtime sets (as AlarmManager would) until no data posts; returns when it did. */
    private suspend fun followAlarmsUntilNoData(runtime: AlertRuntime): Long {
        repeat(20) {
            val at = requireNotNull(rig.alarm.at) { "no alarm armed before no data" }
            rig.clock.instant = java.time.Instant.ofEpochSecond(at)
            runtime.tick()
            if (rig.presenter.slots[AlertGroup.NO_DATA] == "no_data") return at
        }
        error("no data never posted")
    }
}
