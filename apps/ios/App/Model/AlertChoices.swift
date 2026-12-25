// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// What an alert does when its time comes, for the pages that say what rings. The rules and the notifier decide it.
nonisolated enum Reach: Equatable, Sendable {
    case off
    /// The system's alarm: over and over until it is stopped, in silent mode and a Focus too.
    case alarm
    /// A notification that sounds once.
    case notification
    /// *No Sound*: it only shows, for an alarm always sounds.
    case silent
}

nonisolated extension AlertSettings {
    /// `alarmsAllowed`: iOS lets Sukrara ring alarms.
    func reach(_ kind: AlertKind, atNight: Bool, alarmsAllowed: Bool) -> Reach {
        let rule = atNight && night.on ? night[kind] : self[kind]
        guard on, rule.on else { return .off }
        if soundPack(for: kind) == "none" { return .silent }
        return rule.alarm && alarmsAllowed ? .alarm : .notification
    }
}

nonisolated extension NightSettings {
    /// They begin when they end: never on.
    var isNever: Bool { from == to }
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
