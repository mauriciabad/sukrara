// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.sensor.newsensor

import app.mauri.sukrara.sensor.SensorProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** CLAUDE.md "Complete flows": every step the person can be in shows a way out. */
class NewSensorPageTest {
    @Test
    fun `every step but the tap being read has exactly one exit, shown last`() {
        Steps.all.filter { it.second != NewSensorStep.ReadingNfc && it.second !is NewSensorStep.StillWorking }.forEach { (name, step) ->
            val actions = step.page().actions
            assertEquals(name, 1, actions.count { it.isExit })
            assertTrue(name, actions.last().isExit)
        }
    }

    @Test
    fun `the tap being read has no button (stopping could lose a started sensor's pairing) and shows progress`() {
        val page = NewSensorStep.ReadingNfc.page()
        assertTrue(page.actions.isEmpty())
        assertTrue(page.busy)
    }

    /** #375: the safe choice is the page's main button, and it is the way out. */
    @Test
    fun `a sensor that still gives readings - Wait first, beside Pair now`() {
        for ((name, step) in Steps.all.filter { it.second is NewSensorStep.StillWorking }) {
            val page = step.page()
            assertEquals(name, listOf(NewSensorAction.Wait, NewSensorAction.PairNow), page.actions)
            assertTrue(name, !page.quietMain)
        }
        val unknown = NewSensorStep.StillWorking(WorkingSensor(null), 60).page()
        assertEquals("no end known: none is said", null, unknown.note)
    }

    @Test
    fun `before the tap the exit cancels, after it the exit only closes the screen`() {
        Steps.all.filter { it.second !is NewSensorStep.StillWorking }.forEach { (name, step) ->
            val exit = step.page().actions.lastOrNull() ?: return@forEach
            val expected =
                when {
                    step.isPaired -> NewSensorAction.Close
                    step.isFinal || step is NewSensorStep.NfcFailed || step is NewSensorStep.TakeoverFailed -> NewSensorAction.Done
                    else -> NewSensorAction.Cancel
                }
            assertEquals(name, expected, exit)
        }
    }

    @Test
    fun `a dead end offers Juggluco first - no core, no NFC, not a Libre 3`() {
        listOf(
            NewSensorStep.CoreMissing,
            NewSensorStep.NoNfc,
            NewSensorStep.NfcFailed(NfcFailure.Libre2),
            NewSensorStep.NfcFailed(NfcFailure.OtherSensor),
        ).forEach {
            assertEquals(it.toString(), NewSensorAction.UseJuggluco, it.page().actions.first())
        }
    }

    @Test
    fun `a tag that isn't a sensor offers another tap first, not another source`() {
        assertEquals(
            listOf(NewSensorAction.TryAgain, NewSensorAction.Done),
            NewSensorStep.NfcFailed(NfcFailure.NotASensor).page().actions,
        )
    }

    @Test
    fun `a Dexcom whose app is on another phone has a way out to Dexcom Share`() {
        for (p in SensorProfile.pairable - SensorProfile.Libre3) {
            val page = NewSensorStep.SensorSetupStep(p).page()
            val dexcom = p.id.startsWith("dexcom")
            assertEquals(p.id, dexcom, NewSensorAction.UseDexcomShare in page.actions)
            assertEquals(p.id, dexcom, page.note != null)
            // the question stands over its own answer, not over *Pair*
            if (dexcom) assertEquals(p.id, NewSensorAction.UseDexcomShare, page.noteOf)
        }
    }

    @Test
    fun `a failed tap on a sensor can always switch to Juggluco`() {
        (NfcFailure.entries - NfcFailure.NotASensor).forEach {
            assertTrue(
                NewSensorStep
                    .NfcFailed(it)
                    .page()
                    .actions
                    .contains(NewSensorAction.UseJuggluco),
            )
        }
    }
}
