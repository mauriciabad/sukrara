// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.wake

import app.mauri.sukrara.core.model.Reading
import app.mauri.sukrara.core.model.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** How long a sleeping phone leaves a source's next call. */
class SleepPollTest {
    @Test
    fun `a reading a minute is asked for every 5 minutes, on the sensor's minute`() {
        assertEquals(298L, SleepPoll.waitS(58, quietS = 10, stepS = 60))
        // a 5-minute site keeps its own time
        assertEquals(285L, SleepPoll.waitS(285, quietS = 60, stepS = 300))
    }

    @Test
    fun `near a low every 2 minutes, only on a reading that says something about now`() {
        assertEquals(118L, SleepPoll.waitS(58, quietS = 10, low = true, stepS = 60))
        assertEquals(298L, SleepPoll.waitS(58, quietS = 1200, low = true, stepS = 60))
    }

    @Test
    fun `a failure is tried again soon, then less and less, and rarely after an hour`() {
        assertEquals(listOf(60L, 120L, 300L, 300L), (1..4).map { SleepPoll.waitS(30, quietS = 300, failures = it) })
        // never sooner than the source's own plan (a 429, a backoff)
        assertEquals(600L, SleepPoll.waitS(600, quietS = 300, failures = 1))
        assertEquals(900L, SleepPoll.waitS(60, quietS = 3600, failures = 9))
        assertEquals(900L, SleepPoll.waitS(60, quietS = 3600))
        assertNull(SleepPoll.waitS(null, quietS = 0))
    }

    /** [mgdl] every 5 minutes, the last one now. */
    private fun readings(vararg mgdl: Int) =
        mgdl.mapIndexed { i, v -> Reading(Instant.ofEpochSecond(1_800_000_000L + i * 300L), v, null, SourceId.LibreLinkUp) }

    @Test
    fun `near a low - at the limit's edge, or falling to it before the next call`() {
        assertTrue(SleepPoll.near(readings(80), 70))
        assertFalse(SleepPoll.near(readings(81, 81), 70))
        assertTrue("3 mg/dL a minute", SleepPoll.near(readings(110, 95), 70))
        assertFalse("rising", SleepPoll.near(readings(80, 95), 70))
        assertTrue("low already", SleepPoll.near(readings(40, 50), 70))
        assertFalse("no low alert", SleepPoll.near(readings(50), null))
        assertFalse(SleepPoll.near(emptyList(), 70))
    }
}
