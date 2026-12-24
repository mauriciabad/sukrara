// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.SensorReminder
import app.mauri.sukrara.core.platform.ZoneId
import app.mauri.sukrara.core.platform.localDateOfEpochDay
import app.mauri.sukrara.core.platform.localTimeOf

/**
 * The set's reminders (schema `pump.setReminders`; docs/50 "The infusion set"): the sensor's reminder list reused, a
 * day at a time only ([SensorReminder] with `daysBefore` = days before the due day, 0 = the due day). [on] = the
 * switch (the notification's *Turn off* and the Pump page's); [daily] = *Every day until it's changed*: while it's late,
 * one a day at the last reminder's time. Default: the due day at 20:00 and daily (changes happen mostly in the evening,
 * docs/50).
 */
data class SetReminderConfig(
    val on: Boolean = true,
    val reminders: List<SensorReminder> = DEFAULTS,
    val daily: Boolean = true,
) {
    /** Earliest first, duplicates removed, at most [MAX]; hour reminders dropped (a set's due day has no time). */
    fun normalized(): SetReminderConfig =
        copy(
            reminders =
                reminders
                    .filter { !it.relative }
                    .distinct()
                    .sortedWith(compareByDescending<SensorReminder> { it.daysBefore }.thenBy { it.minuteOfDay })
                    .take(MAX),
        )

    /** When *Every day until it's changed* comes: the time of the last reminder before it (none: [EVENING]). */
    fun dailyMinute(dayStartMin: Int): Int =
        normalized()
            .reminders
            // a time before the day's start is that day's night, after its evening
            .maxByOrNull { -it.daysBefore * DAY_MIN + it.minuteOfDay + if (it.minuteOfDay < dayStartMin) DAY_MIN else 0 }
            ?.minuteOfDay ?: EVENING

    companion object {
        private const val DAY_MIN = 24 * 60

        /** The due evening's time. */
        const val EVENING = 20 * 60
        const val MAX = 6
        val DEFAULTS = listOf(SensorReminder(0, EVENING))
    }
}

/**
 * When the set's reminders come (pure; every time epoch s). The due day is the set's day 0 + its days ([PumpDays]: a
 * day starts at [dayStartMin], THE night's end); a reminder [SensorReminder.daysBefore] days before it at its time,
 * a time before the day's start belonging to the evening before (a 01:00 reminder is that pump day's night). *Every day
 * until it's changed* goes on from the day after the due day, at the last reminder's time (none: 20:00).
 */
object SetReminderPlan {
    /**
     * The slots for a set that went in at [start] and lasts [lifeDays], as seen at [now], earliest first; only those after
     * [start]. The daily ones have no end, so only those around [now] are listed: the last one that passed (a phone that
     * was off may still show it) and the next. [reminded] = when a reminder last showed, to leave out that day's daily one
     * ([had]): what comes next for a person.
     */
    fun slots(
        start: Long,
        lifeDays: Int,
        config: SetReminderConfig,
        dayStartMin: Int,
        zone: ZoneId,
        now: Long,
        reminded: Long = 0,
    ): List<Long> {
        if (!config.on) return emptyList()
        val due = PumpDays.due(start, lifeDays, dayStartMin, zone)

        fun at(
            day: Long,
            minute: Int,
        ) = at(day, minute, dayStartMin, zone)
        val listed = config.normalized().reminders.map { at(due - it.daysBefore, it.minuteOfDay) }
        val daily =
            if (config.daily) {
                val minute = config.dailyMinute(dayStartMin)
                val today = PumpDays.dayOf(now, dayStartMin, zone)
                val had = reminded.takeIf { it > 0 }?.let { PumpDays.dayOf(it, dayStartMin, zone) }
                // two days on: today's may have passed, or have shown already
                (maxOf(due + 1, today - 1)..maxOf(due + 1, today + 2)).filter { it != had }.map { at(it, minute) }
            } else {
                emptyList()
            }
        return (listed + daily).filter { it > start }.distinct().sorted()
    }

    /** When [reminder] comes for a set that went in at [start] and lasts [lifeDays] (it may have passed already). */
    fun at(
        reminder: SensorReminder,
        start: Long,
        lifeDays: Int,
        dayStartMin: Int,
        zone: ZoneId,
    ): Long = at(PumpDays.due(start, lifeDays, dayStartMin, zone) - reminder.daysBefore, reminder.minuteOfDay, dayStartMin, zone)

    private fun at(
        day: Long,
        minute: Int,
        dayStartMin: Int,
        zone: ZoneId,
    ): Long {
        val date = localDateOfEpochDay(if (minute < dayStartMin) day + 1 else day)
        return date.atTime(localTimeOf(minute)).atZone(zone).toEpochSecond()
    }

    /**
     * Whether the daily [slot] of a set that went in at [start] has nothing left to say at [now]: a reminder already showed
     * this day ([reminded]; a missed one that came late, or the same evening again after a trip west).
     */
    fun had(
        slot: Long,
        start: Long,
        lifeDays: Int,
        dayStartMin: Int,
        zone: ZoneId,
        now: Long,
        reminded: Long,
    ): Boolean {
        fun day(t: Long) = PumpDays.dayOf(t, dayStartMin, zone)
        return reminded > 0 && day(reminded) == day(now) && day(slot) > day(start) + lifeDays
    }
}
