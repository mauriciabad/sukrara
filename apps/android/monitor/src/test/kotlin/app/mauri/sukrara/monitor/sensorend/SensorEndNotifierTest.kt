// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.sensorend

import app.mauri.sukrara.core.model.HiddenCountdowns
import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorState
import app.mauri.sukrara.core.model.storage.StateStore
import app.mauri.sukrara.core.testing.FakeClock
import app.mauri.sukrara.core.testing.InMemoryStateStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

/** The notifier on virtual time: what shows when, driven by the hub, the alarm, unlocks and swipes. */
class SensorEndNotifierTest {
    private val clock = FakeClock(Instant.parse("2026-01-15T12:00:00Z"))
    private val store = InMemoryStateStore(SensorEndMemory())
    private val shown = mutableListOf<String>()
    private val cancelled = mutableListOf<SensorNotice>()

    /** The two alarms: the event (exact) and the progress tick. */
    private var alarm: Pair<Long?, Long?>? = null
    private var settings = SensorEndSettings(SensorEndConfig(), countdownHours = 8, chip = true)

    private val presenter =
        object : SensorEndPresenter {
            override fun remind(end: Long, now: Long, text: ReminderText) {
                shown += "remind:$text"
            }

            override fun countdown(end: Long, hours: Int, now: Long, promote: Boolean) {
                shown += "countdown:promote=$promote"
            }

            override fun pastEnd(end: Long, now: Long, promote: Boolean) {
                shown += "past-end:promote=$promote"
            }

            override fun warmup(start: Long, warmupEnd: Long, now: Long, waiting: Boolean) {
                shown += if (waiting) "almost-ready" else "warmup"
            }

            override fun ready() {
                shown += "ready"
            }

            override fun ended() {
                shown += "ended"
            }

            override fun cancel(notice: SensorNotice) {
                cancelled += notice
            }
        }
    private val notifier = SensorEndNotifier(store, presenter, { event, tick -> alarm = event to tick }, clock) { settings }

    private val end = Instant.parse("2026-01-17T14:30:00Z")

    private suspend fun hub(
        sensor: SensorState = SensorState.Active(end),
        latest: Instant? = clock.now(),
        wearer: Boolean = true,
    ) = notifier.update(wearer, sensor, latest?.epochSecond, settings)

    /** Wakes at the first planned alarm, as AlarmManager would. */
    private suspend fun wake() {
        clock.instant = Instant.ofEpochSecond(requireNotNull(listOfNotNull(alarm?.first, alarm?.second).minOrNull()))
        notifier.check()
    }

    /** #361: *Sensor ended* is saved as said before it shows; a check whose time is over in between shows it all the same. */
    @Test fun whatIsSavedAsSaidIsSaidWhenTheTimeIsOver() =
        runTest {
            hub()
            val slow =
                object : StateStore<SensorEndMemory> by store {
                    override suspend fun update(transform: (SensorEndMemory) -> SensorEndMemory) {
                        store.update(transform)
                        delay(1_000)
                    }
                }
            val receiver = SensorEndNotifier(slow, presenter, { event, tick -> alarm = event to tick }, clock) { settings }
            clock.instant = end
            assertNull(withTimeoutOrNull(100) { receiver.check() })
            assertEquals(listOf("ended"), shown.filter { it == "ended" })
        }

    /** Past the end the clock goes back 3 h, and the end with it (#358): the last reading's time and the wait must follow. */
    @Test fun aClockSetBackPastTheEndPutsEndedOffByNothing() =
        runTest {
            val moved = end - Duration.ofHours(3)
            for (reads in listOf(true, false)) {
                store.update { SensorEndMemory() }
                shown.clear()
                clock.instant = end + Duration.ofMinutes(10)
                hub(SensorState.PastEnd(end, id = "s"))
                clock.instant = moved + Duration.ofMinutes(11)
                if (reads) {
                    hub(SensorState.PastEnd(moved, id = "s"))
                } else {
                    notifier.update(true, SensorState.PastEnd(moved, id = "s"), (moved - Duration.ofHours(1)).epochSecond, settings)
                }
                assertEquals("reads $reads", (moved + Duration.ofMinutes(26)).epochSecond + 1, alarm?.first)
                clock.instant = moved + Duration.ofMinutes(27)
                notifier.check()
                assertEquals("reads $reads", 1, shown.count { it == "ended" })
            }
        }

