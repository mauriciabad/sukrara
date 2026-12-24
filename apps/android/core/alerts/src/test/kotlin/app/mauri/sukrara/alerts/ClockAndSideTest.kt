// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Safety cases the scenarios don't cover: a mirroring follower's actions stay on their side (low and high share one
 * group), the clock set back or forward, and a reading dated in the future. None may make an alert go missing.
 */
class ClockAndSideTest {
    private val t0 = 1_760_000_040L
    private var ids = 0

    private fun machine(role: AlertRole = AlertRole.WEARER) =
        AlertMachine(role, AlertSettings(), newId = { "id${ids++}" })
            .also { it.start(null, null, null, t0) }

    private fun List<AlertEffect>.fires() = filterIsInstance<AlertEffect.Fire>().map { it.firing.kind }

    private fun List<AlertEffect>.clears() = filterIsInstance<AlertEffect.Clear>().map { it.kind }

    private fun fire(id: String, k: AlertKind, at: Long = t0) =
        AlertInput.Remote(AlertEvent(id = id, k = k, state = AlertEvent.State.FIRE, at = at, t = at, sgv = 65, th = 70.0, n = 1))

    // region follower mirror: side scope (a high's Mute never hides a showing low)

    @Test fun aHighsMuteNeverHidesAShowingLow() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        assertEquals(listOf(AlertKind.LOW), f.handle(fire("a", AlertKind.LOW), t0).fires())
        assertEquals(emptyList<AlertKind>(), f.handle(AlertInput.Mute(AlertKind.HIGH, 30), t0 + 60).clears())
        assertTrue(f.wearerMirror!!.showing(AlertGroup.LEVEL))
        // the low's own Mute does hide it
        assertEquals(listOf(AlertKind.LOW), f.handle(AlertInput.Mute(AlertKind.VERY_LOW, 30), t0 + 120).clears())
    }

    @Test fun aHighsUnmuteNeverReShowsAMutedLow() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.handle(fire("a", AlertKind.LOW), t0)
        f.handle(AlertInput.Mute(AlertKind.LOW, 60), t0 + 60)
        f.handle(AlertInput.Mute(AlertKind.HIGH, 60), t0 + 60)
        assertEquals(emptyList<AlertKind>(), f.handle(AlertInput.Unmute(AlertKind.HIGH), t0 + 120).fires())
        assertEquals(emptyList<AlertKind>(), f.handle(AlertInput.RemindAsUsual(AlertKind.HIGH), t0 + 120).fires())
        // the low's Unmute shows the wearer's low again at once
        assertEquals(listOf(AlertKind.LOW), f.handle(AlertInput.Unmute(AlertKind.LOW), t0 + 180).fires())
    }

    @Test fun aHighsMuteStillDropsTheWearersHighs() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.handle(AlertInput.Mute(AlertKind.HIGH, 30), t0)
        assertEquals(emptyList<AlertKind>(), f.handle(fire("h", AlertKind.EXTREMELY_HIGH), t0 + 60).fires())
        assertEquals(listOf(AlertKind.LOW), f.handle(fire("l", AlertKind.LOW, t0 + 120), t0 + 120).fires())
    }

    // endregion
    // region the clock (the time between the last input and the jump is unknown: it counts as zero, so what was due
    // moves at most one input interval later — never by the length of the jump)

    /** Set back 1 h while a low is up: the repeat still comes ~5 min after the last alert, not 65 min later. */
    @Test fun clockSetBackKeepsTheRepeatOnTime() {
        val m = machine()
        assertEquals(listOf(AlertKind.LOW), m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0).fires())
        val back = t0 - 3600
        val first = m.handle(AlertInput.Reading(AlertReading(back + 60, 60)), back + 60)
        assertEquals(emptyList<AlertKind>(), first.fires())
        assertEquals(back + 60, m.engine.last!!.t) // the new reading counts, the old one doesn't hide it
        assertEquals(back + 60 + 300, (first.last() as AlertEffect.Schedule).at)
        assertEquals(listOf(AlertKind.LOW), m.handle(AlertInput.Reading(AlertReading(back + 360, 60)), back + 360).fires())
    }

    /** Set back 1 h during a 30 min Mute: it still ends 30 min after it started, not 90. */
    @Test fun clockSetBackKeepsAMutesLength() {
        val m = machine()
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        m.handle(AlertInput.Mute(AlertKind.LOW, 30), t0)
        val back = t0 - 3600
        m.handle(AlertInput.Tick, back + 60)
        assertEquals(
            back + 60 + 30 * 60,
            m.engine
                .snoozes(back + 60)
                .getValue(Side.LOW)
                .until,
        )
    }

    /** #385: a follower's Mute is by its own clock, also where the wearer's alerts are stamped by another. */
    @Test fun aFollowersMuteIsByItsOwnClock() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.handle(fire("a", AlertKind.LOW), t0, elapsed = 0)
        f.handle(AlertInput.Mute(AlertKind.LOW, 30), t0 + 60, elapsed = 60)
        // set back an hour: the wearer's alerts are dated after the Mute's end
        f.handle(AlertInput.Tick, t0 + 120 - 3600, elapsed = 120)
        assertEquals(emptyList<AlertKind>(), f.handle(fire("b", AlertKind.LOW, t0 + 300), t0 + 300 - 3600, elapsed = 300).fires())
        assertEquals(
            listOf(AlertKind.LOW),
            f.handle(fire("c", AlertKind.LOW, t0 + 1861), t0 + 1861 - 3600, elapsed = 1861).fires(),
        )
        // five minutes ahead: a Mute that is over holds nothing more, although the wearer's clock hasn't got there
        val g = machine(AlertRole.FOLLOWER_MIRROR)
        g.handle(AlertInput.Mute(AlertKind.LOW, 30), t0 + 300, elapsed = 0)
        assertEquals(listOf(AlertKind.LOW), g.handle(fire("d", AlertKind.LOW, t0 + 1801), t0 + 2101, elapsed = 1801).fires())
    }

    /**
     * #385: *Remind less* counts between the moments the wearer's alerts arrive, and the first took 4 s where the next takes 1:
     * the repeat 30 min later shows, the ones before it don't.
     */
    @Test fun remindLessAllowsForTheWayHere() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        assertEquals(listOf(AlertKind.LOW), f.handle(fire("a", AlertKind.LOW), t0 + 4).fires())
        f.handle(AlertInput.RemindLess(AlertKind.LOW), t0 + 60)
        for (min in 5L..25L step 5) {
            val at = t0 + min * 60
            assertEquals(emptyList<AlertKind>(), f.handle(fire("b$min", AlertKind.LOW, at), at + 1).fires())
        }
        assertEquals(listOf(AlertKind.LOW), f.handle(fire("c", AlertKind.LOW, t0 + 1800), t0 + 1801).fires())
    }

    /** #385: the wearer's alert held back here, shown at *Unmute* after the clock was set back: its reading is as old as it is. */
    @Test fun clockSetBackMovesTheWearersAlertHeldBack() {
        val f = machine(AlertRole.FOLLOWER_MIRROR)
        f.handle(AlertInput.Mute(AlertKind.LOW, 30), t0, elapsed = 0)
        f.handle(fire("a", AlertKind.LOW, t0 + 60), t0 + 60, elapsed = 60)
        f.handle(AlertInput.Tick, t0 + 120 - 3600, elapsed = 120)
        val again = f.handle(AlertInput.Unmute(AlertKind.LOW), t0 + 180 - 3600, elapsed = 180)
        assertEquals(
            t0 + 60 - 3600,
            again
                .filterIsInstance<AlertEffect.Fire>()
                .single()
                .firing.reading!!
                .t,
        )
    }

    /** No data counts from the last reading's age, also across a clock set back while the process was down. */
    @Test fun clockSetBackAcrossARestartKeepsNoDataOnTime() {
        val m = machine()
        m.handle(AlertInput.Reading(AlertReading(t0, 120)), t0)
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(m.snapshot()))
        val back = t0 - 3600
        val again = AlertMachine(AlertRole.WEARER, AlertSettings())
        again.start(saved, null, null, back + 60)
        assertEquals(emptyList<AlertKind>(), again.handle(AlertInput.Tick, back + 60 + 19 * 60).fires())
        assertEquals(listOf(AlertKind.NO_DATA), again.handle(AlertInput.Tick, back + 60 + 20 * 60).fires())
    }

    /** A clock jumping forward never silences: the stale reading stops alerting and no data alerts at once. */
    @Test fun clockForwardAlertsNoDataInsteadOfGoingQuiet() {
        val m = machine()
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        val out = m.handle(AlertInput.Tick, t0 + 2 * 3600)
        assertEquals(listOf(AlertKind.LOW), out.clears())
        assertEquals(listOf(AlertKind.NO_DATA), out.fires())
    }

    /** #355: the alert up keeps its reading's age too, so what it shows follows the readings after the change. */
    @Test fun clockSetBackMovesTheAlertUpWithIt() {
        val m = machine()
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0, elapsed = 100)
        m.handle(AlertInput.Tick, t0 + 60 - 3600, elapsed = 160)
        assertEquals(3600, m.movedBack)
        val up =
            m.engine
                .episodes()
                .getValue(AlertGroup.LEVEL)
                .shown!!
        assertEquals(t0 - 3600, up.reading!!.t)
        assertEquals(t0 - 3600, up.at)
        // the same moment again moves nothing twice
        m.observe(t0 + 60 - 3600, 160)
        assertEquals(3600, m.movedBack)
    }

    /** #355: the same with the process gone meanwhile: the alert shown again isn't from the hour ahead. */
    @Test fun clockSetBackAcrossARestartMovesTheAlertShownAgain() {
        val m = machine()
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(m.snapshot()))
        val again = AlertMachine(AlertRole.WEARER, AlertSettings())
        val up = again.start(saved, null, null, t0 - 3600).filterIsInstance<AlertEffect.Fire>().single()
        assertTrue(up.silent)
        assertEquals(t0 - 3600, up.firing.reading!!.t)
        assertEquals(t0 - 3600, up.firing.at)
    }

    /** #355: the unexplained-high checklist judges the readings after the change, not the last one before it. */
    @Test fun clockSetBackMovesTheHighChecklistsReadings() {
        val c = HighCheck()
        c.reading(AlertReading(t0, 300))
        c.shiftBack(3600)
        c.reading(AlertReading(t0 + 300 - 3600, 200))
        assertEquals(listOf(300, 200), c.snapshot().recent.map { it.mgdl })
    }

    /** NTP-sized corrections (under a minute back) change nothing. */
    @Test fun smallBackwardCorrectionsAreIgnored() {
        val m = machine()
        m.handle(AlertInput.Reading(AlertReading(t0, 60)), t0)
        m.handle(AlertInput.Tick, t0 - 30)
        assertEquals(t0, m.engine.last!!.t)
    }

    // endregion

    // region insulin and carbs keep their age (#359; the timelines: contracts/alerts/scenarios/other.txt)

    private val hour = 3600L
    private val min = 60L

    private fun low(at: Long) = AlertInput.Reading(AlertReading(at, 65))

    private fun high(at: Long) = AlertInput.Reading(AlertReading(at, 200))

    /** The process ends and another starts at [now], with the log [log]; its monotonic clock says [elapsed]. */
    private fun AlertMachine.again(now: Long, log: Doses, elapsed: Long = 10): AlertMachine {
        val saved = AlertStateCodec.decode(AlertStateCodec.encode(snapshot()))
        return AlertMachine(role, AlertSettings(), log, newId = { "id${ids++}" }).also { it.start(saved, null, null, now, elapsed) }
    }

    /**
     * The phone was off for hours and starts with a slow clock: the carbs from before quiet no low, neither when the clock gets
     * to their time nor once it is put right. The log comes with the start, or only at the first unlock.
     */
    @Test fun carbsFromBeforeThePhoneWasOffNeverQuietALow() {
        val log = Doses(carbs = listOf(t0 - 40 * min, t0 - 2 * min))
        for (unlocked in listOf(true, false)) {
            fun started(): Pair<AlertMachine, Long> {
                val m = machine()
                m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
                val now = t0 - 30 * min
                val again = m.again(now, if (unlocked) log else Doses())
                if (!unlocked) again.handle(AlertInput.Treatments(log), now + min, elapsed = 10 + min)
                return again to now
            }
            for (after in listOf(2 * min, 29 * min)) {
                val (m, now) = started()
                assertEquals("$after s", listOf(AlertKind.LOW), m.handle(low(now + after), now + after, 10 + after).fires())
            }
            val (m, _) = started()
            val right = t0 + 3 * hour
            m.handle(AlertInput.Tick, right, elapsed = 10 + 2 * min)
            assertEquals(listOf(AlertKind.LOW), m.handle(low(right + min), right + min, 10 + 3 * min).fires())
        }
    }

    /**
     * The phone was off for some minutes and starts with a slow clock: the insulin counts as if no time had passed, so nobody is
     * told to take more on top of it, and the carbs quiet nothing. With the clock put right the insulin goes by the log again.
     */
    @Test fun aSlowClockPutRightCountsTheInsulinByTheLog() {
        val log = Doses(carbs = listOf(t0 - 2 * min), rapid = listOf(t0 - 20 * min))
        val m = machine()
        m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        val off = 30 * 24 * hour
        val again = m.again(t0 - off, log)
        assertEquals(Doses(rapid = listOf(t0 - 20 * min - off)), again.doses)
        assertEquals(emptyList<AlertKind>(), again.handle(high(t0 - off), t0 - off, 10).fires())
        val now = t0 + 5 * min
        again.handle(AlertInput.Tick, now, elapsed = 10 + min)
        assertEquals(Doses(rapid = log.rapid), again.doses)
        assertEquals(emptyList<AlertKind>(), again.handle(high(now), now, 10 + min).fires())
        assertEquals(AlertStatus.Taken(AlertKind.HIGH, TreatmentKind.RAPID, t0 - 20 * min, t0 + 40 * min), again.status(now))
    }

    /** A small step forward doesn't put a clock right that is an hour behind: no carbs count, and the insulin is as old as before. */
    @Test fun aClockPutHalfRightStillCountsNoOldCarbs() {
        val m = machine()
        val log = Doses(carbs = listOf(t0 - 2 * min), rapid = listOf(t0 - 2 * min))
        m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        val again = m.again(t0 - hour, log)
        again.handle(AlertInput.Tick, t0 - hour + 5 * min, elapsed = 10)
        assertEquals(Doses(rapid = listOf(t0 - hour + 3 * min)), again.doses)
        assertEquals(listOf(AlertKind.LOW), again.handle(low(t0), t0, elapsed = 10 + 55 * min).fires())
    }

    /**
     * A bolus and a meal with a time of their own (CareLink, Nightscout) reach a phone whose clock is an hour behind: nobody knows
     * how old they are. The insulin counts from when it came, and not once more when the clock gets to its time; put right it
     * counts by the log. The carbs quiet nothing, also then, as the clock may be right only by half.
     */
    @Test fun dosesDatedAheadCountAsTheSaferAge() {
        val log = Doses(carbs = listOf(t0 + hour), rapid = listOf(t0 + hour))
        val there = t0 + hour + min
        for ((reading, kind) in listOf(low(there) to AlertKind.LOW, high(there) to AlertKind.HIGH)) {
            val m = machine()
            m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
            assertEquals(listOf(kind), m.handle(reading, there, elapsed = 100 + hour + min).fires())
        }
        val m = machine()
        m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        assertEquals(Doses(rapid = listOf(t0)), m.doses)
        val right = t0 + hour + 2 * min
        m.handle(AlertInput.Tick, right, elapsed = 100 + 2 * min)
        assertEquals(Doses(rapid = log.rapid), m.doses)
        assertEquals(emptyList<AlertKind>(), m.handle(high(right), right, elapsed = 100 + 2 * min).fires())
    }

    /** Two devices' clocks are some minutes apart: carbs dated 4 min ahead count from then on, as ever. */
    @Test fun dosesDatedAFewMinutesAheadCountWhenTheClockGetsThere() {
        val m = machine()
        val log = Doses(carbs = listOf(t0 + 4 * min))
        m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        assertEquals(emptyList<AlertKind>(), m.handle(low(t0 + 5 * min), t0 + 5 * min, elapsed = 100 + 5 * min).fires())
    }

    /**
     * A follower starts with the log of before. Its clock was an hour ahead and is put right: the insulin counts by the log.
     * Its right clock is set back: no low is quiet for carbs from 70 minutes ago.
     */
    @Test fun aFollowersClock() {
        fun follower(clock: Long, log: Doses) =
            AlertMachine(AlertRole.FOLLOWER_OWN, AlertSettings(), newId = { "id${ids++}" }).also {
                it.start(null, null, null, clock, 100)
                it.handle(AlertInput.Treatments(log), clock, 100)
            }
        val insulin = Doses(rapid = listOf(t0 - 10 * min))
        val ahead = follower(t0 + hour, insulin)
        assertEquals(emptyList<AlertKind>(), ahead.handle(high(t0), t0, 100).fires())
        assertEquals(insulin, ahead.doses)

        val set = follower(t0, Doses(carbs = listOf(t0 - 70 * min), rapid = listOf(t0 - 10 * min)))
        assertEquals(listOf(AlertKind.LOW), set.handle(low(t0), t0 - hour, 100).fires())
        // put right again: by the log
        set.handle(AlertInput.Tick, t0 + min, 100 + min)
        assertEquals(Doses(carbs = listOf(t0 - 70 * min), rapid = listOf(t0 - 10 * min)), set.doses)
    }

    /** Whose phone it is changes nothing: a dose that comes as it is logged keeps its age, back and ahead. */
    @Test fun aDoseKeepsItsAgeOnEveryDevicesClock() {
        for (role in listOf(AlertRole.WEARER, AlertRole.FOLLOWER_OWN)) {
            val m = machine(role)
            m.handle(AlertInput.Treatments(Doses(listOf(t0), listOf(t0))), t0, elapsed = 100)
            for ((i, off) in listOf(-hour, 0, hour, 0, 30 * 24 * hour, -30 * 24 * hour, 0).withIndex()) {
                val passed = (i + 1) * min
                m.handle(AlertInput.Tick, t0 + passed + off, elapsed = 100 + passed)
                assertEquals("$role, the clock $off s off", Doses(listOf(t0 + off), listOf(t0 + off)), m.doses)
            }
        }
    }

    /**
     * The date set back by a day, minutes after the time of yesterday's dinner: neither its carbs nor its insulin pass for just
     * taken, also when the log changed since they are a day old. Nor do carbs of the days before, in a log that is new here.
     */
    @Test fun theDateSetBackMakesNoOldDoseNew() {
        val day = 24 * hour
        val log = Doses(listOf(t0), listOf(t0))
        val after = 6 * min
        for (changed in listOf(false, true)) {
            for ((reading, kind) in listOf(low(t0 + after) to AlertKind.LOW, high(t0 + after) to AlertKind.HIGH)) {
                val m = machine()
                m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
                val now = t0 + day + 5 * min
                m.handle(if (changed) AlertInput.Treatments(log) else AlertInput.Tick, now, elapsed = 100 + day + 5 * min)
                assertEquals("$kind, changed=$changed", listOf(kind), m.handle(reading, t0 + after, 100 + day + after).fires())
            }
        }
        for (days in 1..3) {
            val m = machine()
            m.handle(AlertInput.Treatments(Doses(listOf(t0 - 10 * day, t0))), t0 + days * day + 5 * min, elapsed = 100)
            assertEquals("$days days", listOf(AlertKind.LOW), m.handle(low(t0 + after), t0 + after, elapsed = 100 + min).fires())
            // and what is old by both clocks isn't kept
            assertEquals(
                listOf(t0),
                m
                    .snapshot()
                    .doses.carbs
                    .map { it.t },
            )
        }
    }

    /** The date days ahead: asked by that clock the log has no doses from just before, and they count on all the same. */
    @Test fun theDateAheadForgetsNoDose() = listOf(30 * hour, 72 * hour).forEach(::dateAhead)

    private fun dateAhead(by: Long) {
        val m = machine()
        val log = Doses(rapid = listOf(t0))
        val ahead = t0 + by
        m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        m.handle(AlertInput.Tick, ahead + min, elapsed = 100 + min)
        m.handle(AlertInput.Treatments(Doses()), ahead + 2 * min, elapsed = 100 + 2 * min)
        assertEquals(emptyList<AlertKind>(), m.handle(high(ahead + 3 * min), ahead + 3 * min, elapsed = 100 + 3 * min).fires())
        m.handle(AlertInput.Tick, t0 + 4 * min, elapsed = 100 + 4 * min)
        m.handle(AlertInput.Treatments(log), t0 + 5 * min, elapsed = 100 + 5 * min)
        assertEquals(log, m.doses)
        // deleted, it is gone
        m.handle(AlertInput.Treatments(Doses()), t0 + 6 * min, elapsed = 100 + 6 * min)
        assertEquals(Doses(), m.doses)
    }

    /**
     * Doses that come some minutes after their time (a pump's, by CareLink; one typed in later) may be from another clock: when
     * it changes, insulin counts as the younger of the two answers and carbs as the older.
     */
    @Test fun aDoseThatComesLateCountsAsTheSaferAge() {
        val dose = t0 - 10 * min
        val log = Doses(listOf(dose), listOf(dose))

        fun told(clock: Long) = machine().also { it.handle(AlertInput.Treatments(log), clock, elapsed = 100) }
        // the clock was an hour ahead and is put right: the insulin is 10 minutes old and not 70
        val m = told(t0 + hour)
        m.handle(AlertInput.Tick, t0 + min, elapsed = 100 + min)
        assertEquals(Doses(listOf(dose - hour), listOf(dose)), m.doses)
        // and never from the future: its hour doesn't come again
        val back = t0 + 2 * min - hour
        m.handle(AlertInput.Tick, back, elapsed = 100 + 2 * min)
        assertTrue(m.doses.rapid.single() <= back)
        // the clock was right and jumps an hour ahead
        val right = told(t0)
        right.handle(AlertInput.Tick, t0 + min + hour, elapsed = 100 + min)
        assertEquals(Doses(listOf(dose), listOf(dose + hour)), right.doses)
        // carbs dated 4 minutes from now, before or after, may be from another clock too; within 2 minutes they came as logged
        for ((apart, moved) in listOf(-4 * min to 0L, 4 * min to 0L, -2 * min to hour)) {
            val close = machine()
            close.handle(AlertInput.Treatments(Doses(carbs = listOf(t0 + apart))), t0, elapsed = 100)
            close.handle(AlertInput.Tick, t0 + min + hour, elapsed = 100 + min)
            assertEquals("$apart s", listOf(t0 + apart + moved), close.doses.carbs)
        }
        // it came 10 minutes late, so an hour's change an hour later didn't put right the clock it came by
        val later = told(t0)
        later.handle(AlertInput.Tick, t0 + hour, elapsed = 100 + hour)
        later.handle(AlertInput.Tick, t0 + min, elapsed = 100 + hour + min)
        assertEquals(Doses(listOf(dose - hour), listOf(dose - hour)), later.doses)
    }

    /**
     * The clock changes while Sukrara isn't running. Ahead, that looks like time passing; but once it is right again the insulin is
     * as old as it is, and not older by the change.
     */
    @Test fun theClockChangedWhileSukraraWasNotRunning() {
        val log = Doses(rapid = listOf(t0))

        fun told() = machine().also { it.handle(AlertInput.Treatments(log), t0, elapsed = 100) }
        val ahead = told().again(t0 + min + hour, log)
        ahead.handle(AlertInput.Tick, t0 + 2 * min, elapsed = 10 + min)
        assertEquals("ahead meanwhile, then put right", log, ahead.doses)

        val behind = told()
        behind.handle(AlertInput.Tick, t0 + min - hour, elapsed = 100 + min)
        assertEquals("set back, then put right meanwhile", log, behind.again(t0 + 3 * min, log).doses)

        val twice = told()
        twice.handle(AlertInput.Tick, t0 + min + hour, elapsed = 100 + min)
        val again = twice.again(t0 + 5 * min, log)
        val age = t0 + 5 * min - again.doses.rapid.single()
        again.handle(AlertInput.Tick, t0 + 6 * min + hour, elapsed = 10 + min)
        assertEquals("put right meanwhile, then ahead again", age + min, t0 + 6 * min + hour - again.doses.rapid.single())

        // an hour behind all along, away for 10 minutes: too short for the clock to have been put right
        val still = machine()
        still.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        still.handle(AlertInput.Tick, t0 + 10 * min, elapsed = 100 + 70 * min)
        assertEquals(listOf(t0 - hour), still.again(t0 + 20 * min, log).doses.rapid)

        // an hour ahead since it ran, and still so after 10 minutes away: the insulin doesn't turn an hour older
        val on = told()
        on.handle(AlertInput.Tick, t0 + min + hour, elapsed = 100 + min)
        assertEquals(listOf(t0 + hour), on.again(t0 + 11 * min + hour, log).doses.rapid)

        // back within a minute, as after an update: carbs are still known to have come as they were eaten
        val carbs = Doses(carbs = listOf(t0))
        val short = machine().also { it.handle(AlertInput.Treatments(carbs), t0, elapsed = 100) }.again(t0 + min, carbs)
        short.handle(AlertInput.Tick, t0 + 2 * min + hour, elapsed = 10 + min)
        assertEquals(listOf(t0 + hour), short.doses.carbs)
    }

    /** Corrections of up to a minute move no dose, however many come. */
    @Test fun smallCorrectionsMoveNoDose() {
        val m = machine()
        val log = Doses(listOf(t0), listOf(t0))
        m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        for (i in 1..20L) m.handle(AlertInput.Tick, t0 + i * 90, elapsed = 100 + i * 60)
        assertEquals(log, m.doses)
    }

    /** Another role on the same phone: the ages stay known. */
    @Test fun anotherRoleKeepsTheAges() {
        val m = machine()
        val log = Doses(carbs = listOf(t0))
        m.handle(AlertInput.Treatments(log), t0, elapsed = 100)
        val now = t0 + 2 * min
        m.handle(AlertInput.Tick, now, elapsed = 100 + hour + 2 * min) // an hour later, by a clock an hour back
        val next = AlertMachine(AlertRole.FOLLOWER_OWN, AlertSettings(), log, newId = { "id${ids++}" })
        next.start(m.snapshot(), null, null, now, 100 + hour + 2 * min)
        assertEquals(listOf(AlertKind.LOW), next.handle(low(now), now, 100 + hour + 2 * min).fires())
    }

    /** What is shown names the treatment by its time in the log; its end is the rules'. */
    @Test fun theBadgeNamesTheDoseByItsLoggedTime() {
        val m = machine()
        val dose = t0 - 10 * min
        m.handle(AlertInput.Treatments(Doses(rapid = listOf(dose))), t0, elapsed = 100)
        val now = t0 + min - hour
        m.handle(high(now), now, elapsed = 100 + min)
        assertEquals(AlertStatus.Taken(AlertKind.HIGH, TreatmentKind.RAPID, dose, dose), m.status(now))
    }

    /** Carbs eaten before a very low are no answer to it, whatever the clock says since (#39). */
    @Test fun carbsFromBeforeTheVeryLowAreNoAnswerToIt() {
        val carbs = listOf(t0 - 5 * min)
        val back = 10 * min

        fun set(): AlertMachine {
            val m = machine()
            m.handle(AlertInput.Treatments(Doses(carbs = carbs)), t0, elapsed = 100)
            m.handle(AlertInput.Reading(AlertReading(t0, 50)), t0, elapsed = 100)
            val now = t0 - back + min
            m.handle(AlertInput.Treatments(Doses(carbs, listOf(now))), now, elapsed = 100 + min)
            return m
        }
        val still = set().handle(AlertInput.Tick, t0 - back + 6 * min, elapsed = 100 + 6 * min)
        assertTrue("nobody answered it", still.any { it is AlertEffect.Escalated })
        // put right again, and insulin logged: the carbs are still from before it
        val m = set()
        val right = t0 + 2 * min
        m.handle(AlertInput.Tick, right, elapsed = 100 + 2 * min)
        m.handle(AlertInput.Treatments(Doses(carbs, listOf(right))), right, elapsed = 100 + 2 * min)
        m.handle(AlertInput.Reading(AlertReading(t0 + 3 * min, 50)), t0 + 3 * min, elapsed = 100 + 3 * min)
        val then = m.handle(AlertInput.Tick, t0 + 6 * min, elapsed = 100 + 6 * min)
        assertTrue("nobody answered it", then.any { it is AlertEffect.Escalated })
    }

    // endregion

    /** A reading dated 10 min ahead counts as now, and the next real reading isn't hidden behind it. */
    @Test fun futureDatedReadingDoesNotHideTheNextOnes() {
        val m = machine()
        m.handle(AlertInput.Reading(AlertReading(t0 + 600, 120)), t0)
        assertEquals(t0, m.engine.last!!.t)
        assertEquals(listOf(AlertKind.LOW), m.handle(AlertInput.Reading(AlertReading(t0 + 60, 60)), t0 + 60).fires())
    }
}
