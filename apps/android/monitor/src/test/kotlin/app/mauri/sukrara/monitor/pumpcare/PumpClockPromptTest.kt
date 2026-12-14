// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.pumpcare

import app.mauri.sukrara.monitor.pumpcare.PumpClockPrompt.Step
import org.junit.Assert.assertEquals
import org.junit.Test

/** The new-time-zone prompt's rule, case by case (UTC offsets in hours; now = 1 000 000). */
class PumpClockPromptTest {
    private val now = 1_000_000L

    private fun step(
        pump: Int?,
        phone: Int,
        asked: String = "",
        seen: String = "",
        on: Boolean = true,
        ageS: Long = 0,
    ) = PumpClockPrompt.step(on, pump?.let { PumpClockNow(it * 3600L, now - ageS) }, phone * 3600L, now, asked, seen)

    @Test fun cases() {
        // a trip east: the pump 6 h behind
        assertEquals(Step.Ask("0/21600", 21_600), step(pump = 0, phone = 6))
        // west: ahead
        assertEquals(Step.Ask("3600/-14400", -18_000), step(pump = 1, phone = -4))
        // the same mismatch already up, or swiped: nothing
        assertEquals(Step.Keep, step(pump = 0, phone = 6, asked = "0/21600"))
        assertEquals(Step.Keep, step(pump = 0, phone = 6, seen = "0/21600"))
        // another mismatch replaces it
        assertEquals(Step.Ask("0/25200", 25_200), step(pump = 0, phone = 7, asked = "0/21600"))
        // they match: it goes and the swipe is forgotten (a later trip asks again)
        assertEquals(Step.Clear(forget = true), step(pump = 6, phone = 6, asked = "0/21600"))
        assertEquals(Step.Clear(forget = true), step(pump = 6, phone = 6, seen = "0/21600"))
        assertEquals(Step.Keep, step(pump = 6, phone = 6))
        // an hour-old clock decides nothing; a 12-h-old one no longer counts
        assertEquals(Step.Keep, step(pump = 0, phone = 6, ageS = 2 * 3600))
        assertEquals(Step.Clear(forget = false), step(pump = 0, phone = 6, asked = "0/21600", ageS = 13 * 3600))
        // off, or no CareLink clock: what was up goes
        assertEquals(Step.Clear(forget = false), step(pump = 0, phone = 6, asked = "0/21600", on = false))
        assertEquals(Step.Clear(forget = false), step(pump = null, phone = 6, asked = "0/21600"))
        assertEquals(Step.Keep, step(pump = null, phone = 6))
    }

    @Test fun apartIsThePagesLine() {
        assertEquals(21_600L, PumpClockPrompt.apart(true, PumpClockNow(0, now), 21_600, now))
        assertEquals(null, PumpClockPrompt.apart(true, PumpClockNow(0, now), 600, now))
        assertEquals(null, PumpClockPrompt.apart(false, PumpClockNow(0, now), 21_600, now))
        assertEquals(null, PumpClockPrompt.apart(true, PumpClockNow(0, now - 13 * 3600), 21_600, now))
    }

    @Test fun aHalfHourZoneCountsAndDriftDoesNot() {
        assertEquals(Step.Keep, PumpClockPrompt.step(true, PumpClockNow(0, now), 29 * 60L, now, "", ""))
        assertEquals(Step.Ask("0/1800", 1800), PumpClockPrompt.step(true, PumpClockNow(0, now), 30 * 60L, now, "", ""))
    }
}
