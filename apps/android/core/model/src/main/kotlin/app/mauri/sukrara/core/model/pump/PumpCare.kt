// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import app.mauri.sukrara.core.platform.LocalDateTime
import app.mauri.sukrara.core.platform.ZoneId
import app.mauri.sukrara.core.platform.instantOfEpochSecond
import app.mauri.sukrara.core.platform.minuteOfDay
import app.mauri.sukrara.core.platform.roundHalfUp
import kotlin.math.abs

/** Set days (contracts/pump/README.md "Set days"; cases/days.json; the Mac's PumpDays the same). */
object PumpDays {
    /** The pump's day of [t] (epoch day): a day starts [dayStartMin] after local midnight (THE night window's end). */
    fun dayOf(
        t: Long,
        dayStartMin: Int,
        zone: ZoneId,
    ): Long {
        val local = instantOfEpochSecond(t).atZone(zone)
        val day = local.toLocalDate().toEpochDay()
        return if (local.toLocalTime().minuteOfDay < dayStartMin) day - 1 else day
    }

    /** Days left: the type's days − the days since it went in (day 0); 0 on the due day, below 0 late. */
    fun left(
        start: Long,
        lifeDays: Int,
        now: Long,
        dayStartMin: Int,
        zone: ZoneId,
    ): Int = lifeDays - (dayOf(now, dayStartMin, zone) - dayOf(start, dayStartMin, zone)).toInt()

    /** The day (epoch day) a set that went in at [start] is due: day 0 + [lifeDays]. */
    fun due(
        start: Long,
        lifeDays: Int,
        dayStartMin: Int,
        zone: ZoneId,
    ): Long = dayOf(start, dayStartMin, zone) + lifeDays

    fun level(left: Int): CareLevel =
        when {
            left < 0 -> CareLevel.Error
            left == 0 -> CareLevel.Warning
            else -> CareLevel.Ok
        }

    /** "3d", "0d", "−1d". */
    fun text(left: Int): String = (if (left < 0) PumpAmount.MINUS else "") + abs(left) + "d"

    /**
     * The day (epoch day) the set and the sensor are both due (contracts/pump/README.md "Set days", cases/days.json
     * `sameDay`): the set's due day (day 0 + [lifeDays]) is the pump day the sensor ends ([sensorEnd]), and that day is
     * today or later; null = another day, or one of them unknown.
     */
    fun sameDay(
        start: Long?,
        lifeDays: Int?,
        sensorEnd: Long?,
        now: Long,
        dayStartMin: Int,
        zone: ZoneId,
    ): Long? {
        if (start == null || lifeDays == null || sensorEnd == null) return null
        val due = due(start, lifeDays, dayStartMin, zone)
        return due.takeIf { it == dayOf(sensorEnd, dayStartMin, zone) && it >= dayOf(now, dayStartMin, zone) }
    }
}

/**
 * A part's time left (contracts/pump/README.md "Time left"; cases/timeleft.json; the Mac's PumpTimeLeft the same). Its
 * text is [app.mauri.sukrara.core.model.Durations.whole] of the minutes, like the sensor badge ("2d", "5h", "30m").
 */
object PumpTimeLeft {
    const val BATTERY_LOOKBACK_S = 72 * 3600L
    const val BATTERY_MIN_SPAN_S = 6 * 3600L

    /** Seconds: the sooner of [units] at [dailyUnits] a day and the part's own end; null = neither known. */
    fun insulin(
        units: Double?,
        dailyUnits: Double?,
        ownEnd: Long?,
        now: Long,
    ): Long? {
        val supply = if (units != null && dailyUnits != null && dailyUnits > 0) (units * 86_400.0 / dailyUnits).roundHalfUp() else null
        val own = ownEnd?.let { it - now }
        val left = listOfNotNull(supply, own).minOrNull() ?: return null
        return maxOf(0L, left)
    }

    /** Seconds: from the recent drop ([readings]: time, %), else [typicalH] × the level; null while charging. */
    fun battery(
        readings: List<Pair<Long, Double>>,
        now: Long,
        charging: Boolean,
        typicalH: Double?,
    ): Long? {
        if (charging) return null
        val recent = readings.filter { it.first >= now - BATTERY_LOOKBACK_S && it.first <= now }.sortedBy { it.first }
        val last = recent.lastOrNull() ?: return null
        val rise = recent.indices.lastOrNull { it > 0 && recent[it].second > recent[it - 1].second + 1 } ?: 0
        val first = recent[rise]
        val span = last.first - first.first
        val left =
            if (span >= BATTERY_MIN_SPAN_S && first.second > last.second) {
                last.second * span / (first.second - last.second)
            } else {
                typicalH?.let { it * 3600.0 * last.second / 100.0 } ?: return null
            }
        return maxOf(0L, left.roundHalfUp() - (now - last.first))
    }
}
