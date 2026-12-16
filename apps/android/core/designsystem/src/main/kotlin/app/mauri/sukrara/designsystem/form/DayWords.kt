// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.designsystem.form

import android.content.res.Resources
import android.text.format.DateFormat
import app.mauri.sukrara.core.designsystem.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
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
        /**
         * A day and its clock [time] (`ClockText.time`'s) in a sentence: "Tue 22 Dec, 20:00", today's "today, 20:00";
         * [alone] = on its own, starting with a capital.
         */
        fun time(
            res: Resources,
            at: Instant,
            time: String,
            now: Instant,
            zone: ZoneId,
            alone: Boolean = false,
        ): String {
            val locale = res.configuration.locales[0]
            val day = at.atZone(zone).toLocalDate()
            if (day != now.atZone(zone).toLocalDate()) return "${of(day, locale, alone).full}, $time"
            return res.getString(R.string.ds_today_at, time).let { t -> if (alone) t.replaceFirstChar { it.titlecase(locale) } else t }
        }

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
