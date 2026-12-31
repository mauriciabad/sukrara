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
import app.mauri.sukrara.core.model.pump.SetReminderPlan
import app.mauri.sukrara.core.model.pump.SiteLook
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** The set's reminders and the reservoir prompt on virtual time (UTC, the day starting at 07:00). */
class SetCareNotifierTest {
    private val clock = FakeClock(Instant.parse("2026-01-15T12:00:00Z"))
    private val store = InMemoryStateStore(SetCareMemory())
    private val shown = mutableListOf<String>()
    private val cancelled = mutableListOf<SetNotice>()
    private val logged = mutableListOf<Long?>()
    private var offs = 0
    private var alarm: Long? = null
    private var settings = SetCareSettings()

    private val presenter =
        object : SetCarePresenter {
            override fun remind(start: Long, type: String?, pod: Boolean, left: Int, name: String?) {
                shown += "remind:$left"
            }

            override fun askSet() {
                shown += "set?"
            }

            override fun askRefill(refill: Long, first: RefillFirst, choose: Boolean) {
                shown += "refill:${first.id}"
            }

            override fun detected(at: Long) {
                shown += "logged:$at"
            }

            override fun askClock(apartS: Long) {
                shown += "clock:${apartS / 60}"
            }

            override fun cancel(notice: SetNotice) {
                cancelled += notice
            }
        }
    private val actions =
        object : SetCareActions {
            override suspend fun changed(at: Long?): Boolean {
                logged += at
                return true
            }

            override suspend fun turnOff() {
                offs++
                settings = settings.copy(reminders = settings.reminders.copy(on = false))
            }

            override suspend fun clockOff() {
                settings = settings.copy(clockPrompt = false)
            }
        }
    private val notifier = SetCareNotifier(store, presenter, { alarm = it }, clock, actions) { settings }

    /** A 3-day set from Jan 12 18:00: due Jan 15 (its day 0 is Jan 12). */
    private val start = Instant.parse("2026-01-12T18:00:00Z").epochSecond
    private val set3 = PumpPart(PartKind.Site, SiteLook.Set, "minimed-mio-advance", 3, start, PartBy.Person)

    private fun t(s: String) = Instant.parse(s).epochSecond

    private suspend fun hub(
        site: PumpPart? = set3,
        refill: Long? = null,
        units: Double? = null,
        unitsT: Long? = null,
        wearer: Boolean = true,
        pumpClock: PumpClockNow? = null,
    ) = notifier.update(SetCareInputs(wearer, site, refill, units, unitsT, pumpClock), settings)

    /** The pump's clock on UTC[+hours] as CareLink placed it just now. */
    private fun pumpOn(hours: Int) = PumpClockNow(hours * 3600L, clock.now().epochSecond)

    /** The phone moves to UTC[+hours] (a trip). */
    private fun phoneOn(hours: Int) {
        clock.zone = ZoneOffset.ofHours(hours)
    }

    private suspend fun wake() {
        clock.instant = Instant.ofEpochSecond(requireNotNull(alarm))
        notifier.check()
    }

    /** After an update the pump comes a moment after the start: the set marked gone meanwhile still says it can't be reminded. */
    @Test fun aSetWithNoDaysSaysSoWhenThePumpCameLate() =
        runTest {
            hub()
            hub(null)
            assertEquals(emptyList<String>(), shown)
            val unknown = set3.copy(type = null, lifeDays = null)
            repeat(2) { hub(unknown) }
            hub(null)
            hub(unknown)
            assertEquals("once", listOf("set?"), shown)
            // a set with its days, and then one without again: that is news
            hub()
            hub(unknown)
            assertEquals(listOf("set?", "set?"), shown)
        }

    /** A set with no days ends the reminders she counted on: it says so once, until a set with days is known again. */
    @Test fun aSetWithNoDaysSaysSoOnce() =
        runTest {
            hub()
            val unknown = set3.copy(type = null, lifeDays = null)
            hub(unknown)
            assertEquals(listOf("set?"), shown)
            assertEquals(null, alarm)
            hub(unknown.copy(start = start + 86_400))
            hub(null) // the pump's data only late: nothing to say
            assertEquals(listOf("set?"), shown)
            cancelled.clear()
            hub()
            assertEquals(true, SetNotice.NO_DAYS in cancelled)
            assertEquals(t("2026-01-15T20:00:00Z"), alarm)
        }

