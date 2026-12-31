// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.pumpcare

import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.model.pump.PartBy
import app.mauri.sukrara.core.model.pump.PartKind
import app.mauri.sukrara.core.model.pump.PumpPart
import app.mauri.sukrara.core.model.pump.RefillFirst
import app.mauri.sukrara.core.model.pump.SetReminderConfig
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * *Every day until it's changed* on a clock that is moved (#315): a reminder that doesn't come, or comes after the change,
 * is the failure here. The phone is in Madrid; every time below is its clock's. The set lasts 3 days and went in on
 * Monday 12 January at 18:00, so it is due on Thursday 15.
 */
class SetDailyReminderTest {
    private val madrid = ZoneId.of("Europe/Madrid")
    private val clock = FakeClock(at("2026-01-12T18:30"), madrid)
    private var store = InMemoryStateStore(SetCareMemory())
    private val shown = mutableListOf<String>()
    private val cancelled = mutableListOf<SetNotice>()
    private var alarm: Long? = null
    private var settings = SetCareSettings()
    private var set = set("2026-01-12T18:00", 3)

    private val presenter =
        object : SetCarePresenter {
            override fun remind(start: Long, type: String?, pod: Boolean, left: Int, name: String?) {
                shown += "${local(clock.now().epochSecond)} $left"
            }

            override fun askSet() {
                shown += "set?"
            }

            override fun askRefill(refill: Long, first: RefillFirst, choose: Boolean) = Unit

            override fun askClock(apartS: Long) = Unit

            override fun cancel(notice: SetNotice) {
                cancelled += notice
            }
        }
    private val actions =
        object : SetCareActions {
            override suspend fun changed(at: Long?) = true

            override suspend fun turnOff() = Unit

            override suspend fun clockOff() = Unit
        }
    private var notifier = notifier()

    private fun notifier() = SetCareNotifier(store, presenter, { alarm = it }, clock, actions) { settings }

    private fun at(s: String) = LocalDateTime.parse(s).atZone(madrid).toInstant()

    private fun local(t: Long) =
        java.time.Instant
            .ofEpochSecond(t)
            .atZone(clock.zone)
            .toLocalDateTime()
            .toString()

    private fun set(start: String, days: Int) =
        PumpPart(PartKind.Site, SiteLook.Set, "minimed-mio-advance", days, at(start).epochSecond, PartBy.Person)

    private suspend fun told() = notifier.update(SetCareInputs(wearer = true, site = set), settings)

    /** The phone awake until [until]: every alarm rings at its time, and data comes every now and then. */
    private suspend fun awake(until: String) {
        val end = at(until)
        while (true) {
            val next = alarm ?: break
            if (next > end.epochSecond) break
            clock.instant = java.time.Instant.ofEpochSecond(next)
            notifier.check()
            told()
        }
        clock.instant = end
        told()
    }

    /** The phone off until [until], then started: a new process that has only what was saved. */
    private suspend fun offUntil(until: String) {
        clock.instant = at(until)
        alarm = null
        notifier = notifier()
        notifier.check()
        told()
    }

    private fun reminders(vararg r: SensorReminder, daily: Boolean = true) {
        settings = settings.copy(reminders = SetReminderConfig(reminders = r.toList(), daily = daily))
    }

    @Test fun tenDaysLateIsOneADayAtTheSameTime() =
        runTest {
            told()
            awake("2026-01-25T23:59")
            assertEquals((15..25).map { "2026-01-${it}T20:00 ${15 - it}" }, shown)
            assertEquals(at("2026-01-26T20:00").epochSecond, alarm)
        }

    @Test fun severalRemindersOnTheDueDayAreStillOneADayAfterAtTheLastOnesTime() =
        runTest {
            reminders(SensorReminder(1, 9 * 60), SensorReminder(0, 9 * 60), SensorReminder(0, 21 * 60))
            told()
            awake("2026-01-18T12:00")
            assertEquals(
                listOf(
                    "2026-01-14T09:00 1",
                    "2026-01-15T09:00 0",
                    "2026-01-15T21:00 0",
                    "2026-01-16T21:00 -1",
                    "2026-01-17T21:00 -2",
                ),
                shown,
            )
        }

    @Test fun withNoReminderInTheListItComesInTheEvening() =
        runTest {
            reminders()
            told()
            awake("2026-01-17T23:00")
            assertEquals(listOf("2026-01-16T20:00 -1", "2026-01-17T20:00 -2"), shown)
        }

    @Test fun turnedOffOnlyTheListComes() =
        runTest {
            reminders(SensorReminder(0, 20 * 60), daily = false)
            told()
            awake("2026-01-25T23:59")
            assertEquals(listOf("2026-01-15T20:00 0"), shown)
            assertNull(alarm)
        }

