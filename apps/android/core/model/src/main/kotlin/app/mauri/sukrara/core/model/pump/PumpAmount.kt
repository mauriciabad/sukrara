// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model.pump

import java.lang.Math
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.abs

/**
 * Active insulin and rates as written (contracts/pump/README.md "Amounts"; cases/amounts.json; the Mac's PumpAmount
 * the same): 2 decimals under 1, 1 from 1 (0.25, 2.4, 12.6), half away from zero after a stored float's noise goes,
 * trailing zeros dropped, the source's minus as "−" and never on 0. Doses stay exact through [app.mauri.sukrara.core.model.AmountText].
 */
object PumpAmount {
    const val MINUS = "−"

    /** The bare number, [sep] between whole and decimals: "0.25", "2.4", "0", "−0.3". */
    fun number(
        a: Double,
        sep: Char = '.',
    ): String {
        val m = Math.round(abs(a) * 1000.0).coerceAtMost(Long.MAX_VALUE - 50) // room for the rounding below
        val hundredths = (m + 5) / 10
        val text =
            if (hundredths < 100) {
                if (hundredths == 0L) return "0"
                "0" + sep + (hundredths % 100).toString().padStart(2, '0').trimEnd('0')
            } else {
                val tenths = (m + 50) / 100
                (tenths / 10).toString() + (if (tenths % 10 == 0L) "" else "$sep${tenths % 10}")
            }
        return (if (a < 0) MINUS else "") + text
    }

    fun of(
        a: Double,
        locale: Locale,
    ): String = number(a, DecimalFormatSymbols.getInstance(locale).decimalSeparator)

    /** Active insulin with its unit: "2.4u". */
    fun units(
        a: Double,
        locale: Locale,
    ): String = of(a, locale) + "u"

    /** A rate: "0.57u/h", or [short] "0.57/h" when room is short. */
    fun rate(
        uh: Double,
        locale: Locale,
        short: Boolean = false,
    ): String = of(uh, locale) + (if (short) "/h" else "u/h")
}