    /** She never counted on them (no set added, or the switch off): nothing to say. */
    @Test fun noDaysFromTheStartOrWithTheSwitchOffSaysNothing() =
        runTest {
            hub(set3.copy(type = null, lifeDays = null))
            settings = settings.copy(reminders = settings.reminders.copy(on = false))
            hub()
            hub(set3.copy(type = null, lifeDays = null))
            assertEquals(emptyList<String>(), shown)
        }

    /** *Days it lasts* changed while it is worn: the evening moves with it, and one that has passed never rings late. */
    @Test fun herOwnDaysMoveTheReminder() =
        runTest {
            hub()
            hub(set3.copy(lifeDays = 5))
            assertEquals(t("2026-01-17T20:00:00Z"), alarm)
            clock.instant = Instant.parse("2026-01-16T21:00:00Z")
            hub(set3.copy(lifeDays = 2))
            assertEquals(emptyList<String>(), shown)
            assertEquals(t("2026-01-17T20:00:00Z"), alarm)
        }

    @Test fun theDueEveningAt20AndEveryEveningAfter() =
        runTest {
            hub()
            assertEquals(t("2026-01-15T20:00:00Z"), alarm)
            wake()
            assertEquals(listOf("remind:0"), shown)
            hub() // new data shows nothing again
            assertEquals(listOf("remind:0"), shown)
            assertEquals(t("2026-01-16T20:00:00Z"), alarm)
            wake()
            assertEquals(listOf("remind:0", "remind:-1"), shown)
            assertEquals(t("2026-01-17T20:00:00Z"), alarm)
        }

    @Test fun changedNowLogsAndTheNewSetTakesTheReminderAway() =
        runTest {
            hub()
            wake()
            notifier.changedNow()
            assertEquals(listOf<Long?>(null), logged)
            assertTrue(SetNotice.REMINDER in cancelled)
            // the entry comes back as the new set: its reminders plan from it, nothing old fires
            hub(set3.copy(start = clock.now().epochSecond))
            assertEquals(t("2026-01-18T20:00:00Z"), alarm)
        }

    @Test fun snoozeBringsItBackInAnHourOrAtTheNightsEnd() =
        runTest {
            hub()
            wake()
            notifier.snooze()
            assertEquals(t("2026-01-15T21:00:00Z"), alarm)
            wake()
            assertEquals(listOf("remind:0", "remind:0"), shown)
            clock.instant = Instant.parse("2026-01-15T21:30:00Z")
            notifier.snooze() // 22:30 is in the night (22:00–07:00): the morning
            assertEquals(t("2026-01-16T07:00:00Z"), alarm)
        }

    @Test fun turnOffStopsTheRemindersUntilTheSwitchIsBack() =
        runTest {
            hub()
            wake()
            notifier.turnOff()
            assertEquals(1, offs)
            assertTrue(SetNotice.REMINDER in cancelled)
            hub()
            assertNull(alarm)
            settings = settings.copy(reminders = settings.reminders.copy(on = true))
            hub()
            assertEquals(t("2026-01-16T20:00:00Z"), alarm)
        }

    /** The new-time-zone prompt (docs/54 L3): once per mismatch, silent, gone when the clocks match again. */
    @Test fun aTripAsksOnceToSetThePumpsClockAndItGoesWhenTheyMatch() =
        runTest {
            hub(pumpClock = pumpOn(0))
            assertEquals(emptyList<String>(), shown.filter { it.startsWith("clock") })
            phoneOn(6) // she landed: the phone took the new zone, the pump kept home time (6 h behind)
            hub(pumpClock = pumpOn(0))
            assertEquals(listOf("clock:360"), shown.filter { it.startsWith("clock") })
            assertEquals(360 * 60L, store.data.first().clockOff)
            hub(pumpClock = pumpOn(0)) // CareLink says the same again: nothing new
            assertEquals(1, shown.count { it.startsWith("clock") })
            hub(pumpClock = pumpOn(6)) // she set the pump
            assertTrue(SetNotice.CLOCK in cancelled)
            assertNull(store.data.first().clockOff)
            phoneOn(0) // home again, the pump still on the trip's time: asks again, 6 h ahead
            hub(pumpClock = pumpOn(6))
            assertEquals(listOf("clock:360", "clock:-360"), shown.filter { it.startsWith("clock") })
        }