    /** The Dexcom app's word that the last number still shows (alerts SPEC §10): only a time that puts the notice off, saved with the rest. */
    private suspend fun shows(
        minutes: Long,
        sensor: SensorState = SensorState.PastEnd(end),
        latest: Instant = end,
    ) = notifier.update(true, sensor, latest.epochSecond, settings, (clock.now() + Duration.ofMinutes(minutes)).epochSecond)

    @Test fun aNumberStillShownPutsEndedOffAndItsEndIsTheAlarm() =
        runTest {
            clock.instant = end + Duration.ofMinutes(20)
            shows(12)
            assertEquals((end + Duration.ofMinutes(32)).epochSecond, alarm?.first)
            assertFalse("ended" in shown)
            wake()
            assertEquals(1, shown.count { it == "ended" })
        }

    @Test fun theWordNeverTakesEndedDownNorRingsItAnew() =
        runTest {
            hub(SensorState.PastEnd(end), latest = end)
            clock.instant = end + Duration.ofMinutes(16)
            notifier.check()
            assertEquals(1, shown.count { it == "ended" })
            cancelled.clear()
            shown.clear()
            for (m in 17..60L step 5) {
                clock.instant = end + Duration.ofMinutes(m)
                shows(12)
                notifier.check()
            }
            assertEquals(emptyList<String>(), shown.filter { it == "ended" || it.startsWith("past-end") })
            assertFalse(SensorNotice.ENDED in cancelled)
        }

    /** The clock goes back 3 h: the word lasts for its 12 min from there, never until the clock has caught up. */
    @Test fun aClockSetBackLeavesTheWordItsTwelveMinutes() =
        runTest {
            clock.instant = end + Duration.ofHours(4)
            hub(SensorState.PastEnd(end), latest = clock.now())
            clock.instant = end + Duration.ofHours(4) + Duration.ofMinutes(20)
            shows(12, latest = end + Duration.ofHours(4))
            clock.instant = end + Duration.ofMinutes(80)
            notifier.check()
            assertTrue(alarm!!.first!! <= (clock.now() + Duration.ofMinutes(16)).epochSecond)
            assertFalse("ended" in shown)
        }

    @Test fun anotherSensorForgetsTheWord() =
        runTest {
            clock.instant = end + Duration.ofMinutes(20)
            shows(12, SensorState.PastEnd(end, id = "a"))
            hub(SensorState.Active(end + Duration.ofDays(10), id = "b"))
            assertEquals(0L, store.data.first().shownUntil)
        }

    /** An online source's readings and end keep the service's times: a clock put back for a while must not ring the told stop again. */
    @Test fun aClockSetBackForAWhileRingsAToldStopOnce() =
        runTest {
            clock.instant = end
            hub(SensorState.PastEnd(end, id = "s"))
            clock.instant = end + Duration.ofMinutes(16)
            notifier.check()
            hub(SensorState.Ended, latest = end)
            assertEquals(1, shown.count { it == "ended" })
            // the receiver's check, then the source's next word with the same last reading
            clock.instant = end - Duration.ofMinutes(60)
            notifier.check()
            hub(SensorState.Active(end, id = "s"), latest = end)
            // put right again
            clock.instant = end + Duration.ofMinutes(45)
            hub(SensorState.Ended, latest = end)
            assertEquals(1, shown.count { it == "ended" })
        }

    /** *Sensor ended* repeats from when it last showed, also when the clock has gone back behind that since. */
    @Test fun aClockSetBackAfterItRangPutsTheRepeatOffByNothing() =
        runTest {
            settings = settings.copy(config = SensorEndConfig(endedRepeatHours = 2, nightStart = 0, nightEnd = 0))
            clock.instant = end + Duration.ofMinutes(10)
            hub(SensorState.PastEnd(end, id = "s"))
            clock.instant = end + Duration.ofMinutes(26)
            notifier.check()
            assertEquals(1, shown.count { it == "ended" })
            val moved = end - Duration.ofHours(3)
            clock.instant = moved + Duration.ofMinutes(30)
            hub(SensorState.PastEnd(moved, id = "s"), latest = moved + Duration.ofMinutes(10))
            clock.instant = moved + Duration.ofMinutes(151)
            notifier.check()
            assertEquals(2, shown.count { it == "ended" })
        }

    /** The wait after a start, asked for just before the clock went back, isn't hours long either. */
    @Test fun aWaitFromBeforeTheClockWasSetBackIsNoLonger() =
        runTest {
            clock.instant = end + Duration.ofMinutes(30)
            val start = clock.instant
            notifier.update(
                true,
                SensorState.PastEnd(end, id = "s", sourceStart = start),
                (end - Duration.ofHours(1)).epochSecond,
                settings,
            )
            val moved = end - Duration.ofHours(3)
            clock.instant = moved + Duration.ofMinutes(31)
            notifier.update(true, SensorState.PastEnd(moved, id = "s"), (moved - Duration.ofHours(1)).epochSecond, settings)
            clock.instant = moved + Duration.ofMinutes(47)
            notifier.check()
            assertTrue("ended" in shown)
        }

