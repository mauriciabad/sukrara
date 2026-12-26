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
        case .cleared: String(localized: .history("\(name): over"))
        case .muted:
            String(localized: .history("\(side(note)) muted for \(Durations.text(note.minutes ?? 0))"))
        case .unmuted: String(localized: .history("\(side(note)) unmuted"))
        case .remindLess: String(localized: .history("\(side(note)) repeat less"))
        case .remindAsUsual: String(localized: .history("\(side(note)) repeat as usual"))
        case .back: String(localized: .history("Back in range: \(side(note)) as usual"))
        case .allMuted:
            note.minutes.map { String(localized: .history("All alerts muted for \(Durations.text($0))")) }
                ?? String(localized: .history("All alerts muted until you turn it off"))
        case .allUnmuted: String(localized: .history("All alerts unmuted"))
        case .allBack: String(localized: .history("Mute over: all alerts on again"))
        case .escalated where note.isTheirs:
            String(localized: .history("\(name): no answer on \(phone(them))"))
        case .answered where note.isTheirs:
            String(localized: .history("\(name): answered on \(phone(them))"))
        case .escalated:
            String(
                localized: .history(
                    "\(name): no answer for \(Durations.text(note.minutes ?? 0)), your followers were told"))
        case .answered: String(localized: .history("\(name): answered, your followers were told"))
        }
    }

    /// "Ana's phone", "your other phone".
    private static func phone(_ them: Followed) -> String {
        guard them.whose == .theirs else { return String(localized: .history("your other phone")) }
        return them.name.map { String(localized: .history("\($0)'s phone")) }
            ?? String(localized: .history("their phone"))
    }

    /// The alerts a Mute is about, as the bell's blocks name them.
    private static func side(_ note: AlertNote) -> String {
        guard let side = note.kind?.side, side != .noData else {
            return String(localized: .history("No readings alerts"))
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
            ? String(localized: .history("No alerts")) : String(localized: .history("\(count) alerts"))
    }
}
