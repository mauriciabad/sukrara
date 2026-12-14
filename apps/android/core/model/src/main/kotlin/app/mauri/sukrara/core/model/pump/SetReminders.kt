// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.model.SensorReminder
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * The set's reminders (schema `pump.setReminders`; docs/50 "The infusion set"): the sensor's reminder list reused, a
 * day at a time only ([SensorReminder] with `daysBefore` = days before the due day, 0 = the due day). [on] = the
 * switch (the notification's *Turn off* and the Pump page's); [again] = once more the next evening while late, at the
 * due day's time. Default: the due day at 20:00 and again (changes happen mostly in the evening, docs/50).
 */
data class SetReminderConfig(
    val on: Boolean = true,
    val reminders: List<SensorReminder> = DEFAULTS,
    val again: Boolean = true,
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

    companion object {
        /** The due evening's time. */
        const val EVENING = 20 * 60
        const val MAX = 6
        val DEFAULTS = listOf(SensorReminder(0, EVENING))
    }
}

/**
 * When the set's reminders come (pure; every time epoch s). The due day is the set's day 0 + its days ([PumpDays]: a
 * day starts at [dayStartMin], THE night's end); a reminder [SensorReminder.daysBefore] days before it at its time,
 * a time before the day's start belonging to the evening before (a 01:00 reminder is that pump day's night). *Again*
 * is the next day at the latest reminder's time (the due day's, else 20:00).
 */
object SetReminderPlan {
    /** The slots for a set that went in at [start] and lasts [lifeDays], earliest first; only those after [start]. */
    fun slots(
        start: Long,
        lifeDays: Int,
        config: SetReminderConfig,
        dayStartMin: Int,
        zone: ZoneId,
    ): List<Long> {
        if (!config.on) return emptyList()
        val due = PumpDays.dayOf(start, dayStartMin, zone) + lifeDays

        fun at(
            day: Long,
            minute: Int,
        ): Long {
            val date = LocalDate.ofEpochDay(if (minute < dayStartMin) day + 1 else day)
            return date.atTime(LocalTime.ofSecondOfDay(minute * 60L)).atZone(zone).toEpochSecond()
        }
        val rs = config.normalized().reminders
        val out = rs.map { at(due - it.daysBefore, it.minuteOfDay) }.toMutableList()
        if (config.again) {
            val last = rs.minByOrNull { it.daysBefore }?.minuteOfDay ?: SetReminderConfig.EVENING
            out += at(due + 1, last)
        }
        return out.filter { it > start }.distinct().sorted()
    }
}
