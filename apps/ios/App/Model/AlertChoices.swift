// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// What an alert does when its time comes, for the pages that say what rings. The rules and the notifier decide it.
/// From the quietest up.
nonisolated enum Reach: Comparable, Sendable {
    case off
    /// *No Sound*: it only shows, for an alarm always sounds.
    case silent
    /// A notification that sounds once.
    case notification
    /// The system's alarm: over and over until it is stopped, in silent mode and a Focus too.
    case alarm
}

nonisolated extension AlertSettings {
    /// `alarmsAllowed`: iOS lets Sukrara ring alarms. `preset`: what *Where Alerts Ring* does now (`AppModel.ringPreset`).
    func reach(_ kind: AlertKind, atNight: Bool, alarmsAllowed: Bool, by preset: RingPreset = .asSet) -> Reach {
        let rule = atNight && night.applies ? night[kind] : self[kind]
        guard on, rule.on else { return .off }
        if soundPack(for: kind) == "none" { return .silent }
        let isSoftened = !RingPreset.safetyNet.contains(kind)
        if isSoftened, preset == .quiet { return .silent }
        return rule.alarm && alarmsAllowed && !(isSoftened && preset == .beside) ? .alarm : .notification
    }
}

nonisolated extension AlertSettings {
    /// The rules to try `kind` by: without a sound when only the pump rings for it now.
    func asItComes(_ kind: AlertKind, by preset: RingPreset) -> AlertSettings {
        guard preset == .quiet, !RingPreset.safetyNet.contains(kind) else { return self }
        var rules = self
        rules.sounds.kinds[kind.rawValue] = "none"
        return rules
    }
}

/// Between which levels one alert's must stay: over the alert below it and under the one above it, on or off (Android's
/// `BandOrder`). nil = there is none on that side.
nonisolated struct LevelRoom: Equatable, Sendable {
    var over: Double?
    var under: Double?

    func has(_ level: Double) -> Bool { level > over ?? -.infinity && level < under ?? .infinity }
}

nonisolated extension AlertSettings {
    /// The alerts by a level of glucose, lowest first.
    static let levelOrder: [AlertKind] = [.veryLow, .low, .high, .veryHigh, .extremelyHigh]

    /// The room `kind` has among the levels of the day, or of the night.
    func room(_ kind: AlertKind, atNight: Bool) -> LevelRoom {
        guard let i = Self.levelOrder.firstIndex(of: kind) else { return LevelRoom() }
        func level(_ i: Int) -> Double? {
            guard Self.levelOrder.indices.contains(i) else { return nil }
            return (atNight ? night[Self.levelOrder[i]] : self[Self.levelOrder[i]]).threshold
        }
        return LevelRoom(over: level(i - 1), under: level(i + 1))
    }
}

nonisolated extension AlertSettings {
    /// `kind`'s rule by day, or the one of the night: a first change there makes it a night of its own (SPEC §1 "The first
    /// night").
    subscript(kind: AlertKind, atNight atNight: Bool) -> AlertRule {
        get { atNight ? nightOrDay[kind] : self[kind] }
        set { if atNight { changeNight(kind) { $0 = newValue } } else { self[kind] = newValue } }
    }
}

nonisolated extension AlertSettings {
    /// *No Sound* is in force for a very low, by its own choice or the pack's: said where it is chosen.
    var silencesVeryLow: Bool { soundPack(for: .veryLow) == "none" }
}

nonisolated extension NightSettings {
    /// They begin when they end: never on.
    var isNever: Bool { from == to }
    /// The night has rules of its own.
    var applies: Bool { on && !isNever }
}

/// The four *Automatic Mutes*: an alert stays quiet by itself when the person has already done something about it, or
/// glucose is on its way back.
nonisolated enum AutomaticMute: String, CaseIterable, Hashable, Sendable {
    case afterInsulin, afterCarbs, fallingHigh, risingLow

    var rule: WritableKeyPath<AlertSettings, QuietRule> & Sendable {
        switch self {
        case .afterInsulin: \.muteAfterInsulin
        case .afterCarbs: \.muteAfterCarbs
        case .fallingHigh: \.muteFallingHigh
        case .risingLow: \.muteRisingLow
        }
    }

    var minutes: NumberSpec {
        switch self {
        case .afterInsulin: SettingsSpec.muteInsulin
        case .afterCarbs: SettingsSpec.muteCarbs
        case .fallingHigh: SettingsSpec.muteFalling
        case .risingLow: SettingsSpec.muteRising
        }
    }

    /// Its minutes are how soon glucose must be back, not how long it is quiet.
    var goesByTrend: Bool { self == .fallingHigh || self == .risingLow }
}

/// A sound that can be chosen: a pack, *System Sound* or *No Sound*, in the other apps' order.
enum SoundChoice {
    static var all: [String] { SettingsSpec.options["soundPack"] ?? [] }
    /// Whether Sukrara has it to play; iOS alone knows its own.
    static func isOurs(_ choice: String) -> Bool { AlertSoundSettings.packs.contains(choice) }

    /// The file of the bundle that `choice` would ring for `kind`: with *Different Sound Each Time* another than `last`.
    static func file(
        _ choice: String, _ kind: AlertKind, shuffles: Bool, last: Int?, using rng: inout some RandomNumberGenerator
    ) -> String? {
        var settings = AlertSettings()
        settings.sounds = AlertSoundSettings(pack: choice, shuffle: shuffles)
        guard case .pack(let name) = SoundLibrary.pick(kind, settings, last: last, using: &rng) else { return nil }
        return name
    }
}

nonisolated extension AlertKind {
    /// As Settings › Alerts lists them: the levels from the top down, the trend, the readings.
    static let asListed: [AlertKind] = [
        .extremelyHigh, .veryHigh, .high, .low, .veryLow, .risingFast, .fallingFast, .noData,
    ]
}
