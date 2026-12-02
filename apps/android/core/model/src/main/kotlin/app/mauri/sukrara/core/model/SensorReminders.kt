// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

/**
 * One sensor-end reminder: [daysBefore] the day the sensor ends (0 = that day) at [minuteOfDay] local time.
 */
data class SensorReminder(
    val daysBefore: Int,
    val minuteOfDay: Int,
) {
    init {
        require(daysBefore in 0..MAX_DAYS && minuteOfDay in 0 until MINUTES_PER_DAY) { "invalid reminder" }
    }

    companion object {
        const val MAX_DAYS = 3
        const val MINUTES_PER_DAY = 24 * 60

        /** The day before and the end day, both at 09:00. */
        val DEFAULTS = listOf(SensorReminder(1, 9 * 60), SensorReminder(0, 9 * 60))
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

    /** Earliest first (most days before, then time), duplicates removed, at most [MAX_REMINDERS]. */
    fun normalized(): SensorEndConfig =
        copy(
            reminders =
                reminders
                    .distinct()
                    .sortedWith(compareByDescending<SensorReminder> { it.daysBefore }.thenBy { it.minuteOfDay })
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
