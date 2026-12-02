// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.sensor.source

import app.mauri.sukrara.sensor.SensorProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TwoAppsWatchTest {
    private fun TwoAppsWatch.failedSession(nowMs: Long): Boolean {
        connected()
        return ended(nowMs)
    }

    @Test
    fun twoSessionsInARowWithoutAReadingProbe() {
        val w = TwoAppsWatch()
        assertFalse(w.failedSession(0))
        assertTrue(w.failedSession(60_000))
    }

    @Test
    fun aReadingOrAnExplainedSessionResetsTheCount() {
        val w = TwoAppsWatch()
        assertFalse(w.failedSession(0))
        w.connected()
        w.reading()
        assertFalse(w.ended(60_000))
        assertFalse(w.failedSession(120_000))
        // warming up: no glucose on purpose
        w.connected()
        w.explained()
        assertFalse(w.ended(180_000))
        assertFalse(w.failedSession(240_000))
        assertTrue(w.failedSession(300_000))
    }

    @Test
    fun noSessionNoTrigger() {
        val w = TwoAppsWatch()
        // out of range: the link never comes up, nothing ends
        assertFalse(w.ended(0))
        assertFalse(w.ended(1))
    }

    @Test
    fun aQuietProbeWaitsTheGapBeforeTheNext() {
        val w = TwoAppsWatch()
        w.failedSession(0)
        assertTrue(w.failedSession(60_000))
        w.probedQuiet(140_000)
        w.failedSession(200_000)
        assertFalse(w.failedSession(260_000))
        w.failedSession(140_000 + TwoAppsWatch.PROBE_GAP_MS)
        assertTrue(w.failedSession(140_000 + TwoAppsWatch.PROBE_GAP_MS + 1))
    }

    @Test
    fun steppingBackEndsWhenFreed() {
        val w = TwoAppsWatch()
        w.probedHeld()
        assertTrue(w.yielding)
        w.free()
        assertFalse(w.yielding)
        assertEquals(0, w.failedInRow)
    }

    @Test
    fun theLinkIsFreeAfterThreeQuietMinutes() {
        val seen = LinkSeen(0)
        assertFalse(seen.any)
        assertFalse(seen.free(TwoAppsWatch.FREE_AFTER_MS - 1))
        seen.up(60_000)
        assertTrue(seen.any)
        assertFalse(seen.free(TwoAppsWatch.FREE_AFTER_MS))
        assertTrue(seen.free(60_000 + TwoAppsWatch.FREE_AFTER_MS))
    }

    @Test
    fun theG7IsReadAlongAndNeverWatched() {
        assertFalse(SensorProfile.DexcomG7.holdsSession)
        assertFalse(SensorProfile.DexcomG7Long.holdsSession)
        assertTrue(SensorProfile.Libre3.holdsSession)
        assertTrue(SensorProfile.DexcomG6.holdsSession)
        assertTrue(SensorProfile.SmartGuide.holdsSession)
        assertTrue(SensorProfile.AidexX.holdsSession)
    }

    @Test
    fun everyOfficialAppIsAReader() {
        assertTrue(ReaderApps.ALL.containsAll(ReaderApps.OFFICIAL))
        assertTrue("com.abbott.adc.freestyle.libre.es" in ReaderApps.LIBRE)
        assertTrue("com.freestylelibre3.app.es" in ReaderApps.LIBRE_3)
        assertEquals(ReaderApps.ALL.size, ReaderApps.ALL.toSet().size)
    }
}
