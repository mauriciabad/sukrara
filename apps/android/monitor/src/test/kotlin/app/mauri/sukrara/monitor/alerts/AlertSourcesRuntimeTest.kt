// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.alerts

import app.mauri.sukrara.alerts.AlertRinger
import app.mauri.sukrara.alerts.AlertSettings
import app.mauri.sukrara.core.testing.SentLog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Instant

/**
 * SPEC §2 "Alert sources": *Your pump* keeps Sukrara quiet only while that pump is in use and heard (`PumpRings`). The low
 * here rings on the pump, until its data stops.
 */
class AlertSourcesRuntimeTest {
    @get:Rule
    val sentLog = SentLog()

    private val rig = AlertRig()
    private val t0 = rig.clock.now().epochSecond

    /** Whether the pump the answer is about is in use and heard. */
    private var heard = true
    private val asked = mutableListOf<String>()
    private val runtime =
        rig.runtime { answeredFor, _ ->
            asked += answeredFor
            heard
        }

    private fun reading(
        mgdl: Int,
        s: Long,
    ) = runBlocking {
        rig.clock.instant = Instant.ofEpochSecond(t0 + s)
        runtime.onState(rig.wearerState(latest = rig.reading(mgdl)).copy(monitoringStartedAt = Instant.ofEpochSecond(t0)))
    }

    private val last get() = rig.presenter.posts.last()

    init {
        runBlocking { rig.store.setSettings(AlertSettings(rings = setOf(AlertRinger.PUMP))) }
    }

    @Test fun `the pump's data stops in the middle of a low and Sukrara rings at its next reminder`() {
        reading(65, 0)
        assertTrue("the pump rings this one", last.silent)
        assertEquals("the answer goes with its pump", setOf("miniMed"), asked.toSet())
        heard = false
        reading(64, 300)
        assertFalse("nobody knows that the pump rings", last.silent)
        heard = true
        reading(63, 600)
        assertTrue("heard again: its alarm to ring", last.silent)
    }

    @Test fun `a low with an answer that no longer holds rings`() {
        heard = false
        reading(65, 0)
        assertFalse(last.silent)
        // the answer stays stored: it counts again with the pump's next data
        assertEquals(setOf(AlertRinger.PUMP), runBlocking { rig.store.settings.first() }.rings)
    }

    @Test fun `the answer is stored with the pump it is about, whatever screen made it`() =
        runBlocking {
            assertEquals(
                "miniMed",
                rig.store.settings
                    .first()
                    .ringsPump,
            )
            rig.pump = "omnipod5"
            rig.store.updateSettings { it.copy(highCheck = false) }
            assertEquals(
                "another edit says nothing of it",
                "miniMed",
                rig.store.settings
                    .first()
                    .ringsPump,
            )
            rig.store.updateSettings { it.copy(rings = it.rings + AlertRinger.SUKRARA) }
            assertEquals(
                "omnipod5",
                rig.store.settings
                    .first()
                    .ringsPump,
            )
            rig.store.updateSettings { it.copy(rings = emptySet()) }
            assertEquals(
                "",
                rig.store.settings
                    .first()
                    .ringsPump,
            )
        }

    /** *Keep Ana's settings*: where Ana's alarms ring never becomes this phone's answer. */
    @Test fun `a wearer's mirrored settings never say where this phone's alarms ring`() {
        val theirs = AlertSettings(rings = setOf(AlertRinger.PUMP), ringsPump = "miniMed", highCheck = false)
        val mine = AlertMirror.effective(AlertSettings(), theirs)
        assertEquals(emptySet<AlertRinger>(), mine.rings)
        assertEquals("", mine.ringsPump)
        assertTrue(mine.highCheck)
    }
}
