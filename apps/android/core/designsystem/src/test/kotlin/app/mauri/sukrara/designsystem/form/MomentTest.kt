// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The moment's rules (#315), the days the clocks change included (Madrid: 28 March and 31 October 2027). */
class MomentTest {
    private val zone = ZoneId.of("Europe/Madrid")
    private val now = Instant.parse("2026-12-16T13:00:30Z") // Wed 16 Dec, 14:00:30 in Madrid
    private val today = LocalDate.of(2026, 12, 16)

    private fun at(
        day: LocalDate,
        h: Int,
        m: Int = 0,
    ) = Moment.At(day, h * 60 + m)

    @Test
    fun nowIsWhateverTimeItIsWhenAsked() {
        assertEquals(now, Moment.Now.instant(now, zone))
        assertEquals(now.plusSeconds(90), Moment.Now.instant(now.plusSeconds(90), zone))
        assertEquals(MomentDay.Now, Moment.Now.dayAt(now, zone))
    }

    @Test
    fun minutesAgoCountFromTheMomentOfSaving() {
        val ago = Moment.Ago(20)
        assertEquals(now.minusSeconds(1200), ago.instant(now, zone))
        assertEquals(now.minusSeconds(1200 - 90), ago.instant(now.plusSeconds(90), zone))
        assertNull(ago.dayAt(now, zone))
        // a clock time from there is what it was then: 14:00:30 less 20 min
        assertEquals(at(today, 13, 40), ago.on(today, now, zone))
        assertEquals(at(today.minusDays(1), 13, 40), ago.on(today.minusDays(1), now, zone))
    }

    @Test
    fun minutesAgoBeforeMidnightNeverMakeTodayLaterThanNow() {
        val after = Instant.parse("2026-12-16T23:10:00Z") // 00:10 of the 17th: 20 min ago is 23:50
        val day = today.plusDays(1)
        assertEquals(at(day, 0, 10), Moment.Ago(20).on(day, after, zone))
        assertEquals(at(today, 23, 50), Moment.Ago(20).on(today, after, zone))
    }

    @Test
    fun aDayAndATimeAreThePhonesClock() {
        assertEquals(Instant.parse("2026-12-15T19:14:00Z"), at(today.minusDays(1), 20, 14).instant(now, zone))
        assertEquals(MomentDay.Yesterday, at(today.minusDays(1), 20, 14).dayAt(now, zone))
        assertEquals(MomentDay.Today, at(today, 9).dayAt(now, zone))
        assertEquals(MomentDay.Other, at(today.minusDays(2), 9).dayAt(now, zone))
    }

    @Test
    fun laterThanNowIsNoTimeAndThePresentMinuteIs() {
        assertNull(at(today, 14, 1).instant(now, zone))
        assertNull(at(today.plusDays(1), 0).instant(now, zone))
        assertEquals(now, at(today, 14).instant(now, zone))
        assertEquals(Instant.parse("2026-12-16T13:00:00Z"), at(today, 14).instant(now.plusSeconds(30), zone))
        // it becomes one once the clock gets there
        assertEquals(Instant.parse("2026-12-16T13:01:00Z"), at(today, 14, 1).instant(now.plusSeconds(30), zone))
    }

    @Test
    fun fromNowAnotherDayStartsAtThePresentTimeAndThenKeepsItsOwn() {
        val yesterday = Moment.Now.on(today.minusDays(1), now, zone)
        assertEquals(at(today.minusDays(1), 14), yesterday)
        assertEquals(at(today.minusDays(5), 20, 14), yesterday.at(20 * 60 + 14).on(today.minusDays(5)))
        // the present time is never later than now
        assertEquals(now, Moment.Now.on(today, now, zone).instant(now, zone))
    }

    @Test
    fun todayIsYesterdayAfterMidnight() {
        val late = at(today, 23, 50)
        val after = Instant.parse("2026-12-16T23:05:00Z") // 00:05 of the 17th
        assertEquals(MomentDay.Yesterday, late.dayAt(after, zone))
        assertEquals(Instant.parse("2026-12-16T22:50:00Z"), late.instant(after, zone))
    }

    @Test
    fun anEntrySavedUntouchedKeepsItsSeconds() {
        val t = Instant.parse("2026-12-14T19:14:33.250Z")
        val entry = Moment.of(t, zone)
        assertEquals(LocalDate.of(2026, 12, 14) to 20 * 60 + 14, entry.day to entry.minute)
        assertEquals(t, entry.instant(now, zone))
        // the same day and time picked again is untouched; another one is a whole minute
        assertEquals(t, entry.on(entry.day).at(entry.minute).instant(now, zone))
        assertEquals(Instant.parse("2026-12-14T19:15:00Z"), entry.at(20 * 60 + 15).instant(now, zone))
        assertEquals(Instant.parse("2026-12-13T19:14:00Z"), entry.on(entry.day.minusDays(1)).instant(now, zone))
    }

