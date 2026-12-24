// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.platform

import java.text.DecimalFormatSymbols

actual typealias Instant = java.time.Instant

actual operator fun Instant.plus(d: Duration): Instant = this.plus(d as java.time.temporal.TemporalAmount)

actual operator fun Instant.minus(d: Duration): Instant = this.minus(d as java.time.temporal.TemporalAmount)

actual fun instantNow(): Instant = java.time.Instant.now()

actual fun instantOfEpochSecond(s: Long): Instant = java.time.Instant.ofEpochSecond(s)

actual fun instantOfEpochMilli(ms: Long): Instant = java.time.Instant.ofEpochMilli(ms)

actual val INSTANT_MIN: Instant = java.time.Instant.MIN

actual typealias Duration = java.time.Duration

actual fun durationOfSeconds(s: Long): Duration = java.time.Duration.ofSeconds(s)

actual fun durationBetween(from: Instant, to: Instant): Duration = java.time.Duration.between(from, to)

actual typealias ZoneId = java.time.ZoneId

actual fun systemZone(): ZoneId = java.time.ZoneId.systemDefault()

actual val UTC: ZoneId = java.time.ZoneOffset.UTC

actual typealias LocalTime = java.time.LocalTime

actual fun localTimeOf(minuteOfDay: Int): LocalTime = java.time.LocalTime.ofSecondOfDay(minuteOfDay * 60L)

actual typealias LocalDate = java.time.LocalDate

actual fun localDateOfEpochDay(day: Long): LocalDate = java.time.LocalDate.ofEpochDay(day)

actual fun localDateOrNull(iso: String): LocalDate? = runCatching { java.time.LocalDate.parse(iso) }.getOrNull()

actual typealias LocalDateTime = java.time.LocalDateTime

actual typealias ZonedDateTime = java.time.ZonedDateTime

actual typealias Locale = java.util.Locale

actual val ROOT_LOCALE: Locale = java.util.Locale.ROOT

actual fun decimalSeparator(locale: Locale): Char = DecimalFormatSymbols.getInstance(locale).decimalSeparator
