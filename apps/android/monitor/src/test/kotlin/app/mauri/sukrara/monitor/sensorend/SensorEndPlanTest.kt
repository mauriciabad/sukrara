// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.monitor.sensorend

import app.mauri.sukrara.core.model.SensorEndConfig
import app.mauri.sukrara.core.model.SensorReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** The sensor-end rules on virtual time (Madrid, so the DST days are real ones). */
class SensorEndPlanTest {
    private val zone = ZoneId.of("Europe/Madrid")

    // a night set to 23:00–07:00 (THE night, the night alerts' window: SensorEndConfig.withNight)
    private val cfg = SensorEndConfig().withNight(23 * 60, 7 * 60)

    private fun t(s: String) = LocalDateTime.parse(s).atZone(zone).toEpochSecond()

    /** A sensor that ends at [end] (local), started 15 days before; nothing shown yet, planned at its start. */
    private fun mem(
        end: String,
        warmupMin: Long = 60,
    ): SensorEndMemory {
        val e = t(end)
        val start = e - 15 * 86_400
        return SensorEndMemory(
            start = start,
            end = e,
            warmupEnd = start + warmupMin * 60,
            lastReminder = start,
            firstReading = start + 3600,
        )
    }

    @Test
    fun `the default reminders are 3 days before, the day before and the end day at 09_00, all before a 14_30 end`() {
        val m = mem("2026-03-10T14:30")
        val slots = SensorEndPlan.slots(m.start, m.end, cfg, zone).map { it.at }
        assertEquals(listOf(t("2026-03-07T09:00"), t("2026-03-09T09:00"), t("2026-03-10T09:00")), slots)
    }

    /** #226: hours before the end follow the end's time; the evening and day reminders keep theirs. */
    @Test
    fun `a reminder hours before the end comes at the end minus those hours`() {
        val m = mem("2026-03-10T18:13")
        val c = cfg.copy(reminders = listOf(SensorReminder.hours(3), SensorReminder.hours(50), SensorReminder(14, 9 * 60)))
        val slots = SensorEndPlan.slots(m.start, m.end, c, zone)
        assertEquals(listOf(t("2026-02-24T09:00"), t("2026-03-08T16:13"), t("2026-03-10T15:13")), slots.map { it.at })
        assertNull("no first unlock brings an hours reminder forward", slots.last().unlockFrom)
        // inside the 8 h countdown: recorded, the countdown is the notice
        val p = SensorEndPlan.plan(c, 8, t("2026-03-10T15:13"), zone, m.copy(lastReminder = t("2026-03-08T16:13")))
        assertEquals(t("2026-03-10T15:13"), p.remind)
        assertFalse(p.showReminder)
        // outside it (a 2 h countdown): posted, "today at 18:13" with the spare
        val q = SensorEndPlan.plan(c, 2, t("2026-03-10T15:13"), zone, m.copy(lastReminder = t("2026-03-08T16:13")))
        assertTrue(q.showReminder)
        assertEquals(ReminderText.SPARE, q.remindText)
    }

    @Test
    fun `a reminder after the end is skipped`() {
        val m = mem("2026-03-10T07:30")
        val slots = SensorEndPlan.slots(m.start, m.end, cfg.copy(evening = false), zone).map { it.at }
        assertEquals(listOf(t("2026-03-07T09:00"), t("2026-03-09T09:00")), slots)
    }

    @Test
    fun `a night of equal times is no night - no evening reminder, Sensor ended again at any hour`() {
        val none = cfg.withNight(7 * 60, 7 * 60)
        val m = mem("2026-03-10T03:10")
        assertNull(SensorEndPlan.eveningSlot(m.end, none, zone))
        assertFalse(SensorEndPlan.inNight(t("2026-03-10T03:10"), none, zone))
        assertEquals(t("2026-03-10T03:10"), SensorEndPlan.outOfNight(t("2026-03-10T03:10"), none, zone))
    }

