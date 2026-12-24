// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.platform.ZoneId
import app.mauri.sukrara.core.platform.instantOfEpochSecond
import app.mauri.sukrara.core.platform.localTimeOf
import app.mauri.sukrara.settings.SettingsSpec

/**
 * One sensor-end reminder: [daysBefore] the day the sensor ends (0 = that day) at [minuteOfDay] local time, or, with
 * [hoursBefore] > 0, that many hours before the end itself (#226: "3 h before" follows the end's time). The limits are
 * the schema's numbers `reminderDays` (1–14, 0 = the end day: a 15-day sensor's life but its first day) and
 * `reminderHours` (1–72: the last three days by the hour; further out, days).
 */
data class SensorReminder(
    val daysBefore: Int,
    val minuteOfDay: Int,
    val hoursBefore: Int = 0,
) {
    init {
        require(
            if (hoursBefore > 0) {
                hoursBefore <= MAX_HOURS && daysBefore == 0 && minuteOfDay == 0
            } else {
                hoursBefore == 0 && daysBefore in 0..MAX_DAYS && minuteOfDay in 0 until MINUTES_PER_DAY
            },
        ) { "invalid reminder" }
    }

    /** Hours before the end, not a day at a time. */
    val relative: Boolean get() = hoursBefore > 0

    /** When it comes for a sensor ending at [end] (epoch s) in [zone] (epoch s). */
    fun at(
        end: Long,
        zone: ZoneId,
    ): Long {
        if (relative) return end - hoursBefore * 3600L
        val day =
            instantOfEpochSecond(end)
                .atZone(zone)
                .toLocalDate()
                .minusDays(daysBefore.toLong())
        return day.atTime(localTimeOf(minuteOfDay)).atZone(zone).toEpochSecond()
    }

    /** How long before the end, roughly (minutes; a day's reminder counted from its day's end): the list's order. */
    val lead: Int get() = if (relative) hoursBefore * 60 else daysBefore * MINUTES_PER_DAY + (MINUTES_PER_DAY - minuteOfDay)

    companion object {
        val MAX_DAYS: Int = SettingsSpec.REMINDER_DAYS.max.toInt()
        val MAX_HOURS: Int = SettingsSpec.REMINDER_HOURS.max.toInt()
        const val MINUTES_PER_DAY = 24 * 60

        /** [hours] before the end. */
        fun hours(hours: Int) = SensorReminder(0, 0, hours)

        /** Three days before (#226: the owner's default, time to get a sensor), the day before and the end day, at 09:00. */
        val DEFAULTS = listOf(SensorReminder(3, 9 * 60), SensorReminder(1, 9 * 60), SensorReminder(0, 9 * 60))
    }
}

/**
 * Settings › Sensor end (schema `sensor.reminders`): the [reminders]; [unlock] = a morning (or evening) reminder comes
 * at the first unlock if that is earlier; [evening] = one more reminder the evening before a night-time end, the night
 * being [nightStart]–[nightEnd] (minutes of the day, may wrap midnight; equal = no night): THE one night, the night
 * alerts' window (`alerts.night.from` / `to`, docs/35 §7), never stored here: [withNight] puts it in;
 * [countdown] = the end countdown in the last `sensor.countdownHours`; [warmup] = the warm-up countdown;
 * [endedRepeatHours] = *Sensor ended* comes again every so many hours until a new sensor, out of the night (0 = once;
 * schema number `endedRepeatHours` in `sensor.reminders`).
 */
data class SensorEndConfig(
    val reminders: List<SensorReminder> = SensorReminder.DEFAULTS,
    val countdown: Boolean = true,
    val warmup: Boolean = true,
    val unlock: Boolean = true,
    val evening: Boolean = true,
    val nightStart: Int = DEFAULT_NIGHT_START,
    val nightEnd: Int = DEFAULT_NIGHT_END,
    val endedRepeatHours: Int = DEFAULT_ENDED_REPEAT_HOURS,
) {
    init {
        require(endedRepeatHours >= 0)
        require(nightStart in 0 until SensorReminder.MINUTES_PER_DAY && nightEnd in 0 until SensorReminder.MINUTES_PER_DAY)
    }

    /** These settings with THE night (the night alerts' window, minutes after midnight; an invalid time: the default). */
    fun withNight(
        from: Int,
        to: Int,
    ): SensorEndConfig {
        fun valid(m: Int) = m in 0 until SensorReminder.MINUTES_PER_DAY
        return if (valid(from) && valid(to)) copy(nightStart = from, nightEnd = to) else this
    }

    /** Earliest first ([SensorReminder.lead]), duplicates removed, at most [MAX_REMINDERS]. */
    fun normalized(): SensorEndConfig =
        copy(
            reminders =
                reminders
                    .distinct()
                    .sortedByDescending { it.lead }
                    .take(MAX_REMINDERS),
        )

    companion object {
        const val MAX_REMINDERS = 6

        /** THE night's defaults (`alerts.night.from` / `to`: 22:00–07:00). */
        const val DEFAULT_NIGHT_START = 22 * 60
        const val DEFAULT_NIGHT_END = 7 * 60

        /** The schema's default for `endedRepeatHours` (`SettingsSpec.ENDED_REPEAT_HOURS`, pinned by a test). */
        const val DEFAULT_ENDED_REPEAT_HOURS = 2
    }
}

/**
 * The countdowns a swipe hid for the sensor being worn (#226): [end] = the end countdown (until the end), [warmup] = the
 * warm-up one (until the first reading). Home offers *Show countdown* while the one it would show is hidden; the
 * Live Update guide asks never to repost one by itself.
 */
data class HiddenCountdowns(
    val end: Boolean = false,
    val warmup: Boolean = false,
)
