// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// The lines of Settings › Alerts › Last 24 Hours.
nonisolated enum PastAlertWords {
    /// "Low · 66 mg/dL", "Low muted for 30 min", "All alerts muted until you turn it off".
    static func line(_ note: AlertNote, _ unit: GlucoseUnit, _ them: Followed) -> String {
        let name = note.kind.map(Words.alert) ?? ""
        return switch note.what {
        case .fired:
            [name, note.mgdl.map { value($0, unit) }].compactMap(\.self).joined(separator: " · ")
        case .cleared: String(localized: "\(name): over", table: "History")
        case .muted:
            String(localized: "\(side(note)) muted for \(Durations.text(note.minutes ?? 0))", table: "History")
        case .unmuted: String(localized: "\(side(note)) unmuted", table: "History")
        case .remindLess: String(localized: "\(side(note)) repeat less", table: "History")
        case .remindAsUsual: String(localized: "\(side(note)) repeat as usual", table: "History")
        case .back: String(localized: "Back in range: \(side(note)) as usual", table: "History")
        case .allMuted:
            note.minutes.map { String(localized: "All alerts muted for \(Durations.text($0))", table: "History") }
                ?? String(localized: "All alerts muted until you turn it off", table: "History")
        case .allUnmuted: String(localized: "All alerts unmuted", table: "History")
        case .allBack: String(localized: "Mute over: all alerts on again", table: "History")
        case .escalated where note.isTheirs:
            String(localized: "\(name): no answer on \(phone(them))", table: "History")
        case .answered where note.isTheirs:
            String(localized: "\(name): answered on \(phone(them))", table: "History")
        case .escalated:
            String(
                localized: "\(name): no answer for \(Durations.text(note.minutes ?? 0)), your followers were told",
                table: "History")
        case .answered: String(localized: "\(name): answered, your followers were told", table: "History")
        }
    }

    /// "Ana's phone", "your other phone".
    private static func phone(_ them: Followed) -> String {
        guard them.whose == .theirs else { return String(localized: "your other phone", table: "History") }
        return them.name.map { String(localized: "\($0)'s phone", table: "History") }
            ?? String(localized: "their phone", table: "History")
    }

    /// The alerts a Mute is about, as the bell's blocks name them.
    private static func side(_ note: AlertNote) -> String {
        guard let side = note.kind?.side, side != .noData else {
            return String(localized: "No readings alerts", table: "History")
        }
        return MuteCopy.sideName(side)
    }

    private static func value(_ mgdl: Double, _ unit: GlucoseUnit) -> String {
        "\(Freshness.valueText(Int(mgdl.rounded()), unit: unit)) \(unit.symbol)"
    }

    /// "4 alerts", "No alerts": the row that leads there.
    static func summary(_ notes: [AlertNote]) -> String {
        let count = notes.count { $0.what == .fired || ($0.what == .escalated && $0.isTheirs) }
        return count == 0
            ? String(localized: "No alerts", table: "History") : String(localized: "\(count) alerts", table: "History")
    }
}
