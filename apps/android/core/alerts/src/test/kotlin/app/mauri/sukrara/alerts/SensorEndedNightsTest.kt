// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TreeMap
import java.util.TreeSet
import kotlin.random.Random

/**
 * SPEC §10 on made-up nights past a sensor's end, always the same ones: readings that stop, come back and come late, restarts,
 * Mute all, and no data off for the night. The notice is run only by what happens and by the alarm it asks for.
 */
class SensorEndedNightsTest {
    private class Night(
        /** What went wrong. */
        val wrong: List<String>,
        /** How long after the last reading came, or what held it ended, the last stop rang (s). */
        val delay: Long,
    )

    private class Span(
        val from: Long,
        val to: Long,
    ) {
        /** The end of it while [now] is in it, else 0. */
        fun until(now: Long): Long = if (now in from until to) to else 0
    }

    private fun night(seed: Int): Night {
        val random = Random(seed)
        val wrong = mutableListOf<String>()

        // when each reading comes, and when it was taken: every minute until the end, then in blocks, some of them late
        val arrivals = TreeMap<Long, Long>()
        for (t in END - 1800 until END step 60) arrivals[t] = t
        var taken = END
        repeat(random.nextInt(1, 5)) {
            taken += random.nextLong(1, 200) * 60
            val late = if (random.nextInt(3) == 0) random.nextLong(16, 120) * 60 else 0L
            repeat(random.nextInt(1, 50)) {
                arrivals[taken + late] = taken
                taken += 60 * random.nextLong(1, 4)
            }
        }
        val off = span(random, random.nextBoolean(), -60, 600)
        val muted = span(random, random.nextInt(3) == 0, 0, 300)
        val restarts = List(random.nextInt(0, 4)) { END + random.nextLong(0, 900) * 60 + 7 }.toSet()
        val events = TreeSet(arrivals.keys + restarts + listOf(off.from, muted.from).filter { it > 0 })

        var notice = SensorEndedNotice()
        var start: Long? = null
        var newest = 0L
        var arrived = 0L
        var back: Long? = null
        val rings = mutableListOf<Long>()
        var alarm: Long? = null
        while (true) {
            val now = listOfNotNull(events.firstOrNull(), alarm).minOrNull() ?: break
            events.remove(now)
            if (now in restarts) {
                notice = SensorEndedNotice(notice.state)
                start = now
            }
            arrivals[now]?.takeIf { it > newest }?.let {
                newest = it
                arrived = now
            }
            val sensor = SensorEndNow(END, sourceStart = start?.takeIf { newest < it }, id = "a")
            val fresh = now - newest <= STOPPED_S
            if (fresh && rings.isNotEmpty() && back == null) back = newest
            val effect = notice.evaluate(sensor, newest, true, muted.until(now), now, read = true, quietUntil = off.until(now))
            if (effect == SensorEndedEffect.RING) {
                if (fresh) wrong += "rang while readings came"
                if (muted.until(now) > 0 || off.until(now) > 0) wrong += "rang while held"
                rings += now
                back = null
            }
            alarm = notice.nextCheckAt(sensor, newest, muted.until(now), now, off.until(now))
            if (alarm != null && alarm <= now) return Night(wrong + "an alarm that has passed", 0)
        }
        // every stop is told, but for one after less than 15 min of readings
        val since = back ?: rings.lastOrNull()
        val due = since == null || newest - since >= STOPPED_S
        if (due && !notice.disproves(SensorEndNow(END, id = "a"), newest)) wrong += "a stop that nobody was told of"
        val held = maxOf(maxOf(arrived, END, restarts.maxOrNull() ?: 0), off.to, muted.to)
        return Night(wrong, (rings.lastOrNull()?.takeIf { it > newest } ?: held) - held)
    }

    private fun span(
        random: Random,
        any: Boolean,
        from: Long,
        longest: Long,
    ): Span {
        if (!any) return Span(0, 0)
        val start = END + random.nextLong(from, 600) * 60
        return Span(start, start + random.nextLong(30, longest + 1) * 60)
    }

    @Test fun `every stop is told once, never while readings come or it is held, and at most 15 min late`() {
        val nights = (1..NIGHTS).associateWith(::night)
        assertEquals(emptyMap<Int, List<String>>(), nights.mapValues { it.value.wrong }.filterValues { it.isNotEmpty() })
        val worst = nights.maxOf { it.value.delay }
        assertTrue("$worst s", worst <= STOPPED_S + 1)
    }

    private companion object {
        const val NIGHTS = 5_000
        const val END = 1_760_000_000L
        const val STOPPED_S = 900L
    }
}
