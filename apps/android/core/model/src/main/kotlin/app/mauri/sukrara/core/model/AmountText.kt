// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.core.model

import app.mauri.sukrara.core.platform.Locale
import app.mauri.sukrara.core.platform.decimalSeparator
import app.mauri.sukrara.core.platform.roundHalfUp
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A treatment amount as the person reads it (contracts/treatments/amounts.json, the Mac's AmountText.swift the same):
 * insulin exactly as dosed, to the 0.001 u a pump doses in (a MiniMed's 0.025 u steps: "1.95", "1.725", "0.025"),
 * trailing zeros dropped ("2", "2.5"), with the language's decimal separator (Spanish "1,95"), like [GlucoseUnit.text];
 * never rounded to fewer decimals. A stored float's noise goes first (1.9500000476 → "1.95"). Carbs are whole grams
 * ([grams]). The card, its labels, its rings and every list, sheet and dialog that names an amount write it through
 * here; the wire formats (Nightscout, LibreView, the exports) keep their point.
 */
object AmountText {
    fun of(
        a: Double,
        locale: Locale,
    ): String = exact(a, decimalSeparator(locale))

    /** [a] to 0.001, trailing zeros dropped, [sep] between the whole part and the decimals: "1.95", "12", "0.025". */
    fun exact(
        a: Double,
        sep: Char = '.',
    ): String {
        val m = (abs(a) * 1000.0).roundHalfUp()
        val sign = if (a < 0 && m > 0) "-" else ""
        val frac = (m % 1000).toString().padStart(3, '0').trimEnd('0')
        return sign + (m / 1000) + (if (frac.isEmpty()) "" else "$sep$frac")
    }

    /** Insulin units as the card writes them: "4.5u", "1,95u", "12u". */
    fun units(
        a: Double,
        locale: Locale,
    ): String = of(a, locale) + "u"

    /** Carbs as the card writes them: whole grams, "30" (a fraction rounds: 12.5 → "13"). */
    fun grams(a: Double): String = a.roundToInt().toString()
}