    @Test fun remindersThenCountdownThenEndedOnce() =
        runTest {
            hub()
            assertEquals(Instant.parse("2026-01-16T09:00:00Z").epochSecond, alarm?.first)
            wake()
            assertEquals(listOf("remind:ENDS"), shown)
            hub() // a reading's update shows nothing again
            assertEquals(listOf("remind:ENDS"), shown)
            wake() // 06:30 on the end day: the countdown window opens
            assertTrue(shown.last().startsWith("countdown"))
            clock.instant = end
            notifier.check()
            assertEquals("ended", shown.last())
            notifier.check()
            assertEquals(1, shown.count { it == "ended" })
        }

    /**
     * #343, the owner's Libre 3 Plus: it sends for 12 min after its end. The countdown goes on without a timer, and *Sensor
     * ended* comes when the readings stop: at once when the sensor says so.
     */
    @Test fun aSensorThatStillSendsAtItsEndHasNotEnded() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            clock.instant = end
            hub(SensorState.PastEnd(end))
            assertEquals("past-end:promote=false", shown.last())
            repeat(12) {
                clock.advance(Duration.ofMinutes(1))
                hub(SensorState.PastEnd(end))
            }
            assertFalse("ended" in shown)
            assertEquals("the alarm for the readings' stop", clock.now().epochSecond + 901, alarm?.first)
            clock.advance(Duration.ofSeconds(20))
            hub(SensorState.Ended, latest = clock.now().minusSeconds(20))
            assertEquals("ended", shown.last())
            assertTrue(SensorNotice.COUNTDOWN in cancelled)
            notifier.check()
            assertEquals(1, shown.count { it == "ended" })
            assertEquals("its repeat counts from there", clock.now().plus(Duration.ofHours(2)).epochSecond, alarm?.first)
        }

    /** A source that never says it: 15 min after the last reading, by the alarm alone (the phone asleep). */
    @Test fun readingsThatStopPastTheEndSayEndedByTheAlarm() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            clock.instant = end.plus(Duration.ofHours(20)) // a Dexcom's extra hours, a wrong length: past 12 h too
            hub(SensorState.PastEnd(end))
            assertFalse("ended" in shown)
            clock.instant = end.plus(Duration.ofHours(20)).plusSeconds(900)
            notifier.check()
            assertFalse("a reading 15 min old still counts", "ended" in shown)
            wake()
            assertEquals(end.plus(Duration.ofHours(20)).plusSeconds(901), clock.now())
            assertEquals("ended", shown.last())
        }

    /** They come back: *Sensor ended* goes, and it says it again when they stop again (no data is quiet by then). */
    @Test fun readingsBackAfterEndedTakeItBackAndItComesAgain() =
        runTest {
            clock.instant = end.plusSeconds(60)
            hub(SensorState.PastEnd(end))
            clock.advance(Duration.ofMinutes(16))
            hub(SensorState.Ended, latest = end.plusSeconds(60))
            assertEquals("ended", shown.last())
            cancelled.clear()
            clock.advance(Duration.ofMinutes(5))
            hub(SensorState.BluetoothOff, latest = end.plusSeconds(60))
            assertFalse("no new reading: it stays", SensorNotice.ENDED in cancelled)
            hub(SensorState.PastEnd(end))
            assertTrue(SensorNotice.ENDED in cancelled)
            assertTrue(shown.last().startsWith("past-end"))
            clock.advance(Duration.ofSeconds(901))
            notifier.check()
            assertEquals(2, shown.count { it == "ended" })
        }

    /** The phone was off at the end: 15 min for the readings to come back, then *Sensor ended*; days later nothing. */
    @Test fun aPhoneThatWasOffAtTheEndWaitsForTheReadingsFirst() =
        runTest {
            clock.instant = end - Duration.ofHours(1)
            hub()
            clock.instant = end.plus(Duration.ofHours(3))
            val on = restarted()
            shown.clear()
            on.check()
            on.update(true, SensorState.PastEnd(end, sourceStart = clock.now()), (end - Duration.ofHours(1)).epochSecond, settings)
            assertFalse("ended" in shown)
            assertEquals(clock.now().epochSecond + 901, alarm?.first)
            clock.advance(Duration.ofSeconds(901))
            on.check()
            assertEquals("ended", shown.last())
        }

    /**
     * Android ends the app again and again and something starts it every few minutes (at night, the health check's 15 min
     * too): *Sensor ended* comes 15 min after the first start all the same, no data being silent by then.
     */
    @Test fun startsAFewMinutesApartNeverPutEndedOff() =
        runTest {
            val last = end + Duration.ofMinutes(1)
            for ((every, late) in listOf(600L to 0L, 900L to 0L, 905L to 60L)) {
                store.update { SensorEndMemory() }
                clock.instant = last
                hub(SensorState.PastEnd(end))
                shown.clear()
                // stopped with its alarms, until an hour later
                alarm = null
                val first = last.plusSeconds(3600)
                var on = notifier
                var said: Instant? = null
                for (t in 0L..3600L) {
                    clock.instant = first.plusSeconds(t)
                    // its alarm, which Android may bring [late]
                    if (alarm?.first.let { it != null && it + late <= clock.now().epochSecond }) on.check()
                    if (t % every == 0L) {
                        on = restarted()
                        on.update(true, SensorState.PastEnd(end, sourceStart = clock.now()), last.epochSecond, settings)
                    }
                    if ("ended" in shown) {
                        said = clock.now()
                        break
                    }
                }
                assertEquals("a start every $every s", first.plusSeconds(if (late > 0) every else 901), said)
            }
        }

    /** The last stored reading, still fresh at the first starts, moves nothing either. */
    @Test fun aStoredReadingNeverMovesTheWait() =
        runTest {
            clock.instant = end.plusSeconds(60)
            hub(SensorState.PastEnd(end))
            val last = clock.now()
            clock.advance(Duration.ofMinutes(2))
            val first = clock.now()
            repeat(2) {
                hub(SensorState.PastEnd(end, sourceStart = clock.now()), latest = last)
                clock.advance(Duration.ofMinutes(7))
            }
            hub(SensorState.PastEnd(end, sourceStart = clock.now()), latest = last)
            assertEquals(first.epochSecond + 901, alarm?.first)
        }

    @Test fun aPhoneThatWasOffAtTheEndFindsItStillSending() =
        runTest {
            clock.instant = end - Duration.ofHours(1)
            hub()
            clock.instant = end.plus(Duration.ofHours(3))
            val on = restarted()
            shown.clear()
            val last = (end - Duration.ofHours(1)).epochSecond
            on.update(true, SensorState.PastEnd(end, sourceStart = clock.now()), last, settings) // nothing read yet
            clock.advance(Duration.ofMinutes(2))
            on.update(true, SensorState.PastEnd(end), clock.now().epochSecond, settings)
            clock.advance(Duration.ofMinutes(13))
            on.check()
            assertEquals(setOf("past-end:promote=false"), shown.toSet())
        }

    /**
     * The same process (the service restarted, another source and back): the source has no reading yet, which is no news of the
     * sensor. *Sensor ended* waits, and so does its repeat; the source's own word doesn't.
     */
    @Test fun aSourceThatHasJustStartedNeverSaysEnded() =
        runTest {
            clock.instant = end.plusSeconds(60)
            hub(SensorState.PastEnd(end))
            notifier.gone()
            clock.advance(Duration.ofMinutes(40))
            shown.clear()
            val last = end.plusSeconds(60)
            hub(SensorState.PastEnd(end, sourceStart = clock.now()), latest = last)
            clock.advance(Duration.ofMinutes(5))
            notifier.check()
            assertFalse("$shown", "ended" in shown)
            hub(SensorState.PastEnd(end))
            assertTrue(shown.last().startsWith("past-end"))

            // back again after its readings had stopped and *Sensor ended* had come: the repeat, due by now, waits too
            clock.advance(Duration.ofMinutes(16))
            hub(SensorState.Ended, latest = end.plusSeconds(60 + 45 * 60))
            assertEquals(1, shown.count { it == "ended" })
            notifier.gone()
            clock.advance(Duration.ofHours(3))
            hub(SensorState.PastEnd(end, sourceStart = clock.now()), latest = null)
            assertEquals(1, shown.count { it == "ended" })
            assertEquals(clock.now().epochSecond + 901, alarm?.first)
            hub(SensorState.Ended, latest = null) // the source says so itself
            assertEquals(2, shown.count { it == "ended" })
        }

    /** A source chosen when its sensor is already past its end: it still sends, so it hasn't ended. */
    @Test fun aSensorMetPastItsEndHasNotEndedWhileItSends() =
        runTest {
            clock.instant = end.plus(Duration.ofHours(1))
            hub(SensorState.PastEnd(end))
            assertEquals(listOf("past-end:promote=false"), shown)
        }

    /** Swiped past the end: gone for this sensor; swiped before it: nothing past it either. *Show countdown* brings it back. */
    @Test fun aSwipePastTheEndKeepsItAway() =
        runTest {
            clock.instant = end.plusSeconds(60)
            hub(SensorState.PastEnd(end))
            notifier.dismissed(warmup = false, pastEnd = true)
            assertTrue(store.data.first().countdownDismissed)
            shown.clear()
            hub(SensorState.PastEnd(end))
            assertTrue(shown.isEmpty())
            notifier.showAgain()
            assertTrue(shown.last().startsWith("past-end"))
        }

    /** The countdown's own timeout at the end, heard late: what comes after it is there. */
    @Test fun theCountdownsTimeoutLeavesThePastEndShowing() =
        runTest {
            clock.instant = end
            hub(SensorState.PastEnd(end))
            notifier.dismissed(warmup = false)
            assertTrue(shown.last().startsWith("past-end"))
        }

    /** A wrong length corrected (14 → 15 days) while it sends: the countdown is back. A new sensor: nothing of the old one. */
    @Test fun aLaterEndOrANewSensorLeavesTheState() =
        runTest {
            clock.instant = end.plusSeconds(60)
            hub(SensorState.PastEnd(end))
            hub(SensorState.Active(end.plus(Duration.ofHours(5))))
            assertTrue(shown.last().startsWith("countdown"))
            hub(SensorState.PastEnd(end))
            cancelled.clear()
            shown.clear()
            hub(SensorState.WarmingUp(clock.now().plus(Duration.ofMinutes(60)), id = "new"), latest = clock.now().minusSeconds(60))
            assertTrue(SensorNotice.COUNTDOWN in cancelled)
            assertEquals(listOf("warmup"), shown)
        }

    @Test fun theEndCountdownAsksForTheChipOnlyWhileTheGlucoseChipIsOff() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            assertTrue("countdown:promote=false" in shown)
            settings = settings.copy(chip = false)
            hub()
            assertTrue("countdown:promote=true" in shown)
        }

    @Test fun aSwipedCountdownStaysAwayForThisSensor() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            notifier.dismissed(warmup = false)
            shown.clear()
            hub()
            notifier.check()
            assertFalse(shown.any { it.startsWith("countdown") })
        }

    /**
     * #226: one sensor-end notice at a time. The countdown takes the reminder shown before it down, and a reminder due
     * while it shows is never posted (nor later, after a swipe).
     */
    @Test fun theCountdownIsTheOnlySensorEndNotice() =
        runTest {
            hub()
            wake() // the day before at 09:00
            assertEquals(listOf("remind:ENDS"), shown)
            cancelled.clear()
            wake() // 06:30 on the end day: the window opens
            assertTrue(shown.last().startsWith("countdown"))
            assertTrue(SensorNotice.REMINDER in cancelled)
            clock.instant = Instant.parse("2026-01-17T09:00:00Z") // a reminder slot inside the window
            notifier.check()
            assertEquals(1, shown.count { it.startsWith("remind") })
            assertTrue(shown.last().startsWith("countdown"))
            notifier.dismissed(warmup = false)
            notifier.check()
            assertEquals("a slot the countdown covered never fires later", 1, shown.count { it.startsWith("remind") })
        }

    /** #226: a swiped countdown (maybe by mistake) comes back only when asked: home's *Show countdown*. */
    @Test fun showCountdownBringsASwipedCountdownBack() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            assertEquals(HiddenCountdowns(), notifier.hidden.first())
            notifier.dismissed(warmup = false)
            assertEquals(HiddenCountdowns(end = true), notifier.hidden.first())
            shown.clear()
            notifier.check()
            assertFalse("never reposted by itself", shown.any { it.startsWith("countdown") })
            notifier.showAgain()
            assertTrue(shown.last().startsWith("countdown"))
            assertEquals(HiddenCountdowns(), notifier.hidden.first())
        }

    @Test fun showCountdownBringsTheWarmUpBackAndItsSensorReady() =
        runTest {
            val readyAt = clock.now().plus(Duration.ofMinutes(50))
            hub(SensorState.WarmingUp(readyAt), latest = clock.now().minus(Duration.ofDays(1)))
            notifier.dismissed(warmup = true)
            assertEquals(HiddenCountdowns(warmup = true), notifier.hidden.first())
            clock.instant = clock.now().plus(Duration.ofMinutes(10))
            notifier.showAgain()
            assertEquals("warmup", shown.last())
            clock.instant = readyAt.plusSeconds(60)
            hub(SensorState.Active(readyAt.plus(Duration.ofDays(15))), latest = clock.now())
            assertEquals("ready", shown.last())
            assertEquals("the first reading ends what could be hidden", HiddenCountdowns(), notifier.hidden.first())
        }

    @Test fun aWarmUpSwipedAndNeverAskedBackSkipsSensorReady() =
        runTest {
            val readyAt = clock.now().plus(Duration.ofMinutes(50))
            hub(SensorState.WarmingUp(readyAt), latest = clock.now().minus(Duration.ofDays(1)))
            notifier.dismissed(warmup = true)
            clock.instant = readyAt.plusSeconds(60)
            hub(SensorState.Active(readyAt.plus(Duration.ofDays(15))), latest = clock.now())
            assertFalse(shown.contains("ready"))
            assertEquals(HiddenCountdowns(), notifier.hidden.first())
        }

    /**
     * MiniMed's notification says that the sensor warms up, not until when: nothing to count down to, and no sensor's end
     * is made up from it, so 15 days on there is no reminder and no *Sensor ended*.
     */
    @Test fun aWarmUpWithoutAKnownEndHasNoCountdownAndNoEnd() =
        runTest {
            hub(SensorState.WarmingUp(readyAt = null, saidAt = clock.now()), latest = null)
            assertEquals(SensorEndMemory(), store.data.first())
            repeat(16) {
                clock.instant = clock.now().plus(Duration.ofDays(1))
                hub(SensorState.Active(null))
                notifier.check()
            }
            assertTrue(shown.toString(), shown.isEmpty())
            assertEquals(null to null, alarm)
        }

    /** Saved by a version that worked an end out from MiniMed's message: it goes with its countdown, and never says *ended*. */
    @Test fun anEndNobodyGaveIsForgotten() =
        runTest {
            val start = clock.now().epochSecond - 14 * 86_400L - 20 * 3600L
            store.update { SensorEndMemory(start = start, end = start + 15 * 86_400L, warmupEnd = start + 3600) }
            hub(SensorState.Active(null))
            assertTrue(SensorNotice.COUNTDOWN in cancelled)
            assertEquals(SensorEndMemory(), store.data.first())
            clock.instant = clock.now().plus(Duration.ofDays(1))
            hub(SensorState.Active(null), latest = clock.now().minus(Duration.ofHours(3)))
            notifier.check()
            assertTrue(shown.toString(), shown.isEmpty())
            assertEquals(null to null, alarm)
        }

    /** A source that has just started doesn't know its sensor yet: what was planned for one with an identity holds. */
    @Test fun aSensorWithAnIdKeepsItsEndWhileItsSourceStarts() =
        runTest {
            hub(SensorState.Active(clock.now().plus(Duration.ofHours(3)), "0D00NEW456"))
            val planned = store.data.first()
            hub(SensorState.Active(null))
            assertEquals(planned.end, store.data.first().end)
            assertTrue(shown.toString(), shown.last().startsWith("countdown"))
        }

    /** It is a new sensor all the same: the one before has no countdown any more. */
    @Test fun aWarmUpWithoutAKnownEndTakesTheOldSensorsCountdownDown() =
        runTest {
            hub(SensorState.Active(clock.now().plus(Duration.ofHours(3))))
            assertTrue(shown.last().startsWith("countdown"))
            cancelled.clear()
            shown.clear()
            hub(SensorState.WarmingUp(readyAt = null, saidAt = clock.now()))
            assertTrue(SensorNotice.COUNTDOWN in cancelled)
            hub(SensorState.Active(null))
            notifier.check()
            assertTrue(shown.toString(), shown.isEmpty())
            assertEquals(null to null, alarm)
        }

    /** Forgotten, or another source, with the service stopped: no alarm brings a notice back; the same sensor read again does. */
    @Test fun aSensorThatIsGoneTakesItsCountdownWithIt() =
        runTest {
            val warming = SensorState.WarmingUp(clock.now().plus(Duration.ofMinutes(50)), id = "A")
            hub(warming, latest = null)
            assertEquals("warmup", shown.last())
            shown.clear()
            cancelled.clear()
            notifier.gone()
            assertTrue(SensorNotice.WARMUP in cancelled)
            assertEquals(null to null, alarm)
            notifier.check()
            assertTrue(shown.toString(), shown.isEmpty())
            hub(warming, latest = null)
            assertEquals("warmup", shown.last())
        }

    /** The same past its end (#343): the live update goes, and no *Sensor ended* comes for a sensor nobody reads any more. */
    @Test fun aSensorPastItsEndThatIsGoneTakesItsLiveUpdateWithIt() =
        runTest {
            clock.instant = end.plusSeconds(60)
            hub(SensorState.PastEnd(end, "A"))
            assertTrue(shown.last().startsWith("past-end"))
            shown.clear()
            cancelled.clear()
            notifier.gone()
            assertTrue(SensorNotice.COUNTDOWN in cancelled)
            assertEquals(null to null, alarm)
            clock.advance(Duration.ofMinutes(16))
            notifier.check()
            hub(SensorState.Active(null)) // another source, which says no dates
            assertTrue(shown.toString(), shown.isEmpty())
            assertEquals(null to null, alarm)
            hub(SensorState.PastEnd(end, "A"))
            assertTrue("read again: it is back", shown.last().startsWith("past-end"))
        }

    /** Replaced past its end by one whose dates nobody says (MiniMed's warm-up) or by one with its own: nothing of the old one. */
    @Test fun aSensorPastItsEndThatIsReplacedLeavesNothing() =
        runTest {
            // the second one's dates are known, and it has no reading yet: its own warm-up shows, and that alone
            val cases =
                listOf(
                    SensorState.WarmingUp(null, saidAt = end) to emptySet<String>(),
                    SensorState.Active(end.plus(Duration.ofDays(15)), "B") to setOf("warmup"),
                )
            for ((new, own) in cases) {
                store.update { SensorEndMemory() }
                clock.instant = end.plusSeconds(60)
                hub(SensorState.PastEnd(end, "A"))
                assertTrue(shown.last().startsWith("past-end"))
                shown.clear()
                cancelled.clear()
                hub(new, latest = end.minusSeconds(60))
                assertTrue("$new", SensorNotice.COUNTDOWN in cancelled)
                clock.advance(Duration.ofMinutes(16))
                notifier.check()
                assertEquals("$new", own, shown.toSet())
            }
        }

    @Test fun anEarlyEndSaysEndedNow() =
        runTest {
            hub()
            clock.instant = Instant.parse("2026-01-16T20:00:00Z")
            hub(SensorState.Ended)
            assertEquals("ended", shown.last())
        }

    @Test fun warmUpThenAlmostReadyThenReadyOnTheFirstReading() =
        runTest {
            val readyAt = clock.now().plus(Duration.ofMinutes(50))
            hub(SensorState.WarmingUp(readyAt), latest = clock.now().minus(Duration.ofDays(1)))
            assertEquals("warmup", shown.last())
            clock.instant = readyAt.plusSeconds(60)
            notifier.check()
            assertEquals("almost-ready", shown.last())
            hub(SensorState.Active(readyAt.plus(Duration.ofDays(15))), latest = clock.now())
            assertEquals("ready", shown.last())
        }

    /** A new process on the same saved memory (an app update, Android's kill), as the app builds it. */
    private fun restarted(p: SensorEndPresenter = presenter) =
        SensorEndNotifier(store, p, { event, tick -> alarm = event to tick }, clock) { settings }

    /**
     * #102: what was announced is saved, so a restart never announces it again, also when the hub knows no sensor at
     * first (not read yet) and then the same one.
     */
    @Test fun aRestartNeverAnnouncesAStepAgain() =
        runTest {
            hub()
            wake()
            assertEquals(listOf("remind:ENDS"), shown)
            val again = restarted()
            again.update(true, SensorState.None, null, settings)
            again.update(true, SensorState.Active(end), clock.now().epochSecond, settings)
            again.check()
            assertEquals(1, shown.count { it.startsWith("remind") })

            clock.instant = end
            again.check()
            assertEquals("ended", shown.last())
            val third = restarted()
            third.update(true, SensorState.None, null, settings)
            third.update(true, SensorState.Ended, null, settings)
            third.check()
            assertEquals(1, shown.count { it == "ended" })
        }

    @Test fun aSwipedCountdownStaysAwayThroughARestart() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            notifier.dismissed(warmup = false)
            shown.clear()
            val again = restarted()
            again.update(true, SensorState.None, null, settings)
            again.update(true, SensorState.Active(end), clock.now().epochSecond, settings)
            assertFalse(shown.any { it.startsWith("countdown") })
        }

    /** Saved before it is posted: a process killed while posting loses at most that post, it never rings twice. */
    @Test fun aStepIsSavedBeforeItIsPosted() =
        runTest {
            hub()
            clock.instant = end
            val killed =
                object : SensorEndPresenter by presenter {
                    override fun ended() = throw IllegalStateException("process killed")
                }
            runCatching { restarted(killed).check() }
            assertTrue(store.data.first().endedShown)
            restarted().check()
            assertFalse("ended" in shown)
        }

    /** No sensor right now: nothing shows and nothing is planned, also from the alarm, until a sensor is back. */
    @Test fun noSensorShowsNothingUntilASensorIsBack() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            shown.clear()
            hub(SensorState.None)
            notifier.check()
            notifier.unlocked()
            assertTrue(shown.isEmpty())
            assertEquals(null, alarm?.first)
            hub(SensorState.Active(null)) // Juggluco before it knows its sensor: says nothing about this one
            assertTrue(shown.isEmpty())
            hub()
            assertTrue(shown.last().startsWith("countdown"))
        }

    /** #140: the end countdown's timeout at the end sends the swipe's intent; it is no swipe. */
    @Test fun theCountdownsTimeoutAtTheEndIsNoSwipe() =
        runTest {
            clock.instant = end - Duration.ofHours(2)
            hub()
            clock.instant = end
            notifier.dismissed(warmup = false)
            assertFalse(store.data.first().countdownDismissed)
        }

    /** #343: its timer goes a minute before the end by an alarm of its own, and what follows comes by the end's. */
    @Test fun theLastMinuteAndTheEndEachHaveTheirAlarm() =
        runTest {
            clock.instant = end - Duration.ofMinutes(10)
            hub()
            wake()
            assertEquals(end - Duration.ofMinutes(1), clock.now())
            assertTrue(shown.last().startsWith("countdown"))
            // it goes by itself should that alarm be late: no swipe
            clock.instant = end - Duration.ofSeconds(30)
            notifier.dismissed(warmup = false)
            assertFalse(store.data.first().countdownDismissed)
            assertTrue(shown.last().startsWith("countdown"))
            wake()
            assertEquals(end, clock.now())
        }

    /** #140: the countdown takes the place of the reminder from before its window. */
    @Test fun theCountdownRemovesTheEarlierReminder() =
        runTest {
            hub()
            wake() // the day before, 09:00
            cancelled.clear()
            wake() // the window opens
            assertTrue(shown.last().startsWith("countdown"))
            assertTrue(SensorNotice.REMINDER in cancelled)
        }

    /** #140: *Sensor ended* again every 2 hours (the default) until a new sensor. */
    @Test fun sensorEndedComesAgainUntilANewSensor() =
        runTest {
            hub()
            clock.instant = end
            notifier.check()
            assertEquals(end.plus(Duration.ofHours(2)).epochSecond, alarm?.first)
            wake()
            assertEquals(2, shown.count { it == "ended" })
            hub(SensorState.Active(end.plus(Duration.ofDays(15))))
            wake()
            assertEquals(2, shown.count { it == "ended" })
        }

    /** A sensor that failed on its first day, replaced 3 h after it started: the new one warms up and gets ready (#157). */
    @Test fun aReplacementOnTheFirstDayWarmsUpAgain() =
        runTest {
            val firstReady = clock.now().plus(Duration.ofMinutes(60))
            hub(SensorState.WarmingUp(firstReady, id = "A"), latest = clock.now().minus(Duration.ofDays(1)))
            clock.instant = firstReady.plusSeconds(60)
            hub(SensorState.Active(firstReady.plus(Duration.ofDays(15)), id = "A"), latest = clock.now())
            assertEquals("ready", shown.last())
            clock.instant = clock.now().plus(Duration.ofHours(2))
            shown.clear()
            val readyAt = clock.now().plus(Duration.ofMinutes(60))
            hub(SensorState.WarmingUp(readyAt, id = "B"), latest = clock.now().minus(Duration.ofMinutes(5)))
            assertEquals(listOf("warmup"), shown)
            clock.instant = readyAt.plusSeconds(60)
            hub(SensorState.Active(readyAt.plus(Duration.ofDays(15)), id = "B"), latest = clock.now())
            assertEquals("ready", shown.last())
        }

    @Test fun aFollowerGetsNothingAndForgets() =
        runTest {
            hub()
            hub(wearer = false)
            assertEquals(SensorEndMemory(), store.data.first())
            assertEquals(null, alarm?.first)
        }

    @Test fun noSensorClearsAndAlarmFindsNothing() =
        runTest {
            hub()
            hub(SensorState.None)
            notifier.check()
            assertTrue(shown.isEmpty())
            assertEquals(null, alarm?.first)
        }
}