    @Test
    fun `a night-time end gets an evening reminder the evening before`() {
        // 03:10 on the 10th: in the 23:00–07:00 night that started on the 9th → 21:00 on the 9th
        val m = mem("2026-03-10T03:10")
        val evening = SensorEndPlan.eveningSlot(m.end, cfg, zone)!!
        assertEquals(t("2026-03-09T21:00"), evening.at)
        assertEquals(t("2026-03-09T19:00"), evening.unlockFrom)
        val p = SensorEndPlan.plan(cfg, 8, t("2026-03-09T21:00"), zone, m)
        assertEquals(evening.at, p.remind)
        assertEquals(ReminderText.TONIGHT, p.remindText)
    }

    @Test
    fun `the first unlock of the morning brings the 09_00 reminder forward, once`() {
        val m = mem("2026-03-10T14:30")
        val unlock = t("2026-03-09T06:40")
        assertTrue(SensorEndPlan.unlockWanted(m, cfg, unlock, zone))
        val p = SensorEndPlan.plan(cfg, 8, unlock, zone, m.copy(lastUnlock = unlock))
        assertEquals(t("2026-03-09T09:00"), p.remind)
        // shown: the 09:00 alarm doesn't show it again
        val after = m.copy(lastUnlock = unlock, lastReminder = p.remind!!)
        assertNull(SensorEndPlan.plan(cfg, 8, t("2026-03-09T09:00"), zone, after).remind)
        assertFalse(SensorEndPlan.unlockWanted(after, cfg, t("2026-03-09T07:30"), zone))
    }

    @Test
    fun `an unlock before 05_00 doesn't count`() {
        val m = mem("2026-03-10T14:30")
        assertFalse(SensorEndPlan.unlockWanted(m, cfg, t("2026-03-09T04:30"), zone))
    }

    @Test
    fun `missed reminders show late, only the latest, and never after the end`() {
        val m = mem("2026-03-10T14:30")
        val p = SensorEndPlan.plan(cfg, 8, t("2026-03-10T10:00"), zone, m)
        assertEquals(t("2026-03-10T09:00"), p.remind)
        assertEquals(ReminderText.SPARE, p.remindText)
        assertNull(SensorEndPlan.plan(cfg, 8, t("2026-03-10T15:00"), zone, m).remind)
    }

    @Test
    fun `the words name the day, or say to take the spare on an end day outside the night`() {
        val m = mem("2026-03-10T14:30")
        assertEquals(ReminderText.ENDS, SensorEndPlan.plan(cfg, 8, t("2026-03-09T09:00"), zone, m).remindText)
    }

    @Test
    fun `slots across the spring DST change keep their wall-clock time`() {
        // Madrid moves 02:00 → 03:00 on 29 March 2026
        val m = mem("2026-03-30T14:30")
        val slots = SensorEndPlan.slots(m.start, m.end, cfg, zone).map { it.at }
        assertEquals(listOf(t("2026-03-27T09:00"), t("2026-03-29T09:00"), t("2026-03-30T09:00")), slots)
        assertEquals(23 * 3600L, t("2026-03-29T09:00") - t("2026-03-28T09:00"))
    }

    @Test
    fun `the end countdown runs in its last hours unless dismissed, then hands over to ended`() {
        val m = mem("2026-03-10T14:30")
        assertFalse(SensorEndPlan.plan(cfg, 8, t("2026-03-10T06:00"), zone, m).countdown)
        val running = SensorEndPlan.plan(cfg, 8, t("2026-03-10T07:00"), zone, m.copy(lastReminder = t("2026-03-10T09:00")))
        assertTrue(running.countdown)
        assertFalse(SensorEndPlan.plan(cfg, 8, t("2026-03-10T07:00"), zone, m.copy(countdownDismissed = true)).countdown)
        assertFalse(SensorEndPlan.plan(cfg.copy(countdown = false), 8, t("2026-03-10T07:00"), zone, m).countdown)
        val at = SensorEndPlan.plan(cfg, 8, t("2026-03-10T14:30"), zone, m)
        assertFalse(at.countdown)
        assertTrue(at.ended)
        assertFalse(SensorEndPlan.plan(cfg, 8, t("2026-03-11T03:00"), zone, m).ended) // 12 h grace passed
        assertFalse(SensorEndPlan.plan(cfg, 8, t("2026-03-10T15:00"), zone, m.copy(endedShown = true)).ended)
    }

