// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertGroup
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** #406: what an ended process left on the phone's screen, once Sukrara runs again after a while. */
class AlertAfterAnAbsenceTest {
    /** Every line logged here could go in a report (#312). */
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val start = rig.clock.now()

    private fun after(seconds: Long) {
        rig.clock.instant = start.plusSeconds(seconds)
    }

    @Test fun aLowWithAnOldGlucoseLeavesTheScreen() =
        runTest {
            rig.runtime().onState(rig.wearerState(latest = rig.reading(60)))
            assertTrue(rig.presenter.isShowing(AlertGroup.LEVEL))
            after(16 * 60)
            rig.runtime().start()
            assertFalse(rig.presenter.isShowing(AlertGroup.LEVEL))
        }

    /** The process ends every 5 s: what the *Mute all* held back rings at the first start, and is there without sound at the others. */
    @Test fun whatAMuteAllHeldBackRingsOnce() =
        runTest {
            val before = rig.runtime()
            before.onState(rig.wearerState(latest = rig.reading(200)))
            before.muteAll(5)
            assertFalse(rig.presenter.isShowing(AlertGroup.LEVEL))
            rig.presenter.posts.clear()
            for (n in 0 until 6) {
                after(8 * 60 + n * 5L)
                rig.runtime().start()
            }
            assertTrue(rig.presenter.isShowing(AlertGroup.LEVEL))
            assertEquals(listOf(false) + List(5) { true }, rig.presenter.posts.map { it.silent })
        }
}
