// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.time.format

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Of java.time's patterns the ones the shared files write: `yyyy MM dd HH mm ss`, `SSS` for the milliseconds, `xxx` for the offset
 * (`XXX`: with a `Z` for none), and words in quotes.
 */
class DateTimeFormatter private constructor(
    private val pattern: String,
    private val zone: ZoneId?,
) {
    init {
        require(PART.replace(pattern, "").none { it.isLetter() }) { "a pattern that isn't here: $pattern" }
    }

    fun withZone(zone: ZoneId): DateTimeFormatter = DateTimeFormatter(pattern, zone)

    fun format(at: Instant): String = format(at.atZone(requireNotNull(zone) { "no zone" }))

    fun format(at: ZonedDateTime): String = text(at.toLocalDateTime(), at.nano, at.offsetSeconds)

    fun format(at: LocalDateTime): String = text(at, 0, null)

    private fun text(at: LocalDateTime, nano: Int, offset: Int?): String {
        val day = at.toLocalDate().toString().split('-')
        return PART.replace(pattern) { m ->
            when (m.value) {
                "yyyy" -> day[0]
                "MM" -> day[1]
                "dd" -> day[2]
                "HH" -> two(at.hour)
                "mm" -> two(at.minute)
                "ss" -> two(at.toLocalTime().toSecondOfDay() % 60)
                "SSS" -> (nano / 1_000_000).toString().padStart(3, '0')
                "xxx" -> offset(requireNotNull(offset) { "no offset" })
                "XXX" -> if (requireNotNull(offset) { "no offset" } == 0) "Z" else offset(offset)
                else -> m.value.trim('\'')
            }
        }
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')

    private fun offset(s: Int) = (if (s < 0) "-" else "+") + (if (s < 0) -s else s).let { "${two(it / 3600)}:${two(it / 60 % 60)}" }

    companion object {
        private val PART = Regex("'[^']*'|yyyy|MM|dd|HH|mm|ss|SSS|xxx|XXX")

        @Suppress("UNUSED_PARAMETER")
        fun ofPattern(pattern: String, locale: Locale): DateTimeFormatter = DateTimeFormatter(pattern, null)

        fun ofPattern(pattern: String): DateTimeFormatter = DateTimeFormatter(pattern, null)
    }
}
