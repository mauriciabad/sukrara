// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@file:Suppress("PackageDirectoryMismatch")

package java.time.format

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/** Of java.time's patterns the ones the shared files write: `yyyy MM dd HH mm ss`, `xxx` for the offset, and words in quotes. */
class DateTimeFormatter private constructor(
    private val pattern: String,
    private val zone: ZoneId?,
) {
    init {
        require(PART.replace(pattern, "").none { it.isLetter() }) { "a pattern that isn't here: $pattern" }
    }

    fun withZone(zone: ZoneId): DateTimeFormatter = DateTimeFormatter(pattern, zone)

    fun format(at: Instant): String = format(at.atZone(requireNotNull(zone) { "no zone" }))

    fun format(at: ZonedDateTime): String {
        val day = at.toLocalDate().toString().split('-')
        return PART.replace(pattern) { m ->
            when (m.value) {
                "yyyy" -> day[0]
                "MM" -> day[1]
                "dd" -> day[2]
                "HH" -> two(at.hour)
                "mm" -> two(at.minute)
                "ss" -> two(at.toLocalTime().toSecondOfDay() % 60)
                "xxx" -> offset(at.offsetSeconds)
                else -> m.value.trim('\'')
            }
        }
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')

    private fun offset(s: Int) = (if (s < 0) "-" else "+") + (if (s < 0) -s else s).let { "${two(it / 3600)}:${two(it / 60 % 60)}" }

    companion object {
        private val PART = Regex("'[^']*'|yyyy|MM|dd|HH|mm|ss|xxx")

        @Suppress("UNUSED_PARAMETER")
        fun ofPattern(pattern: String, locale: Locale): DateTimeFormatter = DateTimeFormatter(pattern, null)
    }
}