    @Test fun itEndsWhenTheChangeIsLogged() =
        runTest {
            told()
            awake("2026-01-18T21:00")
            shown.clear()
            cancelled.clear()
            set = set("2026-01-18T21:00", 3)
            told()
            assertTrue(SetNotice.REMINDER in cancelled)
            assertEquals(at("2026-01-21T20:00").epochSecond, alarm)
            awake("2026-01-20T23:59")
            assertEquals(emptyList<String>(), shown)
        }

    @Test fun aChangeLoggedLateCountsFromWhenItWasMade() =
        runTest {
            told()
            awake("2026-01-18T10:00")
            shown.clear()
            set = set("2026-01-16T19:00", 3) // two days ago: due on Monday 19
            told()
            awake("2026-01-20T23:00")
            assertEquals(listOf("2026-01-19T20:00 0", "2026-01-20T20:00 -1"), shown)
        }

    /** The alarm of a process that died (or never had the service) knows what was logged meanwhile, not only what it saved. */
    @Test fun anAlarmNeverRemindsOfASetThatWasChangedWhileNothingWatched() =
        runTest {
            told()
            awake("2026-01-16T21:00")
            shown.clear()
            set = set("2026-01-16T22:00", 3)
            clock.instant = at("2026-01-17T20:00")
            notifier.check(SetCareInputs(wearer = true, site = set))
            assertEquals(emptyList<String>(), shown)
            assertEquals(at("2026-01-19T20:00").epochSecond, alarm)
        }

    @Test fun anAlarmBeforeTheSetIsReadStillReminds() =
        runTest {
            told()
            clock.instant = at("2026-01-15T20:00")
            notifier.check(SetCareInputs(wearer = true, site = null))
            assertEquals(listOf("2026-01-15T20:00 0"), shown)
        }

    /** The pump's data comes a moment after the app starts: no set, then the same one. Its plan goes on. */
    @Test fun aSetThatIsGoneForAMomentKeepsItsReminders() =
        runTest {
            told()
            clock.instant = at("2026-01-15T20:30") // started again half an hour after the reminder's time
            notifier.update(SetCareInputs(wearer = true, site = null), settings)
            assertNull(alarm)
            told()
            assertEquals(listOf("2026-01-15T20:30 0"), shown)
            told()
            assertEquals(1, shown.size)
        }

    @Test fun aPhoneOffForDaysRemindsOnceWhenItStarts() =
        runTest {
            told()
            offUntil("2026-01-19T09:30")
            assertEquals(listOf("2026-01-19T09:30 -4"), shown)
            awake("2026-01-20T21:00")
            // that was the 19th's: the next is the 20th's, at its own time
            assertEquals(listOf("2026-01-19T09:30 -4", "2026-01-20T20:00 -5"), shown)
        }

    @Test fun startedInTheNightItWaitsForTheMorning() =
        runTest {
            told()
            offUntil("2026-01-19T02:00")
            assertEquals(emptyList<String>(), shown)
            assertEquals(at("2026-01-19T07:00").epochSecond, alarm)
            awake("2026-01-19T07:00")
            assertEquals(listOf("2026-01-19T07:00 -4"), shown)
        }

    @Test fun startedLongAfterItsTimeTheNextOneComesToday() =
        runTest {
            told()
            offUntil("2026-01-19T14:00") // last evening's is 18 h old
            assertEquals(emptyList<String>(), shown)
            awake("2026-01-19T20:00")
            assertEquals(listOf("2026-01-19T20:00 -4"), shown)
        }

    @Test fun aPhoneThatIsOffEveryEveningStillReminds() =
        runTest {
            told()
            for (day in 16..18) {
                offUntil("2026-01-${day}T08:00")
                awake("2026-01-${day}T19:00")
            }
            assertEquals(listOf("2026-01-16T08:00 -1", "2026-01-17T08:00 -2", "2026-01-18T08:00 -3"), shown)
        }

    /** A phone whose battery ran out may start with an old date, then be put right. */
    @Test fun aWrongClockPutRightLosesNothing() =
        runTest {
            told()
            clock.instant = at("2025-06-01T00:00")
            alarm = null
            notifier = notifier()
            notifier.check()
            notifier.update(SetCareInputs(wearer = true, site = null), settings) // the set went in after "now"
            clock.instant = at("2026-01-16T08:00")
            notifier.check(SetCareInputs(wearer = true, site = set))
            assertEquals(listOf("2026-01-16T08:00 -1"), shown)
        }

    @Test fun aClockThatWasAheadDoesntKeepTheNextOnesAway() =
        runTest {
            told()
            clock.instant = at("2026-03-01T20:01") // a month ahead: it reminds there
            notifier.check()
            shown.clear()
            clock.instant = at("2026-01-16T10:00")
            notifier.check()
            told()
            awake("2026-01-17T21:00")
            assertEquals(listOf("2026-01-16T20:00 -1", "2026-01-17T20:00 -2"), shown)
        }

