// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.runtime.Immutable
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * When something happened, as a form holds it (#315): *now*, which is its own value and not a clock time (saved a minute
 * later it is still now), some minutes before now (counted from the saving too), or a day and a minute of it.
 */
@Immutable
sealed interface Moment {
    data object Now : Moment

    data class Ago(
        val minutes: Int,
    ) : Moment

    /** [minute] of the [day] (0–1439) on the phone's clock; [own] = the entry's time as it came, kept through every change. */
    data class At(
        val day: LocalDate,
        val minute: Int,
        val own: Own? = null,
    ) : Moment {
        init {
            require(minute in 0 until MINUTES) { "minute $minute" }
        }

        fun on(other: LocalDate): At = copy(day = other)

        fun at(other: Int): At = copy(minute = other)
    }

    /** The time an entry came with ([at]), as the clock showed it: [minute] of the [day], [offset] from UTC. */
    data class Own(
        val at: Instant,
        val day: LocalDate,
        val minute: Int,
        val offset: ZoneOffset,
    )

    companion object {
        const val MINUTES = 24 * 60

        /** An entry's time, to edit it: its own minute is that same instant, ahead of this phone's clock too. */
        fun of(
            t: Instant,
            zone: ZoneId,
        ): At {
            val local = t.atZone(zone)
            val minute = local.hour * 60 + local.minute
            return At(local.toLocalDate(), minute, Own(t, local.toLocalDate(), minute, local.offset))
        }
    }
}

/** The day buttons of a [MomentPicker]. */
enum class MomentDay { Now, Today, Yesterday, Other }

/** Which day button a moment is; null = minutes ago, which has its own. */
fun Moment.dayAt(
    now: Instant,
    zone: ZoneId,
): MomentDay? {
    val today = now.atZone(zone).toLocalDate()
    return when (this) {
        Moment.Now -> {
            MomentDay.Now
        }

        is Moment.Ago -> {
            null
        }

        is Moment.At -> {
            when (day) {
                today -> MomentDay.Today
                today.minusDays(1) -> MomentDay.Yesterday
                else -> MomentDay.Other
            }
        }
    }
}

/**
 * The moment's time at [now]: [now] itself (its current minute too), or the picked one; null = later than now. An
 * entry's own minute is exactly the time it came with, also when another phone's clock was a little ahead. On the day the
 * clocks go back an hour comes twice: an entry's other minutes stay on its side of it, else it is the last time that has
 * already been. On the day they go forward a skipped time is the moment they changed.
 */
fun Moment.instant(
    now: Instant,
    zone: ZoneId,
): Instant? =
    when (this) {
        Moment.Now -> now
        is Moment.Ago -> now.minusSeconds(minutes * 60L)
        is Moment.At -> if (own != null && own.day == day && own.minute == minute) own.at else picked(now, zone)
    }

private fun Moment.At.picked(
    now: Instant,
    zone: ZoneId,
): Instant? {
    val local = LocalDateTime.of(day, LocalTime.of(minute / 60, minute % 60))
    val offsets = zone.rules.getValidOffsets(local)
    val side = own?.offset?.takeIf { it in offsets }?.let(local::toInstant)
    val times = offsets.map { local.toInstant(it) }.ifEmpty { listOf(zone.rules.getTransition(local).instant) }
    val at = side?.takeIf { !it.isAfter(now) } ?: times.filter { !it.isAfter(now) }.maxOrNull() ?: return null
    return if (Duration.between(at, now) < Duration.ofMinutes(1)) now else at
}

/** This moment on [day]: its own time of day, *now*'s the present one, *20 min ago*'s what it was then. */
internal fun Moment.on(
    day: LocalDate,
    now: Instant,
    zone: ZoneId,
): Moment.At {
    if (this is Moment.At) return on(day)
    val present = now.atZone(zone)
    val then = (instant(now, zone) ?: now).atZone(zone)
    // ten past midnight, 20 min ago is yesterday's 23:50: today starts at the present time instead
    val from = if (day == present.toLocalDate() && then.toLocalDate() != day) present else then
    return Moment.At(day, from.hour * 60 + from.minute)
}