    @Test fun aSwipeKeepsThatMismatchQuietButTheStateStaysOnThePumpPage() =
        runTest {
            phoneOn(1)
            hub(pumpClock = pumpOn(0))
            notifier.clockSeen()
            hub(pumpClock = pumpOn(0))
            assertEquals(listOf("clock:60"), shown.filter { it.startsWith("clock") })
            assertEquals(3600L, store.data.first().clockOff)
            // CareLink away for a while, then back with the same clocks: the swipe still holds, the line is back
            hub(pumpClock = null)
            assertNull(store.data.first().clockOff)
            hub(pumpClock = pumpOn(0))
            assertEquals(3600L, store.data.first().clockOff)
            assertEquals(1, shown.count { it.startsWith("clock") })
            // a daylight-saving change on top: another mismatch asks
            phoneOn(2)
            hub(pumpClock = pumpOn(0))
            assertEquals(listOf("clock:60", "clock:120"), shown.filter { it.startsWith("clock") })
        }

    @Test fun turnOffTakesItAwayUntilTheSwitchIsBack() =
        runTest {
            phoneOn(-5)
            hub(pumpClock = pumpOn(1))
            notifier.clockOff()
            assertTrue(SetNotice.CLOCK in cancelled)
            hub(pumpClock = pumpOn(1))
            assertEquals(1, shown.count { it.startsWith("clock") })
            settings = settings.copy(clockPrompt = true)
            hub(pumpClock = pumpOn(1))
            assertEquals(listOf("clock:-360", "clock:-360"), shown.filter { it.startsWith("clock") })
        }

    @Test fun drift30MinAwayAndAnOldOrMissingClockNeverAsk() =
        runTest {
            phoneOn(0)
            hub(pumpClock = PumpClockNow(29 * 60L, clock.now().epochSecond))
            hub(pumpClock = PumpClockNow(3 * 3600L, clock.now().epochSecond - 2 * 3600)) // 2 h old: can't tell now
            hub(pumpClock = null)
            assertEquals(emptyList<String>(), shown.filter { it.startsWith("clock") })
            hub(pumpClock = PumpClockNow(-30 * 60L, clock.now().epochSecond)) // 30 min: a zone (India, Newfoundland)
            assertEquals(listOf("clock:30"), shown.filter { it.startsWith("clock") })
            // CareLink gone (no clock): it goes, the page's line too
            hub(pumpClock = null)
            assertTrue(SetNotice.CLOCK in cancelled)
            assertNull(store.data.first().clockOff)
        }

    @Test fun aSlotThatPassedBeforeThePlannerKnewItNeverFires() =
        runTest {
            clock.instant = Instant.parse("2026-01-15T20:30:00Z")
            hub()
            assertEquals(emptyList<String>(), shown)
            assertEquals(t("2026-01-16T20:00:00Z"), alarm)
        }

    @Test fun aMissedReminderShowsLateButNeverInTheNight() =
        runTest {
            hub()
            clock.instant = Instant.parse("2026-01-15T23:00:00Z") // the phone was off at 20:00
            notifier.check()
            assertEquals(emptyList<String>(), shown)
            assertEquals(t("2026-01-16T07:00:00Z"), alarm)
            wake()
            assertEquals(listOf("remind:-1"), shown)
        }

    @Test fun theSameChangeToldAgainKeepsTheReminders() =
        runTest {
            hub()
            hub(set3.copy(start = start - 3600)) // the pump's time for her tap: an hour earlier
            assertEquals(t("2026-01-15T20:00:00Z"), alarm)
            assertEquals(emptyList<SetNotice>(), cancelled)
        }

