// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.dexcomapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The diagnostic line about posts that come together (docs/56 "A number that repeats"): counts and times, never a number. */
class DexcomBurstsTest {
    private val bursts = DexcomBursts()

    @Test
    fun `three posts within 2 s say so once the next group starts`() {
        assertNull(bursts.post(1000, changed = false, picture = 1, sinceReadingS = null))
        bursts.other(1300)
        assertNull("a lone repeated post says nothing", bursts.post(1300, changed = true, picture = 2, sinceReadingS = 300))
        assertNull(bursts.post(1301, changed = false, picture = 2, sinceReadingS = 1))
        assertNull(bursts.post(1302, changed = false, picture = 2, sinceReadingS = 2))
        assertEquals(
            "dexcom burst: 3 posts in 2 s, number changed, 300 s after the last reading, graph changed, other post yes",
            bursts.post(1330, changed = false, picture = 2, sinceReadingS = 30),
        )
    }

    /** What would tell a steady glucose from a sensor out of range: a burst with the same number and another graph. */
    @Test
    fun `a burst with the same number`() {
        bursts.post(1000, changed = false, picture = 1, sinceReadingS = 270)
        bursts.post(1300, changed = false, picture = 7, sinceReadingS = 570)
        bursts.post(1301, changed = false, picture = 7, sinceReadingS = 571)
        assertEquals(
            "dexcom burst: 2 posts in 2 s, number same, 570 s after the last reading, graph changed, other post no",
            bursts.post(1330, changed = false, picture = 7, sinceReadingS = 600),
        )
    }

    @Test
    fun `without a graph, and before any reading`() {
        bursts.post(1000, changed = true, picture = null, sinceReadingS = null)
        assertEquals(
            "dexcom burst: 1 posts in 2 s, number changed, no reading before, graph none, other post no",
            bursts.post(1030, changed = false, picture = null, sinceReadingS = null),
        )
    }
}
