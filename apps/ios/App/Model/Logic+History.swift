// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraAlerts
import SukraraCore
import SukraraGraph

// Its part of the door, for the screens `model.doors.history`: the states they show are stored in `HistoryDoor`, what a person can do is a function of
// `HistoryAsks`. Its words: `Text(.history("…"))`, `String(localized: .history("…"))`, English and Spanish in Texts/History.xcstrings.

/// History and past alerts: what the screens see.
@Observable
final class HistoryDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any HistoryAsks)?

    /// Settings › Alerts › Last 24 Hours.
    var pastAlerts: PastAlerts?
    /// The sensor's end in the calendar.
    var sensorCalendar: SensorCalendar?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`): a night and a morning of alerts, and a calendar that keeps nothing.
        func show(_ scene: DebugScene) {
            func file(_ name: String) -> URL {
                .temporaryDirectory.appending(path: "\(name)-\(UUID().uuidString).json")
            }
            let past = PastAlerts(file("past"), clock: SystemClock())
            func ago(_ minutes: Double) -> Date { .now.addingTimeInterval(-minutes * 60) }
            for note in [
                AlertNote(.fired, .high, at: ago(1290), mgdl: 214),
                AlertNote(.muted, .high, at: ago(1288), minutes: 60),
                AlertNote(.back, .high, at: ago(1170)), AlertNote(.fired, .low, at: ago(520), mgdl: 66),
                AlertNote(.fired, .veryLow, at: ago(511), mgdl: 52), AlertNote(.remindLess, .low, at: ago(509)),
                AlertNote(.cleared, .veryLow, at: ago(494)), AlertNote(.fired, .noData, at: ago(300)),
                AlertNote(.allMuted, at: ago(298), minutes: 120), AlertNote(.allBack, at: ago(178)),
                AlertNote(.fired, .risingFast, at: ago(95), mgdl: 162),
            ] { past.add(note) }
            pastAlerts = scene == .newSensor ? PastAlerts(file("none"), clock: SystemClock()) : past
            let calendar = SensorCalendar(file("calendar"), calendar: NoCalendar(), clock: SystemClock())
            let now = Date.now.timeIntervalSince1970
            calendar.sensor(SensorInfo(start: now - 5 * 86_400, end: now + 9 * 86_400, warmupEnd: now - 4.9 * 86_400))
            sensorCalendar = calendar
        }
    #endif
}

/// What a person can ask of it.
protocol HistoryAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func history(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "History")
    }
}
