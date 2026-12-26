// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The words for the alerts on the watch: the iPhone's own, with the time something ends and not how long is left, for the iPhone's word
/// may be from a while ago.
enum BellWords {
    /// The alert that is up.
    static func alert(_ kind: String) -> String {
        switch kind {
        case "very_low": String(localized: "Very Low")
        case "low": String(localized: "Low")
        case "high": String(localized: "High")
        case "very_high": String(localized: "Very High")
        case "extremely_high": String(localized: "Extremely High")
        case "falling_fast": String(localized: "Falling Fast")
        case "rising_fast": String(localized: "Rising Fast")
        default: String(localized: "No Readings")
        }
    }

    static func side(_ side: WatchAct.Side) -> String {
        switch side {
        case .low: String(localized: "Lows")
        case .high: String(localized: "Highs")
        case .fallingFast: String(localized: "Falling Fast")
        case .risingFast: String(localized: "Rising Fast")
        case .noData: String(localized: "No Readings")
        case .all: String(localized: "Alerts")
        }
    }

    static func mute(_ side: WatchAct.Side) -> String {
        switch side {
        case .low: String(localized: "Mute Lows")
        case .high: String(localized: "Mute Highs")
        case .fallingFast: String(localized: "Mute Falling Fast")
        case .risingFast: String(localized: "Mute Rising Fast")
        case .noData: String(localized: "Mute No Readings")
        case .all: String(localized: "Mute Alerts")
        }
    }

    static func muted(_ side: WatchAct.Side) -> String {
        switch side {
        case .low: String(localized: "Lows muted")
        case .high: String(localized: "Highs muted")
        case .fallingFast: String(localized: "Falling fast muted")
        case .risingFast: String(localized: "Rising fast muted")
        case .noData: String(localized: "No readings muted")
        case .all: String(localized: "Alerts muted")
        }
    }

    static func until(_ end: TimeInterval) -> String {
        String(localized: "Until \(Clock.time(Date(timeIntervalSince1970: end)))")
    }

    static func until(_ mute: WatchBell.Muted) -> String {
        switch mute {
        case .until(let end): until(end)
        case .untilTurnedOff: String(localized: "Until you turn it off")
        }
    }

    static func quiet(_ why: WatchBell.Side.Why) -> String {
        switch why {
        case .muted(let end): until(end)
        case .afterCarbs(let end):
            String(localized: "After carbs, until \(Clock.time(Date(timeIntervalSince1970: end)))")
        case .afterInsulin(let end):
            String(localized: "After insulin, until \(Clock.time(Date(timeIntervalSince1970: end)))")
        case .comingBack: String(localized: "On the way back into range")
        }
    }

    static func repeats(_ minutes: Int) -> String {
        minutes > 0
            ? String(localized: "Repeats every \(Durations.text(minutes))") : String(localized: "Doesn't repeat")
    }

    static func length(_ minutes: Int) -> String {
        minutes == 0 ? String(localized: "Until You Turn It Off") : Durations.text(minutes)
    }

    static func refused(_ why: WatchSaid.Refusal) -> String {
        switch why {
        case .tooLate: String(localized: "Your iPhone didn't answer in time")
        case .changed: String(localized: "It was changed on your iPhone meanwhile")
        case .otherLog: String(localized: "Your iPhone shows another person's glucose now")
        default: String(localized: "Your iPhone couldn't do it")
        }
    }
}
