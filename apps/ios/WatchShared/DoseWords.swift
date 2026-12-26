// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// A treatment in the watch's words.
enum WatchWords {
    /// "3.5u", "40g".
    static func amount(_ kind: Treatment.Kind, _ amount: Double) -> String {
        GlucoseCard.amount(GraphMark(t: 0, k: kind.rawValue, a: amount)) ?? ""
    }

    /// "3.5u rapid insulin".
    static func whole(_ entry: WatchAct.Entry) -> String {
        let amount = amount(entry.k, entry.a)
        return switch entry.k {
        case .rapid: String(localized: "\(amount) rapid insulin")
        case .long: String(localized: "\(amount) long-acting insulin")
        default: String(localized: "\(amount) carbs")
        }
    }

    /// "1h 6m ago", "now".
    static func ago(_ t: TimeInterval, now: TimeInterval) -> String {
        let minutes = Int(max(0, now - t) / 60)
        return minutes < 1 ? String(localized: "now") : String(localized: "\(Durations.compact(minutes, .current)) ago")
    }

    /// Whose log is open, where something is logged; nil = one's own.
    static func log(of name: String?) -> String? { name.map { String(localized: "\($0)'s log") } }

    /// The last question before a dose is saved.
    struct Sure: Equatable {
        /// "Already logged: 3.5u, 6m ago"; nil = nothing like it was.
        var before: String?
        /// All of what the button saves, "3.5u long-acting insulin", and when it was, "Now" or its time.
        var what: String
        var when: String
        /// "Ana's log".
        var log: String?
        /// "Log Another 3.5u".
        var button: String
    }

    /// `near`: what is there of the kind already. `isNow`: the moment of the press counts.
    static func sure(_ new: WatchAct.Entry, isNow: Bool, near: GraphMark?, name: String?, now: TimeInterval) -> Sure {
        let amount = amount(new.k, new.a)
        return Sure(
            before: near.map {
                String(localized: "Already logged: \(self.amount(new.k, $0.a)), \(ago($0.t, now: now))")
            },
            what: whole(new),
            when: isNow ? String(localized: "Now") : GlucoseCard.spokenTime(TimeInterval(new.t), now: now),
            log: log(of: name),
            button: near == nil ? String(localized: "Log \(amount)") : String(localized: "Log Another \(amount)"))
    }
}
