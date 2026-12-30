// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package app.mauri.sukrara.pen.engine

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal fun LocalTime.Companion.parse(text: String): LocalTime =
    text.split(':').map(String::toLong).let { LocalTime.ofSecondOfDay(it[0] * 3600 + it[1] * 60 + (it.getOrNull(2) ?: 0)) }

/** In UTC, a whole second. */
@Suppress("UNUSED_PARAMETER")
internal fun ZonedDateTime.Companion.of(
    year: Int,
    month: Int,
    day: Int,
    hour: Int,
    minute: Int,
    second: Int,
    nano: Int,
    zone: ZoneId,
): ZonedDateTime {
    val date = LocalDate.parse("$year-${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}")
    return Instant.ofEpochSecond(date.toEpochDay() * 86_400 + hour * 3600 + minute * 60 + second).atZone(zone)
}
