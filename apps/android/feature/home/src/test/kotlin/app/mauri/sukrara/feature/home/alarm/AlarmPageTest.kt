// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.feature.home.alarm

import app.mauri.sukrara.alerts.AlertKind
import app.mauri.sukrara.core.model.AlarmUp
import app.mauri.sukrara.core.model.AlarmsNow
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

    private fun quiet(
        kind: String,
        reason: AlertQuietReason? = AlertQuietReason.Muted,
    ) = AlertQuietSide(kind, matching = true, reason, until, relaxMin = 0, canRemindLess = false)

    private fun up(vararg alarms: AlarmUp) = AlarmsNow(alarms.toList())

    @Test fun `it opens with the ring's own words and waits for the alerts to say what is up`() {
        val opening = AlarmPage.Opening("Very low")
        assertEquals(opening, opening.next(AlarmsNow()))
        assertFalse(opening.done)
        assertEquals(AlarmPage.Up(veryLow), opening.next(up(veryLow)))
    }

    @Test fun `the newest alarm is the page's, the others are a line`() {
        assertEquals(AlarmPage.Up(veryLow, listOf("Falling fast")), AlarmPage.Up(low).next(up(veryLow, falling)))
    }

    /** By default a very low rings like an alarm and a low doesn't: from one reading to the next it is the same low. */
    @Test fun `a very low that is a low now keeps the page`() {
        val quieter = low.copy(alarm = false)
        assertEquals(AlarmPage.Up(quieter), AlarmPage.Up(veryLow).next(up(quieter)))
    }

    /** Somebody answered it on the wearer's phone, or the night's rules ended: it is up all the same. */
    @Test fun `one that no longer rings like an alarm keeps it too`() {
        assertEquals(AlarmPage.Up(veryLow.copy(alarm = false)), AlarmPage.Up(veryLow).next(up(veryLow.copy(alarm = false))))
    }

    @Test fun `it says that the alert ended only with glucose in range`() {
        assertEquals(AlarmPage.Over(low), AlarmPage.Up(low).next(AlarmsNow(calm = true)))
        val gone = AlarmPage.Up(low).next(AlarmsNow())
        assertEquals("swiped away, still low", AlarmPage.Gone(low), gone)
        assertTrue(gone.done)
        assertEquals("another side's alert says nothing of this one", AlarmPage.Gone(low), AlarmPage.Up(low).next(up(falling)))
    }

    @Test fun `muted, after carbs or on its way back, it says so and how to undo it`() {
        for (reason in AlertQuietReason.entries) {
            val page = AlarmPage.Up(veryLow).next(AlarmsNow(quiet = listOf(quiet("low", reason))))
            assertEquals("a very low is on the low side", AlarmPage.Quiet(veryLow, quiet("low", reason)), page)
            assertTrue(page.done)
        }
        assertEquals("unmuted", AlarmPage.Up(low), AlarmPage.Quiet(veryLow, quiet("low")).next(up(low)))
    }

    @Test fun `another side's mute or a repeat made slower isn't this alarm's`() {
        assertEquals(AlarmPage.Gone(low), AlarmPage.Up(low).next(AlarmsNow(quiet = listOf(quiet("high"), quiet("low", null)))))
        assertEquals(AlarmPage.Gone(ended), AlarmPage.Up(ended).next(AlarmsNow(quiet = listOf(quiet("low")))))
    }

    @Test fun `muting one alarm leaves the other one's page`() {
        val both = AlarmPage.Up(low).next(up(low, ended))
        assertEquals(AlarmPage.Up(low, listOf("Sensor ended")), both)
        assertEquals(AlarmPage.Up(ended), both.next(AlarmsNow(listOf(ended), listOf(quiet("low")))))
        assertFalse("nothing to mute", ended.mutes)
    }

    /** An alarm that rings now has no heads-up over the page (`AlarmPageFront`), so the page must turn to it, whatever it showed. */
    @Test fun `every alarm that rings is the page's, whatever is up beside it`() {
        for (kind in AlertKind.entries) {
            val rang = AlarmUp(kind.wire, kind.wire)
            for (other in AlertKind.entries.filter { it != kind }) {
                for (loud in listOf(true, false)) {
                    val before = AlarmUp(other.wire, other.wire, alarm = loud)
                    assertEquals(rang, AlarmPage.Up(before).next(up(rang, before)).alarm)
                    assertEquals("the one before went", AlarmPage.Up(rang), AlarmPage.Up(before).next(up(rang)))
                }
            }
        }
    }

    /** The lengths of *Mute* are open, and something worse rings: it is seen at once. */
    @Test fun `only a worse alert or another side's outranks the one before`() {
        assertTrue(AlarmPage.Up(veryLow).outranks(AlarmPage.Up(low)))
        assertTrue(AlarmPage.Up(ended).outranks(AlarmPage.Up(low)))
        assertTrue(AlarmPage.Up(AlarmUp("high", "High")).outranks(AlarmPage.Up(veryLow)))
        assertFalse("getting better", AlarmPage.Up(low).outranks(AlarmPage.Up(veryLow)))
        assertFalse("the same again", AlarmPage.Up(low.copy(title = "Low · eat carbs")).outranks(AlarmPage.Up(low)))
        assertFalse(AlarmPage.Over(low).outranks(AlarmPage.Up(low)))
        assertFalse("nothing was open yet", AlarmPage.Up(low).outranks(AlarmPage.Opening("Low")))
    }

    @Test fun `a new ring takes the page back`() {
        assertEquals(AlarmPage.Up(veryLow), AlarmPage.Over(low).next(up(veryLow)))
    }
}
