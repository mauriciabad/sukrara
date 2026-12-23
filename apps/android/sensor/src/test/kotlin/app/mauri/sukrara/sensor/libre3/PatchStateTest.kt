// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.libre3

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the direct client gives up on a sensor (2026-10-18: the owner's expired Libre 3 Plus looped for ever). */
class PatchStateTest {
    @Test
    fun running() {
        assertFalse(PatchState.ended(4))
        assertFalse(PatchState.stopNow(4))
    }

    @Test
    fun theOwnersExpiredSensor() {
        // state=5 currentLifeCount=21635 — ended, one glucose wait (grace) then stop
        assertTrue(PatchState.ended(5))
        assertFalse(PatchState.stopNow(5))
    }

    /** #343: past its wear length and still in state 4 it goes on sending; only its own word, or 12 h of nothing, ends it. */
    @Test
    fun pastWearLength() {
        assertFalse(PatchState.ended(4))
        assertFalse(PatchState.giveUp(21_612, 21_600))
        assertFalse(PatchState.giveUp(21_600 + 719, 21_600))
        assertTrue(PatchState.giveUp(21_600 + 720, 21_600))
    }

    @Test
    fun terminatedOrErrorStopsAtOnce() {
        for (s in 6..8) {
            assertTrue(PatchState.ended(s))
            assertTrue(PatchState.stopNow(s))
        }
    }

    @Test
    fun unknownWearLength() = assertFalse(PatchState.giveUp(30_000, 0))
}
