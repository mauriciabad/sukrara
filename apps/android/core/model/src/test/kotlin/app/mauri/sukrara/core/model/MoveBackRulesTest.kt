// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The way back to the Libre app (#272): its rows and when each ticks by itself. */
class MoveBackRulesTest {
    private val at = 1_000L
    private val moved = MoveProgress(at = at, address = "AA:BB", viaLlu = true, signIn = true)

    @Test
    fun theRowsFollowWhatHappened() {
        assertEquals(listOf(MoveRow.LetGo, MoveRow.Scan, MoveRow.SignIn, MoveRow.LibreLinkUp), MoveBackRules.rows(moved))
        // never uploaded as the Libre app: no sign-in row; without LibreLinkUp no LibreLinkUp row
        assertEquals(listOf(MoveRow.LetGo, MoveRow.Scan), MoveBackRules.rows(moved.copy(signIn = false, viaLlu = false)))
        // a new sensor starts fresh in the Libre app: its own sign-in brings the identity back
        assertEquals(listOf(MoveRow.LetGo, MoveRow.Scan, MoveRow.LibreLinkUp), MoveBackRules.rows(moved.copy(newSensor = true)))
        assertFalse(MoveProgress().moved)
        assertTrue(moved.midway)
        assertFalse(moved.copy(done = true).midway)
    }

    @Test
    fun theScanTicksWhenTheLinkIsHeldTwoMinutes() {
        val nowMs = (at + 600) * 1000
        // the fight: the link comes and goes (held only now)
        assertEquals(moved, MoveBackRules.advance(moved, heldSinceMs = nowMs - 10_000, lluNewestS = null, nowMs = nowMs))
        assertEquals(moved, MoveBackRules.advance(moved, heldSinceMs = null, lluNewestS = null, nowMs = nowMs))
        val scanned = MoveBackRules.advance(moved, heldSinceMs = nowMs - MoveBackRules.HELD_MS, lluNewestS = null, nowMs = nowMs)
        assertEquals(nowMs / 1000, scanned.scannedAt)
        assertTrue(MoveBackRules.ticked(scanned, MoveRow.Scan))
        assertFalse(MoveBackRules.ticked(scanned, MoveRow.SignIn))
    }

    @Test
    fun aLibreLinkUpReadingAfterTheLetGoTicksTheScanThenOneAfterItTheRest() {
        val nowMs = (at + 300) * 1000
        // a reading from before the let-go proves nothing
        assertEquals(moved, MoveBackRules.advance(moved, null, lluNewestS = at - 30, nowMs = nowMs))
        val scanned = MoveBackRules.advance(moved, null, lluNewestS = at + 200, nowMs = nowMs)
        assertEquals(at + 300, scanned.scannedAt)
        assertEquals(0L, scanned.lluAt)
        val later = (at + 400) * 1000
        val back = MoveBackRules.advance(scanned, null, lluNewestS = at + 380, nowMs = later)
        assertEquals(at + 400, back.lluAt)
        assertTrue(MoveBackRules.ticked(back, MoveRow.SignIn))
        assertTrue(MoveBackRules.ticked(back, MoveRow.LibreLinkUp))
        assertTrue(MoveBackRules.complete(back))
    }

    @Test
    fun withoutLibreLinkUpTheSignInIsAnInstructionOnly() {
        val noLlu = moved.copy(viaLlu = false)
        val scanned = MoveBackRules.advance(noLlu, (at + 1) * 1000, null, (at + 200) * 1000)
        assertTrue(MoveBackRules.ticked(scanned, MoveRow.Scan))
        assertFalse(MoveBackRules.ticked(scanned, MoveRow.SignIn))
        assertTrue(MoveBackRules.complete(scanned))
    }

    @Test
    fun beforeTheMoveNothingTicks() {
        val none = MoveProgress()
        assertEquals(none, MoveBackRules.advance(none, 0, 5_000, 10_000_000))
    }

    @Test
    fun aLowOrARingingAlertWaits() {
        assertTrue(MoveBackRules.waitFirst(65, 70, alertRinging = false))
        assertTrue(MoveBackRules.waitFirst(120, 70, alertRinging = true))
        assertFalse(MoveBackRules.waitFirst(120, 70, alertRinging = false))
        assertFalse(MoveBackRules.waitFirst(null, 70, alertRinging = false))
    }
}
