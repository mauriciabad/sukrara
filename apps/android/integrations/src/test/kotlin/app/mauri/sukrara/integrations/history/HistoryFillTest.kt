// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.history

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The automatic fill's rules (#299): which days are missing, when it may start, what a stop and a failure do. */
class HistoryFillTest {
    private val zone = ZoneId.of("Europe/Madrid")

    /** 13 Dec 2026, 13:00 in Madrid. */
    private val now = Instant.parse("2026-12-13T12:00:00Z")
    private val today = LocalDate.of(2026, 12, 13)

    /** Every hour of [days] full (12 stretches), except [hole] (start, hours) holding [left] stretches an hour. */
    private fun slots(
        days: ClosedRange<LocalDate>,
        hole: Pair<Instant, Int>? = null,
        left: Int = 0,
    ): Map<Long, Int> {
        val from = days.start.atStartOfDay(zone).toEpochSecond() / 3600
        val to =
            days.endInclusive
                .plusDays(1)
                .atStartOfDay(zone)
                .toEpochSecond() / 3600
        val gap = hole?.let { (at, h) -> at.epochSecond / 3600 until at.epochSecond / 3600 + h } ?: LongRange.EMPTY
        return (from until to).associateWith { if (it in gap) left else 12 }.filterValues { it > 0 }
    }

    private fun missing(
        slots: Map<Long, Int>,
        settled: Map<Long, Int> = emptyMap(),
    ) = HistoryFill.missing(now, zone, slots, settled, 90)

    @Test
    fun `an empty phone misses every day but today, whose hours are all the live channel's`() {
        val m = missing(emptyMap())
        assertEquals(89, m.size)
        assertEquals(today.minusDays(89), m.first())
        // yesterday's morning is older than the live 24 hours
        assertEquals(today.minusDays(1), m.last())
    }

    @Test
    fun `a full history misses nothing`() {
        assertTrue(missing(slots(today.minusDays(89)..today)).isEmpty())
    }

    @Test
    fun `a gap longer than the live 24 hours misses its days only`() {
        // the phone was off from 7 Dec 22:00 to 10 Dec 08:00 (local), MiniMed Mobile kept uploading
        val off =
            LocalDate
                .of(2026, 12, 7)
                .atTime(22, 0)
                .atZone(zone)
                .toInstant()
        val m = missing(slots(today.minusDays(89)..today, off to 58))
        assertEquals(listOf(LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 9), LocalDate.of(2026, 12, 10)), m)
    }

    @Test
    fun `a day holding most of its readings isn't missing (a sensor's warm-up, a short gap)`() {
        val warmUp =
            LocalDate
                .of(2026, 12, 1)
                .atTime(9, 0)
                .atZone(zone)
                .toInstant()
        assertTrue(missing(slots(today.minusDays(89)..today, warmUp to 4)).isEmpty())
        // 5 empty hours: under 80 %
        assertEquals(listOf(LocalDate.of(2026, 12, 1)), missing(slots(today.minusDays(89)..today, warmUp to 5)))
        // half the readings of 10 hours: 79 % of the day
        assertEquals(listOf(LocalDate.of(2026, 12, 1)), missing(slots(today.minusDays(89)..today, warmUp to 10, left = 6)))
    }

    @Test
    fun `a settled day isn't asked again, unless the phone lost readings of it since`() {
        val day = LocalDate.of(2026, 11, 20)
        val gap = day.atTime(0, 0).atZone(zone).toInstant()
        val s = slots(today.minusDays(89)..today, gap to 10)
        val held = HistoryFill.held(day, zone, s)
        assertEquals(listOf(day), missing(s))
        // CareLink was asked for it once it had ended: it had nothing more
        assertTrue(missing(s, mapOf(day.toEpochDay() to held)).isEmpty())
        // the readings went since (another person, an update that emptied the database): asked again
        val fewer = slots(today.minusDays(89)..today, gap to 20)
        assertEquals(listOf(day), missing(fewer, mapOf(day.toEpochDay() to held)))
    }

    @Test
    fun `days settle only once they ended a while before the ask, and older than the period go`() {
        val s = slots(today.minusDays(89)..today)
        val asked = listOf(today.minusDays(2), today.minusDays(1), today)
        val m = HistoryFill.settle(FillMemory("wearer_a", mapOf(today.minusDays(120).toEpochDay() to 288)), asked, now, zone, s, 90)
        assertEquals(setOf(today.minusDays(2).toEpochDay(), today.minusDays(1).toEpochDay()), m.settled.keys)
        assertEquals(288, m.settled[today.minusDays(1).toEpochDay()])
        // just after midnight, yesterday isn't settled yet (late uploads)
        val early =
            LocalDate
                .of(2026, 12, 13)
                .atTime(1, 0)
                .atZone(zone)
                .toInstant()
        val e = HistoryFill.settle(FillMemory("wearer_a"), asked, early, zone, s, 90)
        assertEquals(setOf(today.minusDays(2).toEpochDay()), e.settled.keys)
    }

    @Test
    fun `it starts by itself unless the person stopped it, never twice in half an hour, and backs off after failures`() {
        val fresh = FillMemory("wearer_a")
        assertTrue(HistoryFill.due(fresh, now))
        assertFalse(HistoryFill.due(fresh.copy(off = true), now))
        val tried = fresh.copy(triedAt = now.epochSecond)
        assertFalse(HistoryFill.due(tried, now + Duration.ofMinutes(29)))
        assertTrue(HistoryFill.due(tried, now + Duration.ofMinutes(30)))
        for ((failures, wait) in listOf(
            1 to Duration.ofHours(1),
            2 to Duration.ofHours(4),
            3 to Duration.ofDays(1),
            9 to Duration.ofDays(1),
        )) {
            val f = tried.copy(failures = failures)
            assertFalse("$failures", HistoryFill.due(f, now + wait - Duration.ofMinutes(1)))
            assertTrue("$failures", HistoryFill.due(f, now + wait))
        }
        // a stop sticks whatever the time
        assertFalse(HistoryFill.due(tried.copy(off = true), now + Duration.ofDays(30)))
    }

    @Test
    fun `another CareLink login starts over`() {
        val m = FillMemory("wearer_a", mapOf(1L to 2), off = true, failures = 2, triedAt = 5)
        assertEquals(m, HistoryFill.memoryFor(m, "wearer_a"))
        assertEquals(FillMemory("wearer_b"), HistoryFill.memoryFor(m, "wearer_b"))
    }

    @Test
    fun `home's tip shows only where the fill can't bring the days by itself`() {
        val m = FillMemory("wearer_a")
        assertEquals(FillStatus.Fills, FillStatus.of(online = true, running = false, memory = m))
        assertEquals(FillStatus.Running, FillStatus.of(online = true, running = true, memory = m.copy(off = true)))
        assertEquals(FillStatus.Stopped, FillStatus.of(online = true, running = false, memory = m.copy(off = true)))
        assertEquals(FillStatus.Retrying, FillStatus.of(online = true, running = false, memory = m.copy(failures = 1)))
        assertEquals(FillStatus.None, FillStatus.of(online = false, running = false, memory = m))
        assertEquals(
            listOf(FillStatus.None, FillStatus.Stopped, FillStatus.Retrying),
            FillStatus.entries.filter { it.needsHand },
        )
    }
}
