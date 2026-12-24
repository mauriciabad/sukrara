// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.platform

/*
 * What the shared modules take from the JDK. On Android each of these IS the java class (a typealias), so the modules
 * above see no difference; Apple's are written in appleMain. Only what is used here: add a member when it is needed.
 */

expect class Instant : Comparable<Instant> {
    fun getEpochSecond(): Long

    fun toEpochMilli(): Long

    fun plusSeconds(s: Long): Instant

    fun minusSeconds(s: Long): Instant

    fun plusMillis(ms: Long): Instant

    fun isBefore(other: Instant): Boolean

    fun isAfter(other: Instant): Boolean

    fun atZone(zone: ZoneId): ZonedDateTime
}

val Instant.epochSecond: Long get() = getEpochSecond()

expect operator fun Instant.plus(d: Duration): Instant

expect operator fun Instant.minus(d: Duration): Instant

expect fun instantNow(): Instant

expect fun instantOfEpochSecond(s: Long): Instant

expect fun instantOfEpochMilli(ms: Long): Instant

expect val INSTANT_MIN: Instant

expect class Duration : Comparable<Duration> {
    fun getSeconds(): Long

    fun toMillis(): Long

    fun toMinutes(): Long
}

val Duration.seconds: Long get() = getSeconds()

expect fun durationOfSeconds(s: Long): Duration

expect fun durationBetween(from: Instant, to: Instant): Duration

expect abstract class ZoneId

expect fun systemZone(): ZoneId

expect val UTC: ZoneId

expect class LocalTime {
    fun getHour(): Int

    fun getMinute(): Int
}

val LocalTime.minuteOfDay: Int get() = getHour() * 60 + getMinute()

expect fun localTimeOf(minuteOfDay: Int): LocalTime

expect class LocalDate {
    fun toEpochDay(): Long

    fun plusDays(d: Long): LocalDate

    fun minusDays(d: Long): LocalDate

    fun atTime(t: LocalTime): LocalDateTime
}

expect fun localDateOfEpochDay(day: Long): LocalDate

/** null: not a date (yyyy-mm-dd). */
expect fun localDateOrNull(iso: String): LocalDate?

expect class LocalDateTime {
    fun toLocalDate(): LocalDate

    fun toLocalTime(): LocalTime

    fun atZone(zone: ZoneId): ZonedDateTime
}

expect class ZonedDateTime {
    fun toLocalDate(): LocalDate

    fun toLocalTime(): LocalTime

    fun getZone(): ZoneId

    fun toEpochSecond(): Long
}

expect class Locale

expect val ROOT_LOCALE: Locale

expect fun decimalSeparator(locale: Locale): Char