    @Test fun editedRemindersAndAFollower() =
        runTest {
            settings = settings.copy(reminders = SetReminderConfig(reminders = listOf(SensorReminder(1, 9 * 60)), daily = false))
            hub()
            assertEquals(null, alarm) // the day before at 09:00 (Jan 14) already passed
            hub(wearer = false)
            assertEquals(SetCareMemory(), store.data.first())
        }

    @Test fun theReservoirPromptAsksOncePerRefill() =
        runTest {
            val refill = clock.now().epochSecond - 600
            hub(refill = refill)
            assertEquals(listOf("refill:site"), shown) // a 3-day set: *Yes, now* first
            hub(refill = refill)
            hub(refill = refill + 60) // the source restating it
            assertEquals(1, shown.size)
            assertEquals(refill, notifier.pendingRefill.first())
            notifier.answerRefill(setToo = true)
            assertEquals(listOf<Long?>(refill), logged)
            assertNull(notifier.pendingRefill.first())
            assertTrue(SetNotice.REFILL in cancelled)
        }

    @Test fun aLateReportHonoursNoAndAnOldNotificationCannotLogAgain() =
        runTest {
            val refill = clock.now().epochSecond - 600
            hub(refill = refill)
            notifier.answerRefill(setToo = false)
            clock.instant = clock.instant.plusSeconds(25 * 3600)
            assertEquals(false, notifier.needsReport(refill))
            notifier.detected(refill, refill + 90) { error("already answered") }
            assertEquals(start, store.data.first().siteStart)
            val next = clock.now().epochSecond
            hub(refill = next)
            notifier.answerRefill(setToo = false, expected = refill)
            assertEquals(next, notifier.pendingRefill.first())
            notifier.detected(next, next) { false }
            assertEquals(next, notifier.pendingRefill.first())
            notifier.detected(next, next) { true }
            notifier.answerRefill(setToo = true)
            notifier.detected(next, next) { error("already saved") }
            assertTrue(logged.isEmpty())
            assertNull(notifier.pendingRefill.first())
            assertEquals("logged:$next", shown.last())
        }

    @Test fun onlyInsulinKeepsTheSetsClock() =
        runTest {
            val refill = clock.now().epochSecond - 600
            hub(refill = refill)
            notifier.answerRefill(setToo = false)
            assertEquals(emptyList<Long?>(), logged)
            assertEquals(start, store.data.first().siteStart)
            assertNull(notifier.pendingRefill.first())
        }

    @Test fun anExtendedSetWithDaysLeftAsksOnlyTheReservoirFirst() =
        runTest {
            val ext = PumpPart(PartKind.Site, SiteLook.Set, "minimed-extended", 7, start, PartBy.Person)
            hub(ext, refill = clock.now().epochSecond - 600)
            assertEquals(listOf("refill:reservoir"), shown)
        }

    @Test fun aSetChangedWithTheRefillAsksNothing() =
        runTest {
            val now = clock.now().epochSecond
            hub(set3.copy(start = now - 300), refill = now - 600)
            assertEquals(emptyList<String>(), shown)
        }

    @Test fun unitsJumpingAreARefill() =
        runTest {
            val now = clock.now().epochSecond
            hub(units = 12.0, unitsT = now - 3600)
            hub(units = 290.0, unitsT = now - 60)
            assertEquals(listOf("refill:site"), shown)
            assertEquals(now - 60, store.data.first().jump)
        }

    @Test fun theSlotsFollowTheDaysStart() {
        // a set put in at 00:47 counts as the evening before (day 0 = Jan 11): due Jan 14 at 20:00
        val slots =
            SetReminderPlan.slots(t("2026-01-12T00:47:00Z"), 3, SetReminderConfig(), 7 * 60, ZoneOffset.UTC, t("2026-01-12T12:00:00Z"))
        assertEquals(listOf(t("2026-01-14T20:00:00Z"), t("2026-01-15T20:00:00Z")), slots)
    }
}