    /** #140: a sleeping phone holds a non-waking tick back, so the end is always its own exact alarm. */
    @Test
    fun `a progress tick never stands in for an event`() {
        val m = mem("2026-03-10T14:30").copy(lastReminder = t("2026-03-10T09:00"))
        val p = SensorEndPlan.plan(cfg, 8, t("2026-03-10T14:20"), zone, m)
        assertEquals(m.end - 60, p.next)
        assertNull(p.tick) // it would land after the end
        val early = SensorEndPlan.plan(cfg, 8, t("2026-03-10T10:00"), zone, m)
        assertEquals(m.end - 60, early.next)
        assertEquals(t("2026-03-10T10:15"), early.tick)
    }

    /** #343: Android's timer ran on to −00:02 while the past-end text was on its way. The last minute is planned without one. */
    @Test
    fun `a countdown's last minute has its own alarm, then its end`() {
        val m = mem("2026-03-10T14:30").copy(lastReminder = t("2026-03-10T09:00"))
        val last = SensorEndPlan.plan(cfg, 8, m.end - 60, zone, m)
        assertTrue(last.countdown)
        assertEquals(m.end, last.next)
        assertTrue(SensorEndPlan.timed(m.end, m.end - 61))
        assertFalse(SensorEndPlan.timed(m.end, m.end - 60))
        // swiped away, or off: no alarm for it
        assertEquals(m.end, SensorEndPlan.plan(cfg, 8, m.end - 600, zone, m.copy(countdownDismissed = true)).next)

        val start = t("2026-03-01T18:45")
        val w = SensorEndMemory(start = start, end = start + 15 * 86_400, warmupEnd = start + 3600, lastReminder = start)
        assertEquals(w.warmupEnd - 60, SensorEndPlan.plan(cfg, 8, start + 600, zone, w).next)
        val almost = SensorEndPlan.plan(cfg, 8, w.warmupEnd - 60, zone, w)
        assertFalse(almost.warmupWaiting)
        assertEquals(w.warmupEnd, almost.next)
    }

    /**
     * #140, #226: one sensor-end notice at a time. The countdown takes the place of the reminder shown before its
     * window, and a slot due while it shows is recorded but not posted.
     */
    @Test
    fun `the countdown replaces every reminder`() {
        val m = mem("2026-03-10T14:30")
        val dayBefore = cfg.copy(reminders = listOf(SensorReminder(1, 9 * 60)))
        val before = m.copy(lastReminder = t("2026-03-09T09:00"))
        assertTrue(SensorEndPlan.plan(dayBefore, 4, t("2026-03-10T10:31"), zone, before).dropReminder)
        assertFalse(SensorEndPlan.plan(dayBefore, 4, t("2026-03-10T10:29"), zone, before).dropReminder) // window at 10:30
        val during = m.copy(lastReminder = t("2026-03-10T09:00"))
        assertFalse(SensorEndPlan.plan(cfg, 4, t("2026-03-10T09:30"), zone, during).dropReminder) // no countdown yet
        assertTrue(SensorEndPlan.plan(cfg, 8, t("2026-03-10T09:30"), zone, during).dropReminder) // 09:00 is in its window
        // the end-day slot comes inside the 8 h window: recorded (it never fires later), not posted
        val due = SensorEndPlan.plan(cfg, 8, t("2026-03-10T09:00"), zone, before)
        assertEquals(t("2026-03-10T09:00"), due.remind)
        assertTrue(due.countdown)
        assertFalse(due.showReminder)
        // the countdown swiped away: the reminders are the notice again
        val swiped = SensorEndPlan.plan(cfg, 8, t("2026-03-10T09:00"), zone, before.copy(countdownDismissed = true))
        assertTrue(swiped.showReminder)
        assertFalse(swiped.dropReminder)
        // the countdown off: as before it
        assertTrue(SensorEndPlan.plan(cfg.copy(countdown = false), 8, t("2026-03-10T09:00"), zone, before).showReminder)
    }

