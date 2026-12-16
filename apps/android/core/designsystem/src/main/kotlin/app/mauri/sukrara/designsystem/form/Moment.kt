// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import androidx.compose.runtime.Immutable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * When something happened, as a form holds it (#315): *now*, which is its own value and not a clock time (saved a minute
 * later it is still now), or a day and a minute of it.
 */
@Immutable
sealed interface Moment {
    data object Now : Moment

    /** [minute] of the [day] (0–1439) on the phone's clock; [kept] = the entry's own time while nothing was changed. */
    data class At(
        val day: LocalDate,
        val minute: Int,
        val kept: Instant? = null,
    ) : Moment {
        init {
            require(minute in 0 until MINUTES) { "minute $minute" }
        }

        fun on(other: LocalDate): At = if (other == day) this else At(other, minute)

        fun at(other: Int): At = if (other == minute) this else At(day, other)
    }

    companion object {
        const val MINUTES = 24 * 60

        /** An entry's time, to edit it: saved untouched it stays the same to the second. */
        fun of(
            t: Instant,
            zone: ZoneId,
        ): At {
            val local = t.atZone(zone)
            return At(local.toLocalDate(), local.hour * 60 + local.minute, t)
        }
    }
}

/** The buttons of a [MomentPicker]: which one a moment is. */
enum class MomentDay { Now, Today, Yesterday, Other }

fun Moment.dayAt(
    now: Instant,
    zone: ZoneId,
): MomentDay {
    if (this !is Moment.At) return MomentDay.Now
    val today = now.atZone(zone).toLocalDate()
    return when (day) {
        today -> MomentDay.Today
        today.minusDays(1) -> MomentDay.Yesterday
        else -> MomentDay.Other
    }
}

/**
 * The moment's time at [now]: [now] itself, or the picked one; null = later than now. On the day the clocks go back an
 * hour comes twice: its last time that has already been. On the day they go forward a skipped time is the moment they
 * changed.
 */
fun Moment.instant(
    now: Instant,
    zone: ZoneId,
): Instant? =
    when (this) {
        Moment.Now -> {
            now
        }

        is Moment.At -> {
            val local = LocalDateTime.of(day, LocalTime.of(minute / 60, minute % 60))
            val times = zone.rules.getValidOffsets(local).map { local.toInstant(it) }
            val all = kept?.let(::listOf) ?: times.ifEmpty { listOf(zone.rules.getTransition(local).instant) }
            all.filter { !it.isAfter(now) }.maxOrNull()
        }
    }

/** This moment on [day]: its own time of day, or the present one when it was *now*. */
internal fun Moment.on(
    day: LocalDate,
    now: Instant,
    zone: ZoneId,
): Moment.At =
    when (this) {
        is Moment.At -> on(day)
        Moment.Now -> now.atZone(zone).let { Moment.At(day, it.hour * 60 + it.minute) }
    }
