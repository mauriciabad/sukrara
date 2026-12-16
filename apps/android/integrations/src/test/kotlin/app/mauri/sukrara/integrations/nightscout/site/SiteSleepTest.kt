// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.nightscout.site

import app.mauri.sukrara.core.model.wake.SleepPoll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Nightscout site read by a sleeping phone: how old its readings are when they come, and the calls it takes. */
class SiteSleepTest {
    private val start = 1_800_000_000L

    private class Night(
        /** Calls an hour. */
        val perHour: Double,
        /** Each reading's age (s) when a call first had it. */
        val ages: List<Long>,
    )

    /** 8 h of a site with a reading every [cadence] s, there [lag] s after its time; [until] = its last reading. */
    private fun night(
        cadence: Long,
        lag: Long,
        low: Boolean = false,
        until: Long = Long.MAX_VALUE,
    ): Night {
        val sleep = SiteSleep()
        var now = start + 10
        var calls = 0
        var seen = 0L
        val ages = mutableListOf<Long>()
        while (now < start + 8 * 3600) {
            calls++
            val newest = minOf((now - lag - start).floorDiv(cadence) * cadence + start, until)
            if (newest > seen) ages += now - newest
            seen = newest
            val plan = NsPoll.waitS(now, newest, newest - cadence, failures = 0)
            now += maxOf(plan, sleep.waitS(plan, now, newest, newest - cadence, start, 0, low)!!)
        }
        return Night(calls / 8.0, ages.drop(12))
    }

    @Test
    fun `a 5-minute site is asked 12 times an hour, each reading under a minute after it is there`() {
        val n = night(cadence = 300, lag = 20)
        assertTrue("${n.perHour}", n.perHour <= 12.5)
        assertTrue("${n.ages}", n.ages.all { it <= 60 })
    }

    @Test
    fun `a site that gets its readings late isn't read a whole wake-up later each time`() {
        val n = night(cadence = 300, lag = 100)
        assertTrue("${n.ages.max()}", n.ages.all { it <= 210 })
        assertTrue("${n.perHour}", n.perHour <= 16.0)
    }

    @Test
    fun `a reading a minute - 12 calls an hour, 30 near a low`() {
        assertTrue(night(cadence = 60, lag = 20).perHour <= 15.0)
        val low = night(cadence = 60, lag = 20, low = true)
        assertTrue("${low.perHour}", low.perHour <= 36.0)
    }

    @Test
    fun `a site whose uploader stopped is asked less and less`() {
        // the first hour at most every 5 minutes, then 4 an hour
        assertTrue(night(cadence = 300, lag = 20, until = start + 600).perHour <= 6.0)
    }

    @Test
    fun `a site that doesn't answer`() {
        val s = SiteSleep()
        val waits = (1..4).map { s.waitS(NsPoll.waitS(start, null, null, it), start, null, null, start, it, false) }
        assertEquals(listOf(60L, 120L, 300L, 300L), waits)
        assertEquals(SleepPoll.RARE_S, s.waitS(300, start + 3600, null, null, start, 9, false))
    }
}
