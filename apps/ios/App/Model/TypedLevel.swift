// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// An alert's level, or another number of its settings, as its field has it, against the one in force. Kept only when the
/// person is done typing: on the way to 60, *No Readings* would pass through 6.
nonisolated struct TypedLevel: Equatable, Sendable {
    let spec: NumberSpec
    let unit: GlucoseUnit
    /// The level in force, stored (mg/dL, or minutes).
    let level: Double
    var text: String

    /// The field opens with the level in it.
    init(_ spec: NumberSpec, _ unit: GlucoseUnit, level: Double) {
        self.spec = spec
        self.unit = unit
        self.level = level
        text = Self.text(spec, unit, level)
    }

    init(_ kind: AlertKind, _ unit: GlucoseUnit, level: Double) {
        self.init(AlertLimits.threshold(kind), unit, level: level)
    }

    static func text(_ spec: NumberSpec, _ unit: GlucoseUnit, _ level: Double) -> String {
        Words.localNumber(spec.text(level, unit))
    }

    /// The level that was typed; nil = it isn't one this alert accepts. Untouched, it is the one in force and not what
    /// its rounded number would give.
    var value: Double? {
        if text == Self.text(spec, unit, level) { return level }
        return spec.inUnit(unit).parse(text).map { spec.stored($0, unit) }
    }
}