    /** #140: after the end *Sensor ended* comes again every 2 h (default), never in the night, until a new sensor. */
    @Test
    fun `sensor ended again every few hours, out of the night`() {
        val m = mem("2026-03-10T14:30")
        val first = SensorEndPlan.plan(cfg, 8, t("2026-03-10T14:30"), zone, m)
        assertTrue(first.ended)
        assertEquals(t("2026-03-10T16:30"), first.next)
        val shown = m.copy(endedShown = true, lastEnded = t("2026-03-10T14:30"))
        assertFalse(SensorEndPlan.plan(cfg, 8, t("2026-03-10T16:00"), zone, shown).ended)
        assertTrue(SensorEndPlan.plan(cfg, 8, t("2026-03-10T16:30"), zone, shown).ended)
        // 22:30 → the next (00:30) is in the night: at the wake-up, 07:00
        val evening = SensorEndPlan.plan(cfg, 8, t("2026-03-10T22:30"), zone, shown.copy(lastEnded = t("2026-03-10T20:30")))
        assertTrue(evening.ended)
        assertEquals(t("2026-03-11T07:00"), evening.next)
        val night = shown.copy(lastEnded = t("2026-03-10T22:30"))
        assertFalse(SensorEndPlan.plan(cfg, 8, t("2026-03-11T03:00"), zone, night).ended)
        assertTrue(SensorEndPlan.plan(cfg, 8, t("2026-03-11T07:00"), zone, night).ended)
        // at most 3 days after the end, and not at all when off
        assertFalse(SensorEndPlan.plan(cfg, 8, t("2026-03-13T16:00"), zone, shown.copy(lastEnded = t("2026-03-13T13:00"))).ended)
        val off = cfg.copy(endedRepeatHours = 0)
        assertFalse(SensorEndPlan.plan(off, 8, t("2026-03-10T16:30"), zone, shown).ended)
        assertNull(SensorEndPlan.plan(off, 8, t("2026-03-10T14:30"), zone, m).next)
    }

    @Test
    fun `warm-up counts down, then almost ready without a timer, then gives up 15 minutes after`() {
        val start = t("2026-03-01T18:45")
        val m = SensorEndMemory(start = start, end = start + 15 * 86_400, warmupEnd = start + 3600, lastReminder = start)
        val counting = SensorEndPlan.plan(cfg, 8, start + 600, zone, m)
        assertTrue(counting.warmup)
        assertFalse(counting.warmupWaiting)
        val waiting = SensorEndPlan.plan(cfg, 8, start + 3600 + 60, zone, m.copy(warmupShown = true))
        assertTrue(waiting.warmup)
        assertTrue(waiting.warmupWaiting)
        assertNull(waiting.tick) // no timer, no bar to refresh: the give-up time only
        assertFalse(SensorEndPlan.plan(cfg, 8, start + 3600 + 15 * 60, zone, m).warmup)
        assertFalse(SensorEndPlan.plan(cfg.copy(warmup = false), 8, start + 600, zone, m).warmup)
    }

    @Test
    fun `the first reading ends the warm-up and says ready once, only if the countdown showed`() {
        val start = t("2026-03-01T18:45")
        val m =
            SensorEndMemory(start = start, end = start + 15 * 86_400, warmupEnd = start + 3600, lastReminder = start, warmupShown = true)
        val p = SensorEndPlan.plan(cfg, 8, start + 3500, zone, m, firstReading = start + 3400)
        assertFalse(p.warmup)
        assertTrue(p.ready)
        assertFalse(SensorEndPlan.plan(cfg, 8, start + 3500, zone, m.copy(readyShown = true), firstReading = start + 3400).ready)
        assertFalse(SensorEndPlan.plan(cfg, 8, start + 3500, zone, m.copy(warmupShown = false), firstReading = start + 3400).ready)
    }

    @Test
    fun `a new sensor starts fresh with past slots not firing, the same one keeps its memory`() {
        val now = t("2026-03-09T10:00")
        val old = mem("2026-03-10T14:30").copy(endedShown = true, countdownDismissed = true)
        val fresh = SensorEndPlan.remember(old, now - 3600, now + 15 * 86_400, now, cfg.hashCode(), now)
        assertEquals(now, fresh.lastReminder)
        assertFalse(fresh.countdownDismissed)
        val same =
            SensorEndPlan.remember(
                old.copy(config = cfg.hashCode()),
                old.start + 600,
                old.end + 600,
                old.warmupEnd,
                cfg.hashCode(),
                now,
            )
        assertTrue(same.countdownDismissed)
        assertEquals(old.end + 600, same.end)
    }

