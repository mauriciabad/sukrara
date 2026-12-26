// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.mauri.sukrara.core.model.AlertUiState
import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.GlucoseUnit
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.TreatmentKind
import app.mauri.sukrara.core.model.pump.AlarmKind
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.PumpFlow
import app.mauri.sukrara.graph.PumpCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/** The pill the card draws says and does the same as its button; an ended mute's pill (not drawn) does nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "en")
class PillActionTest {
    private val now = 1_800_000_000L

    @Test fun everyStatus() {
        val cases =
            listOf(
                CardStatus.None to PillAction.None,
                CardStatus.Needed(lowSide = true) to PillAction.Treat,
                CardStatus.Needed(lowSide = false) to PillAction.Treat,
                CardStatus.Taken(TreatmentKind.Carbs, now - 60, now + 600) to PillAction.Quiet(lowSide = true, taken = true),
                CardStatus.Taken(TreatmentKind.RapidInsulin, now - 60, now + 600) to PillAction.Quiet(lowSide = false, taken = true),
                CardStatus.Paused(lowSide = true, until = now + 600) to PillAction.Quiet(lowSide = true, taken = false),
                CardStatus.Paused(lowSide = false, until = CardStatus.NEVER) to PillAction.Quiet(lowSide = false, taken = false),
                CardStatus.Muted(until = now + 600) to PillAction.MuteAll,
                CardStatus.Muted(until = CardStatus.NEVER) to PillAction.MuteAll,
                // already over: the renderer draws no pill
                CardStatus.Taken(TreatmentKind.Carbs, now - 900, now) to PillAction.None,
                CardStatus.Paused(lowSide = true, until = now - 1) to PillAction.None,
                CardStatus.Muted(until = now) to PillAction.None,
            )
        for ((status, action) in cases) assertEquals(status.toString(), action, PillAction.of(status, now, canAdd = true))
    }

    @Test fun withoutAddingEntriesTheTreatPillDoesNothing() {
        assertEquals(PillAction.None, PillAction.of(CardStatus.Needed(lowSide = true), now, canAdd = false))
        assertEquals(PillAction.MuteAll, PillAction.of(CardStatus.Muted(now + 60), now, canAdd = false))
    }

    /** Mute all on while out of range: the card shows the side as muted, and only Mute all's Unmute ends it. */
    @Test fun aSideMutedByMuteAllOpensMuteAll() {
        assertEquals(
            PillAction.MuteAll,
            PillAction.of(CardStatus.Paused(lowSide = false, until = now + 600), now, canAdd = true, muteAll = true),
        )
    }

    @Test fun anEndedSensorPairsANewOne() {
        assertEquals(PillAction.ReplaceSensor, PillAction.of(CardStatus.Needed(lowSide = true), now, canAdd = true, ended = true))
    }

    private val high = CardStatus.Needed(lowSide = false)
    private val low = CardStatus.Needed(lowSide = true)

    private fun pump(
        automation: Automation?,
        flow: PumpFlow = PumpFlow.Flowing,
        alarm: AlarmKind? = null,
    ) = PumpCard(t = Samples.NOW.epochSecond - 60, iob = 1.2, rate = 0.8, flow = flow, automation = automation, alarm = alarm)

    /** The button's action and TalkBack's words over the card with [status] and [pump]. */
    private fun button(
        status: CardStatus,
        pump: PumpCard?,
        ended: Boolean = false,
    ): Pair<PillAction, String> {
        Locale.setDefault(Locale.ENGLISH)
        val base = if (ended) Samples.wearer(last = 240, sensor = SensorState.Ended) else Samples.wearer(last = 240)
        val glucose = base.copy(alerts = AlertUiState(status = status))
        val look = homeLook(glucose, Samples.NOW, GlucoseUnit.MGDL)
        if (ended) assertTrue("a value beside the ended sensor", look.ended)
        val state =
            HomeUiState(
                glucose = glucose,
                now = Samples.NOW,
                look = look,
                reason = null,
                banner = null,
                firstProblem = null,
                nextSetupStep = null,
                dataProblems = emptyList(),
                treatments = emptyList(),
                undo = null,
            )
        val resources = ApplicationProvider.getApplicationContext<Context>().resources
        return pillAction(state, pump) to pillWords(state, pump, resources)
    }

    /** #339: over a pump card the button is the drawn pill's, never *Take insulin* from the alert alone. */
    @Test fun theButtonIsThePillTheCardDrawsBesideAPump() {
        val mute = CardStatus.Paused(lowSide = false, until = Samples.NOW.epochSecond + 600)
        val none = PillAction.None to ""
        assertEquals("no pump", PillAction.Treat to "Take insulin", button(high, null))
        assertEquals("manual", PillAction.Treat to "Take insulin", button(high, pump(Automation.Manual)))
        for (a in listOf(Automation.Automatic, Automation.Unknown, null)) assertEquals("$a", none, button(high, pump(a)))
        assertEquals("a low", PillAction.Treat to "Eat carbs", button(low, pump(null)))
        val bg = pump(Automation.Automatic, alarm = AlarmKind.BgRequired)
        assertEquals("the pump asks", PillAction.None to "Enter BG", button(high, bg))
        assertEquals("over a mute's countdown", PillAction.None to "Enter BG", button(mute, bg))
        val over = pump(Automation.Manual, flow = PumpFlow.PauseOver)
        assertEquals("a pause past its end", PillAction.None to "Insulin stopped", button(high, over))
    }

    @Test fun theEndedSensorsPillIsItsOwnButtonBesideAPump() {
        val (action, words) = button(high, pump(null), ended = true)
        assertEquals(PillAction.ReplaceSensor, action)
        assertTrue(words, "Replace sensor" in words)
        assertEquals(PillAction.Treat to "Take insulin", button(high, pump(Automation.Manual), ended = true))
        val bg = pump(Automation.Automatic, alarm = AlarmKind.BgRequired)
        assertEquals("the pump's pill takes its place", PillAction.None to "Enter BG", button(high, bg, ended = true))
    }
}
