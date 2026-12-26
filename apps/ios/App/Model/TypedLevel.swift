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
    /// Between which others it must stay.
    let room: LevelRoom
    var text: String

    /// The field opens with the level in it.
    init(_ spec: NumberSpec, _ unit: GlucoseUnit, level: Double, room: LevelRoom = LevelRoom()) {
        self.spec = spec
        self.room = room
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
        return spec.inUnit(unit).parse(text).map { spec.stored($0, unit) }.flatMap { room.has($0) ? $0 : nil }
    }

    /// The round numbers that can be picked, stored.
    var presets: [Double] { spec.inUnit(unit).presets.map { spec.stored($0, unit) }.filter(room.has) }

    /// The least and the most that can be typed, in this unit. Where the others leave no room: what they would be alone.
    var limits: (min: Double, max: Double) {
        let shown = spec.inUnit(unit)
        func fits(_ value: Double) -> Bool { room.has(spec.stored(value, unit)) }
        let steps = Int(((shown.max - shown.min) / shown.step).rounded())
        let all = (0...max(0, steps)).lazy.map { shown.min + Double($0) * shown.step }
        guard let least = all.first(where: fits), let most = all.last(where: fits) else {
            return (shown.min, shown.max)
        }
        return (least, most)
    }

    /// The alerts next to it leave it less than it would have alone.
    var isNarrowed: Bool {
        let (shown, limits) = (spec.inUnit(unit), limits)
        return limits.min > shown.min + shown.step / 2 || limits.max < shown.max - shown.step / 2
    }
}
