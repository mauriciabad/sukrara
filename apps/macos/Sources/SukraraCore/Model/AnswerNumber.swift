// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A number in an online source's answer: every source's JSON is read through here (contracts/sources, Android's
/// `AnswerNumber`).
public enum AnswerNumber {
    /// No time (in ms), amount or glucose is this large. A smaller one fits an `Int`, also in thousandths or as hours in
    /// seconds: `Int(_:)` ends the app on a number it can't hold, and the same answer would come again after the restart.
    static let absurd = 1e15

    /// `v` when it is a JSON number, never a boolean; nil also for an absurd one.
    public static func of(_ v: Any?) -> Double? {
        guard let n = v as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() else { return nil }
        return sane(n.doubleValue)
    }

    /// `d`, nil when it is absurd (NaN and the infinite too).
    public static func sane(_ d: Double) -> Double? { abs(d) < absurd ? d : nil }
}