    @Test
    fun turnedAwayAndBackAnEntryIsTheSameInstant() {
        val t = Instant.parse("2026-12-14T19:14:33.250Z")
        val state = MomentState(Moment.of(t, zone))
        val own = state.moment as Moment.At
        state.moment = own.at(20 * 60 + 15)
        assertEquals(Instant.parse("2026-12-14T19:15:00Z"), state.instant(now, zone))
        state.moment = (state.moment as Moment.At).at(own.minute)
        assertEquals(t, state.instant(now, zone))
        // over another day, Now and minutes ago too
        state.moment = own.on(today)
        state.moment = Moment.Now
        assertEquals(now, state.instant(now, zone))
        state.moment = Moment.Ago(20)
        state.moment = state.moment.on(own.day, now, zone)
        assertEquals(Instant.parse("2026-12-14T12:40:00Z"), state.instant(now, zone))
        state.moment = (state.moment as Moment.At).at(own.minute)
        assertEquals(t, state.instant(now, zone))
    }

    @Test
    fun anEntryAheadOfThisClockIsNeverLaterThanNowUntouched() {
        val t = now.plusSeconds(100) // the other phone's clock is ahead
        val state = MomentState(Moment.of(t, zone))
        assertEquals(t, state.instant(now, zone))
        // another minute ahead is one
        state.moment = (state.moment as Moment.At).let { it.at(it.minute + 5) }
        assertNull(state.instant(now, zone))
        // the zone changed while it was open: untouched is untouched
        assertEquals(t, Moment.of(t, zone).instant(now, ZoneId.of("Asia/Tokyo")))
    }

    @Test
    fun anEntryStaysOnItsSideOfTheHourThatComesTwice() {
        val first = Instant.parse("2027-10-31T00:30:20Z") // 02:30:20, summer time
        val second = first.plusSeconds(3600) // 02:30:20 again, winter time
        val after = Instant.parse("2027-11-02T12:00:00Z")
        for (t in listOf(first, second)) {
            val state = MomentState(Moment.of(t, zone))
            state.moment = (state.moment as Moment.At).at(2 * 60 + 40)
            assertEquals(t.plusSeconds(580), state.instant(after, zone))
            state.moment = (state.moment as Moment.At).at(2 * 60 + 30)
            assertEquals(t, state.instant(after, zone))
        }
    }

    @Test
    fun theHourThatComesTwiceIsItsLastTimeThatHasBeen() {
        val day = LocalDate.of(2027, 10, 31) // 03:00 → 02:00 at 01:00Z
        val first = Instant.parse("2027-10-31T00:30:00Z") // 02:30, summer time
        val second = Instant.parse("2027-10-31T01:30:00Z") // 02:30 again, winter time
        assertEquals(second, at(day, 2, 30).instant(Instant.parse("2027-10-31T12:00:00Z"), zone))
        // 02:10 the second time: the second 02:30 is later than now, the first one isn't
        assertEquals(first, at(day, 2, 30).instant(Instant.parse("2027-10-31T01:10:00Z"), zone))
        // 02:10 the first time: both are later
        assertNull(at(day, 2, 30).instant(Instant.parse("2027-10-31T00:10:00Z"), zone))
        // an entry of the first one keeps it
        assertEquals(first, Moment.of(first, zone).instant(Instant.parse("2027-10-31T12:00:00Z"), zone))
        // and the day, 25 h long, is the same clock time the day before
        assertEquals(Instant.parse("2027-10-30T12:00:00Z"), at(day, 14).on(day.minusDays(1)).instant(second.plusSeconds(86_400), zone))
    }

    @Test
    fun aTimeTheClocksSkipIsTheMomentTheyChanged() {
        val day = LocalDate.of(2027, 3, 28) // 02:00 → 03:00 at 01:00Z
        val change = Instant.parse("2027-03-28T01:00:00Z")
        assertEquals(change, at(day, 2, 30).instant(Instant.parse("2027-03-28T01:05:00Z"), zone))
        assertNull(at(day, 2, 30).instant(Instant.parse("2027-03-28T00:59:00Z"), zone))
        assertEquals(change, at(day, 3).instant(Instant.parse("2027-03-28T12:00:00Z"), zone))
    }

    @Test
    fun aMinuteIsOneOfTheDay() {
        assertThrows(IllegalArgumentException::class.java) { Moment.At(today, Moment.MINUTES) }
        assertThrows(IllegalArgumentException::class.java) { Moment.At(today, -1) }
    }
}
