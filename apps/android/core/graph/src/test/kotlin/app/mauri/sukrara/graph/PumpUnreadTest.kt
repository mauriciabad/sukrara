// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.graph

import app.mauri.sukrara.core.model.CardStatus
import app.mauri.sukrara.core.model.Survived
import app.mauri.sukrara.core.model.pump.Automation
import app.mauri.sukrara.core.model.pump.PumpAlgorithm
import app.mauri.sukrara.core.model.pump.PumpAutomation
import app.mauri.sukrara.core.model.pump.PumpCaps
import app.mauri.sukrara.core.model.pump.PumpMode
import app.mauri.sukrara.core.model.pump.PumpRank
import app.mauri.sukrara.core.model.pump.PumpSourceInfo
import app.mauri.sukrara.core.model.pump.PumpState
import app.mauri.sukrara.core.model.pump.PumpStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Pump data the card can't work out: nothing of the pump is drawn, and a high never asks for insulin on top of it (#339). */
class PumpUnreadTest {
    private val now = 1_800_000_000L
    private val info =
        PumpSourceInfo("synthetic", null, PumpAlgorithm.Unknown, PumpCaps(true, true, true, true, true, true), PumpRank.Online, 300, 60)

    @After fun quiet() {
        Survived.note = { _, _ -> }
    }

    @Test fun aHighAsksForNothingWhenThePumpCantBeWorkedOut() {
        val noted = mutableListOf<String>()
        Survived.note = { what, _ -> noted += what }
        val broken =
            object : AbstractList<PumpMode>() {
                override val size = 1

                override fun get(index: Int): PumpMode = error("a stored row")
            }
        val status = PumpStatus(now - 60, automation = PumpAutomation(Automation.Manual, t = now - 60))
        val card = PumpCard.forCard(PumpState(info, status, modes = broken), now, emptyList())
        assertEquals("the failure is reported", listOf("pump card"), noted)
        assertNotNull(card)
        assertEquals(CardStatus.None, StatusBadge.shown(CardStatus.Needed(lowSide = false), card, now))
        val low = CardStatus.Needed(lowSide = true)
        assertEquals("a low still asks for carbs", low, StatusBadge.shown(low, card, now))
        assertNull("no number", card!!.iob)
        assertEquals("no shape", false, card.sendsIob)
        assertEquals("no state", 0, card.states.size)
    }

    @Test fun noPumpStaysNoPump() {
        assertNull(PumpCard.forCard(PumpState.None, now, emptyList()))
    }
}
