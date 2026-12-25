// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A treatment amount as the person reads it (contracts/treatments/amounts.json, Android's AmountText.kt the same):
/// insulin exactly as dosed, to the 0.001 u a pump doses in (a MiniMed's 0.025 u steps: "1.95", "1.725", "0.025"),
/// trailing zeros dropped ("2", "2.5"), with the language's decimal separator (Spanish "1,95"), like
/// `GlucoseUnit.format`; never rounded to fewer decimals. A stored float's noise goes first (1.9500000476 → "1.95").
/// Carbs are whole grams (`grams`). The card, its labels, its rings and the treatment windows write an amount through
/// here; the wire formats keep their point.
public enum AmountText {
    public static func of(_ a: Double, locale: Locale) -> String {
        exact(a, separator: locale.decimalSeparator ?? ".")
    }

    /// `a` to 0.001, trailing zeros dropped, `separator` between the whole part and the decimals: "1.95", "12", "0.025".
    public static func exact(_ a: Double, separator: String = ".") -> String {
        let m = Int64(clamping: (abs(a) * 1000).rounded())
        let sign = a < 0 && m > 0 ? "-" : ""
        var frac = String(m % 1000)
        frac = String(repeating: "0", count: 3 - frac.count) + frac
        while frac.last == "0" { frac.removeLast() }
        return sign + String(m / 1000) + (frac.isEmpty ? "" : separator + frac)
    }

    /// Insulin units as the card writes them: "4.5u", "1,95u", "12u".
    public static func units(_ a: Double, locale: Locale) -> String { of(a, locale: locale) + "u" }

    /// Carbs as the card writes them: whole grams, "30" (a fraction rounds: 12.5 → "13").
    public static func grams(_ a: Double) -> String { String(Int(clamping: a.rounded())) }
}
