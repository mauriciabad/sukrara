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
    /// `alarmsAllowed`: iOS lets Sukrara ring alarms.
    func reach(_ kind: AlertKind, atNight: Bool, alarmsAllowed: Bool) -> Reach {
        let rule = atNight && night.applies ? night[kind] : self[kind]
        guard on, rule.on else { return .off }
        if soundPack(for: kind) == "none" { return .silent }
        return rule.alarm && alarmsAllowed ? .alarm : .notification
    }
}

/// A change after which a very low could go unheard, or that no readings come: asked before it holds (the owner,
/// 2026-12-25). As Android does, and the iPhone also at night and before *No Sound* for a very low.
nonisolated enum Quieter: Equatable, Sendable {
    /// The switch of all alerts.
    case allOff
    case off(AlertKind, atNight: Bool)
    /// It no longer rings like an alarm.
    case noAlarm(AlertKind, atNight: Bool)
    /// *No Sound* for a very low. `byPack`: chosen for all the alerts without a sound of their own, and it has none.
    case noSound(byPack: Bool)
    /// *Night Alerts* off, and by day a very low is quieter: what it does at night then.
    case nightOff(Reach)
}

nonisolated extension AlertSettings {
    /// What gets so much quieter with `new` that it is asked first; nil = nothing does. What was quiet already is never
    /// asked again.
    func quieter(_ new: AlertSettings, alarmsAllowed: Bool) -> Quieter? {
        if on, !new.on { return .allOff }
        func isQuieter(_ kind: AlertKind, _ atNight: Bool) -> Bool {
            new.reach(kind, atNight: atNight, alarmsAllowed: alarmsAllowed)
                < reach(kind, atNight: atNight, alarmsAllowed: alarmsAllowed)
        }
        if new.silencesVeryLow, !silencesVeryLow, isQuieter(.veryLow, false) || isQuieter(.veryLow, true) {
            return .noSound(byPack: new.sounds.kinds[AlertKind.veryLow.rawValue] == nil)
        }
        if night.applies, !new.night.on, isQuieter(.veryLow, true) {
            return .nightOff(new.reach(.veryLow, atNight: true, alarmsAllowed: alarmsAllowed))
        }
        for kind in [AlertKind.veryLow, .noData] {
            for atNight in [false, true] where isQuieter(kind, atNight) {
                let (before, after) = atNight ? (night[kind], new.night[kind]) : (self[kind], new[kind])
                if before.on, !after.on { return .off(kind, atNight: atNight) }
                if before.alarm, !after.alarm { return .noAlarm(kind, atNight: atNight) }
            }
        }
        return nil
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
    /// *No Sound* is in force for a very low, by its own choice or the pack's: said where it is chosen.
    var silencesVeryLow: Bool { soundPack(for: .veryLow) == "none" }

    /// *Night Alerts* turned on or off. While nothing was set for the night yet, it begins as the day is: that a low rings
    /// like an alarm, chosen at the first start, must not be lost by it, nor a high ring that was put higher by day.
    mutating func turnNight(on: Bool) {
        if on, !night.on { night = nightOrDay }
        night.on = on
    }

    /// The night, its rules as the day's while nothing was set for it here. A follower's too: the wearer's night may be on
    /// though this iPhone never had one, and what is each device's own at night (*Ring Like an Alarm*, *No Readings*) must
    /// not be other than what was chosen here.
    var nightOrDay: NightSettings {
        guard night.rules == NightSettings().rules else { return night }
        var night = night
        night.rules = rules
        return night
    }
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
