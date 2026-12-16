// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import android.text.format.DateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** A day as the forms write it, in the order of every date on the card: "Tue 22 Dec", "22 Dec"; es "mar 22 dic". */
class DayWords(
    val full: String,
    val short: String,
    /** For TalkBack, in the language's own order: "Tuesday 22 December". */
    val spoken: String,
) {
    companion object {
        fun of(
            day: LocalDate,
            locale: Locale,
            /** A button's own word starts with a capital ("Lun 14 dic"); in a sentence it stays as the language has it. */
            alone: Boolean = false,
        ): DayWords {
            val short = "${day.dayOfMonth} ${day.month.getDisplayName(TextStyle.SHORT, locale)}"
            val full = "${day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} $short"
            return DayWords(
                if (alone) full.replaceFirstChar { it.titlecase(locale) } else full,
                short,
                DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(day),
            )
        }
    }
}
