// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// An alert's level as its field has it, against the one in force. Kept only when the person is done typing: on the way
/// to 60, *No Readings* would pass through 6.
nonisolated struct TypedLevel: Equatable, Sendable {
    let kind: AlertKind
    let unit: GlucoseUnit
    /// The level in force, stored (mg/dL, or minutes).
    let level: Double
    var text: String

    /// The field opens with the level in it.
    init(_ kind: AlertKind, _ unit: GlucoseUnit, level: Double) {
        self.kind = kind
        self.unit = unit
        self.level = level
        text = Self.text(kind, unit, level)
    }

    static func text(_ kind: AlertKind, _ unit: GlucoseUnit, _ level: Double) -> String {
        Words.localNumber(AlertLimits.threshold(kind).text(level, unit))
    }

    /// The level that was typed; nil = it isn't one this alert accepts. Untouched, it is the one in force and not what
    /// its rounded number would give.
    var value: Double? {
        if text == Self.text(kind, unit, level) { return level }
        let spec = AlertLimits.threshold(kind)
        return spec.inUnit(unit).parse(text).map { spec.stored($0, unit) }
    }
}