    @Test fun aTimeInsideTheNightRingsAtThatTime() =
        runTest {
            reminders(SensorReminder(0, 23 * 60 + 30))
            told()
            awake("2026-01-17T23:45")
            assertEquals(listOf("2026-01-15T23:30 0", "2026-01-16T23:30 -1", "2026-01-17T23:30 -2"), shown)
        }

    /** After midnight is still that evening's: the due day ends when the night does. */
    @Test fun aTimeAfterMidnightIsTheNightOfThatDay() =
        runTest {
            reminders(SensorReminder(0, 60))
            told()
            awake("2026-01-18T12:00")
            assertEquals(listOf("2026-01-16T01:00 0", "2026-01-17T01:00 -1", "2026-01-18T01:00 -2"), shown)
        }

    /** A sleeping phone gives an app an alarm only every 9 to 15 minutes: that isn't late, so the night doesn't hold it. */
    @Test fun anAlarmHeldBackAFewMinutesInTheNightStillComes() =
        runTest {
            reminders(SensorReminder(0, 23 * 60))
            told()
            clock.instant = at("2026-01-15T23:12")
            notifier.check()
            assertEquals(listOf("2026-01-15T23:12 0"), shown)
        }

    @Test fun theClocksGoForward() =
        runTest {
            clock.instant = at("2026-03-24T18:30")
            set = set("2026-03-24T18:00", 3) // due on Friday 27; the night of Saturday 28 is an hour shorter
            reminders(SensorReminder(0, 2 * 60 + 30))
            told()
            awake("2026-03-31T12:00")
            // 02:30 doesn't exist on the 29th: it comes as the clocks have moved, once
            assertEquals(
                listOf(
                    "2026-03-28T02:30 0",
                    "2026-03-29T03:30 -1",
                    "2026-03-30T02:30 -2",
                    "2026-03-31T02:30 -3",
                ),
                shown,
            )
        }

    @Test fun theClocksGoBack() =
        runTest {
            clock.instant = at("2026-10-20T18:30")
            set = set("2026-10-20T18:00", 3) // due on Friday 23; 02:30 comes twice on Sunday 25
            reminders(SensorReminder(0, 2 * 60 + 30))
            told()
            awake("2026-10-27T12:00")
            assertEquals(
                listOf(
                    "2026-10-24T02:30 0",
                    "2026-10-25T02:30 -1",
                    "2026-10-26T02:30 -2",
                    "2026-10-27T02:30 -3",
                ),
                shown,
            )
            assertEquals(1, shown.count { it.startsWith("2026-10-25") })
        }

    @Test fun aTripWestDoesntRemindTwiceInADay() =
        runTest {
            told()
            awake("2026-01-16T21:00")
            assertEquals(2, shown.size)
            clock.zone = ZoneId.of("America/New_York") // it is 15:00 there, 20:00 comes again
            notifier.check()
            told()
            awake("2026-01-18T12:00") // 06:00 on the 18th in New York
            assertEquals(listOf("2026-01-15T20:00 0", "2026-01-16T20:00 -1", "2026-01-17T20:00 -2"), shown)
        }

    @Test fun aLaterTimeSetAfterTodaysWasShownStartsTomorrow() =
        runTest {
            told()
            awake("2026-01-16T20:05")
            shown.clear()
            reminders(SensorReminder(0, 21 * 60))
            told()
            awake("2026-01-17T22:00")
            assertEquals(listOf("2026-01-17T21:00 -2"), shown)
        }

    @Test fun aSnoozedOneThatMeetsTheNextIsOne() =
        runTest {
            told()
            awake("2026-01-17T19:30")
            shown.clear()
            notifier.snooze()
            awake("2026-01-17T23:00")
            assertEquals(listOf("2026-01-17T20:00 -2"), shown)
        }

    /** The set corrected to a longer one: what is up about the shorter one's days goes. */
    @Test fun aLongerSetTakesTheReminderAway() =
        runTest {
            told()
            awake("2026-01-15T20:30")
            shown.clear()
            cancelled.clear()
            set = set("2026-01-12T18:00", 7)
            told()
            assertTrue(SetNotice.REMINDER in cancelled)
            assertEquals(at("2026-01-19T20:00").epochSecond, alarm)
            assertEquals(emptyList<String>(), shown)
        }

    /** Corrected to a shorter one that is late already: it doesn't remind under her finger, today's comes at its time. */
    @Test fun aShorterSetRemindsAtTheNextTime() =
        runTest {
            set = set("2026-01-12T18:00", 7)
            told()
            awake("2026-01-17T10:00")
            set = set("2026-01-12T18:00", 3)
            told()
            assertEquals(emptyList<String>(), shown)
            awake("2026-01-17T21:00")
            assertEquals(listOf("2026-01-17T20:00 -2"), shown)
        }
}
