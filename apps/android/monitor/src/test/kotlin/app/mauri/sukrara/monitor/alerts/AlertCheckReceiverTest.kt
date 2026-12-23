// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.core.model.GlucoseState
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/**
 * The alarm receiver's path ([app.mauri.sukrara.monitor.AlertCheckReceiver] calls only `tick()`): with the service dead
 * every wake-up meets a fresh process, no hub, only the saved record, and still posts no data on time, exactly once.
 */
class AlertCheckReceiverTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()

    @Test fun serviceDeadNoDataPostsOnceOnTime() =
        runTest {
            val first = rig.reading(120)
            rig.runtime().onState(rig.wearerState(latest = first))
            var headless = rig.runtime()
            while (rig.presenter.log.isEmpty()) {
                rig.clock.instant = Instant.ofEpochSecond(requireNotNull(rig.alarm.at))
                headless = rig.runtime() // a fresh process per wake-up
                headless.tick()
            }
            assertEquals(listOf("show no_data"), rig.presenter.log)
            assertEquals(first.t.epochSecond + 20 * 60, rig.clock.now().epochSecond)
            headless.tick() // a second wake-up (boot, time change) doesn't post again
            assertEquals(listOf("show no_data"), rig.presenter.log)
            rig.runtime().tick() // a new process shows it again, silently: it never rings twice
            assertEquals(listOf("show no_data", "resume no_data"), rig.presenter.log)
        }

    /**
     * A follower whose service died: the wearer's phone went quiet (no relay, no Bluetooth). Every alarm wake-up is a
     * fresh process with only the saved record, and "no data" for the wearer still posts once, on time (SPEC §3: a
     * follower checks `no_data` locally with its own settings, also when it mirrors the wearer).
     */
    @Test fun followerServiceDeadNoDataPostsOnceOnTime() =
        runTest {
            val first = rig.reading(118)
            rig.runtime().onState(rig.followerState(latest = first))
            assertTrue(rig.presenter.log.isEmpty())
            var headless = rig.runtime()
            var wakeUps = 0
            while (rig.presenter.log.isEmpty() && wakeUps++ < 20) {
                rig.clock.instant = Instant.ofEpochSecond(requireNotNull(rig.alarm.at))
                headless = rig.runtime() // a fresh process per wake-up
                headless.tick()
            }
            assertEquals(listOf("show no_data"), rig.presenter.log)
            assertEquals(listOf("Ana"), rig.presenter.who)
            assertEquals(first.t.epochSecond + 20 * 60, rig.clock.now().epochSecond)
            headless.tick()
            assertEquals(listOf("show no_data"), rig.presenter.log)
        }

    @Test fun theServiceAndTheReceiverShareOneRuntimeSoNothingPostsTwice() =
        runTest {
            val runtime = rig.runtime()
            val low = rig.reading(60)
            runtime.onState(rig.wearerState(latest = low))
            runtime.tick() // the receiver in the same process
            runtime.onState(rig.wearerState(latest = low)) // the hub emits the same reading again
            assertEquals(listOf("show low"), rig.presenter.log)
        }

    @Test fun neverStartedNeverAlertsFromTheReceiver() =
        runTest {
            rig.clock.instant = rig.clock.now().plusSeconds(6 * 3600)
            rig.runtime().tick()
            assertTrue(rig.presenter.log.isEmpty())
            assertNull(rig.alarm.at)
        }

    @Test fun startFreshClearsEverythingAndNothingComesBackAfterARestart() =
        runTest {
            val runtime = rig.runtime()
            runtime.onState(rig.wearerState(latest = rig.reading(60)))
            assertEquals("low", rig.presenter.slots[AlertGroup.LEVEL])
            runtime.reset()
            assertTrue(rig.presenter.slots.isEmpty())
            // only the look, a minute later, at whether the change it was made for came (#354)
            assertEquals(rig.clock.now().epochSecond + 60, rig.alarm.at)
            rig.alarm.at = null
            assertEquals(AlertRecord(), rig.record.data.first())
            rig.clock.instant = rig.clock.now().plusSeconds(3600)
            val next = rig.runtime() // a restart after Start fresh, before setup chose a role
            next.onState(GlucoseState.Initial)
            next.tick()
            assertTrue(rig.presenter.slots.isEmpty())
            assertNull(rig.alarm.at)
        }
}