    @Test
    fun `warm-up to active with a start derived differently is the same sensor`() {
        val now = t("2026-03-01T20:00")
        val warm =
            SensorEndMemory(
                start = now - 3600,
                end = now - 3600 + 15 * 86_400,
                warmupEnd = now,
                lastReminder = now,
                warmupShown = true,
                config = 7,
            )
        // the sensor says 14 days: its derived start is a day off, its end matches within hours
        val active = SensorEndPlan.remember(warm, warm.start + 86_400 + 60, warm.end + 60, now + 86_400, 7, now)
        assertTrue(active.warmupShown)
    }

    @Test
    fun `a replacement 3 h after the previous sensor started gets the warm-up countdown and Sensor ready`() {
        val now = t("2026-03-01T20:00")
        // the previous sensor started at 17:00, warmed up, read, and failed
        val old =
            SensorEndMemory(
                start = now - 3 * 3600,
                end = now - 3 * 3600 + 15 * 86_400,
                warmupEnd = now - 2 * 3600,
                lastReminder = now - 3 * 3600,
                warmupShown = true,
                readyShown = true,
                firstReading = now - 2 * 3600 + 60,
                config = cfg.hashCode(),
                id = "OLD",
            )
        val m = SensorEndPlan.remember(old, now, now + 15 * 86_400, now + 3600, cfg.hashCode(), now, id = "NEW")
        assertEquals(SensorEndMemory(now, now + 15 * 86_400, now + 3600, lastReminder = now, config = cfg.hashCode(), id = "NEW"), m)
        val warming = SensorEndPlan.plan(cfg, 8, now + 60, zone, m)
        assertTrue(warming.warmup)
        val ready = SensorEndPlan.plan(cfg, 8, now + 3660, zone, m.copy(warmupShown = true), firstReading = now + 3630)
        assertTrue(ready.ready)
        // the same serial stays the same sensor however its derived start moves
        val same = SensorEndPlan.remember(m, now + 3 * 86_400, now + 18 * 86_400, now + 3600, cfg.hashCode(), now + 60, id = "NEW")
        assertEquals(m.start, same.start)
    }

    @Test
    fun `an early end stays when the source still reports the planned end`() {
        val m = mem("2026-03-10T14:30").copy(config = cfg.hashCode())
        val now = t("2026-03-09T12:00")
        val ended = m.copy(end = now - 60, stopped = true)
        val again = SensorEndPlan.remember(ended, m.start, m.end, m.warmupEnd, cfg.hashCode(), now)
        assertEquals(now - 60, again.end)
    }

    @Test
    fun `changed settings make past slots not fire and bring a dismissed countdown back`() {
        val m = mem("2026-03-10T14:30").copy(config = 1, countdownDismissed = true)
        val now = t("2026-03-10T10:00")
        val r = SensorEndPlan.remember(m, m.start, m.end, m.warmupEnd, 2, now)
        assertEquals(now, r.lastReminder)
        assertFalse(r.countdownDismissed)
        assertNull(SensorEndPlan.plan(cfg, 8, now, zone, r).remind)
    }

    @Test
    fun `up to six reminders, sorted, duplicates removed`() {
        val many = (0..3).flatMap { d -> listOf(SensorReminder(d, 9 * 60), SensorReminder(d, 9 * 60), SensorReminder(d, 20 * 60)) }
        val n = SensorEndConfig(reminders = many).normalized().reminders
        assertEquals(SensorEndConfig.MAX_REMINDERS, n.size)
        assertEquals(SensorReminder(3, 9 * 60), n.first())
    }

    @Test
    fun `bars`() {
        // the end countdown fills toward the end (#140), like the warm-up's
        assertEquals(0, SensorEndPlan.endPerMille(10_000, 1, 10_000 - 3600))
        assertEquals(500, SensorEndPlan.endPerMille(10_000, 1, 10_000 - 1800))
        assertEquals(1000, SensorEndPlan.endPerMille(10_000, 1, 10_000))
        assertEquals(500, SensorEndPlan.warmupPerMille(0, 3600, 1800))
    }
}
