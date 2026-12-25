// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Active insulin and rates as written (contracts/pump/README.md "Amounts"; cases/amounts.json; Android's PumpAmount
/// the same): 2 decimals under 1, 1 from 1 (0.25, 2.4, 12.6), half away from zero after a stored float's noise goes,
/// trailing zeros dropped, the source's minus as "−" and never on 0. Doses stay exact through `AmountText`.
public enum PumpAmount {
    public static let minus = "−"

    /// The bare number, `separator` between whole and decimals: "0.25", "2.4", "0", "−0.3".
    public static func number(_ a: Double, separator: String = ".") -> String {
        let m = min(Int64(clamping: (abs(a) * 1000).rounded()), .max - 50)  // room for the rounding below
        let hundredths = (m + 5) / 10
        let text: String
        if hundredths < 100 {
            if hundredths == 0 { return "0" }
            var frac = String(hundredths % 100)
            if frac.count < 2 { frac = "0" + frac }
            while frac.last == "0" { frac.removeLast() }
            text = "0" + separator + frac
        } else {
            let tenths = (m + 50) / 100
            text = String(tenths / 10) + (tenths % 10 == 0 ? "" : separator + String(tenths % 10))
        }
        return (a < 0 ? minus : "") + text
    }

    public static func of(_ a: Double, locale: Locale) -> String {
        number(a, separator: locale.decimalSeparator ?? ".")
    }

    /// Active insulin with its unit: "2.4u".
    public static func units(_ a: Double, locale: Locale) -> String { of(a, locale: locale) + "u" }

    /// A rate: "0.57u/h", or `short` "0.57/h" when room is short.
    public static func rate(_ uh: Double, locale: Locale, short: Bool = false) -> String {
        of(uh, locale: locale) + (short ? "/h" : "u/h")
    }
}
