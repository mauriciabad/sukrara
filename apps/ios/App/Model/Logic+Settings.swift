// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.settings`: the states they show are stored in `SettingsDoor`, what a person can do is a function of
// `SettingsAsks`. Its words: `Text(.settings("…"))`, `String(localized: .settings("…"))`, English and Spanish in Texts/Settings.xcstrings.

/// Settings, first start, help: what the screens see.
@Observable
final class SettingsDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any SettingsAsks)?

    fileprivate(set) var kept = KeptSettings()
    /// The file was read: until then nobody is asked anything.
    fileprivate(set) var isKnown = false

    /// The last crash iOS told of.
    fileprivate(set) var crash: CrashRecord?

    func tell(crash: CrashRecord?) { self.crash = crash }

    /// Home says it for a day, once.
    func crashOnHome(at now: Date) -> CrashRecord? {
        guard isKnown, let crash, kept.crashSeen.map({ $0 < crash.at }) ?? true,
            (0..<24 * 3600).contains(now.timeIntervalSince(crash.at))
        else { return nil }
        return crash
    }

    /// What is known of a sensor whose source doesn't say all of it.
    fileprivate(set) var sensor = SensorChoices()

    func tell(_ sensor: SensorChoices) { self.sensor = sensor }

    /// Of a made-up scene it only shows.
    func set(sensor change: (inout SensorChoices) -> Void) async -> Answer {
        if let hub { return await hub.set(sensor: change) }
        change(&sensor)
        return .success(())
    }

    func tell(_ kept: KeptSettings) {
        self.kept = kept
        isKnown = true
    }

    /// Changed at once, and stored; a made-up scene only shows it.
    private func change(_ change: (inout KeptSettings) -> Void) {
        var new = kept
        change(&new)
        guard new != kept else { return }
        kept = new
        hub?.keep(new)
    }

    func confirmLevels(at now: Date) { change { $0.levelsConfirmed = now } }
    /// Home asks again tomorrow; Settings keeps the row.
    func askLater(at now: Date) { change { $0.asksAgain = now.addingTimeInterval(24 * 3600) } }
    func close(_ item: SetUpItem) { if item.canClose { change { $0.closed.insert(item.rawValue) } } }
    func bringBack(_ item: SetUpItem) { change { $0.closed.remove(item.rawValue) } }
    func sawCrash() { if let crash { change { $0.crashSeen = crash.at } } }
    func searched(_ text: String) { change { $0.searched(text) } }
    func forgetSearches() { change { $0.searches = [] } }

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {
            var kept = KeptSettings()
            for text in [String(localized: .settings("night")), "mmol"] { kept.searched(text) }
            tell(kept)
        }
    #endif
}

/// What a person can ask of it.
protocol SettingsAsks: AnyObject {
    func keep(_ kept: KeptSettings)
    /// Looks at the relays again now, for your followers.
    func reconnect()
    /// How long the sensor lasts, or when it started: kept first, then everything goes by it.
    func set(sensor change: (inout SensorChoices) -> Void) async -> Answer
    func stored() async -> StoredHere
}

/// What this iPhone keeps of the glucose it shows.
nonisolated struct StoredHere: Equatable, Sendable {
    var readings = 0
    /// The oldest one's day.
    var since: Date?
}

nonisolated extension LocalizedStringResource {
    static func settings(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Settings")
    }
}
