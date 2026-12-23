// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlertQuietReason
import app.mauri.sukrara.core.model.AlertQuietSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** What an alarm's page over the lock screen shows in every state it can get into (#368). */
class AlarmPageTest {
    private val until = Instant.parse("2026-01-15T03:30:00Z")
    private val low = AlarmUp("low", "Low")
    private val veryLow = AlarmUp("very_low", "Very low")
    private val falling = AlarmUp("falling_fast", "Falling fast", alarm = false)
    private val ended = AlarmUp(AlarmUp.SENSOR_ENDED, "Sensor ended")

    private fun muted(kind: String) =
        AlertQuietSide(
            kind,
            matching = true,
            AlertQuietReason.Muted,
            until,
            relaxMin = 0,
            canRemindLess = false,
        )

    @Test fun `it opens with the ring's own words and waits for the alerts to say what is up`() {
        val opening = AlarmPage.Opening("Very low")
        assertEquals(opening, opening.next(emptyList(), emptyList()))
        assertFalse(opening.done)
        assertEquals(AlarmPage.Up(veryLow), opening.next(listOf(veryLow), emptyList()))
    }

    @Test fun `the newest alarm is the page's, the others are a line`() {
        val page = AlarmPage.Up(low).next(listOf(veryLow, falling), emptyList())
        assertEquals(AlarmPage.Up(veryLow, listOf("Falling fast")), page)
    }

    @Test fun `an alert that doesn't ring like an alarm never keeps the page`() {
        assertEquals(AlarmPage.Over(low), AlarmPage.Up(low).next(listOf(falling), emptyList()))
    }

    @Test fun `muted, it says until when, and unmuted it is the alarm's again`() {
        val page = AlarmPage.Up(veryLow).next(emptyList(), listOf(muted("low")))
        assertEquals("a very low is on the low side", AlarmPage.Muted(veryLow, until), page)
        assertTrue(page.done)
        assertEquals(AlarmPage.Up(low), page.next(listOf(low), emptyList()))
    }

    /** The two sources tell it one after the other: the page never stays on the first word. */
    @Test fun `gone first and muted a moment later is muted`() {
        val over = AlarmPage.Up(low).next(emptyList(), emptyList())
        assertEquals(AlarmPage.Over(low), over)
        assertEquals(AlarmPage.Muted(low, until), over.next(emptyList(), listOf(muted("low"))))
    }

    @Test fun `another side's mute or a treatment's quiet isn't this alarm's mute`() {
        assertEquals(AlarmPage.Over(low), AlarmPage.Up(low).next(emptyList(), listOf(muted("high"))))
        val carbs = muted("low").copy(reason = AlertQuietReason.AfterCarbs)
        assertEquals(AlarmPage.Over(low), AlarmPage.Up(low).next(emptyList(), listOf(carbs)))
    }

    @Test fun `muting one alarm leaves the other one's page`() {
        val both = AlarmPage.Up(low).next(listOf(low, ended), emptyList())
        assertEquals(AlarmPage.Up(low, listOf("Sensor ended")), both)
        assertEquals(AlarmPage.Up(ended), both.next(listOf(ended), listOf(muted("low"))))
        assertFalse("nothing to mute", ended.mutes)
    }

    @Test fun `back in range it is over, and a new ring takes the page back`() {
        val over = AlarmPage.Up(low).next(emptyList(), emptyList())
        assertTrue(over.done)
        assertEquals(AlarmPage.Up(veryLow), over.next(listOf(veryLow), emptyList()))
    }
}
