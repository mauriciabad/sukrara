// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

import Foundation
import SukraraCore

/// What the page and the row that leads to it say.
enum CareLinkDaysWords {
    static var title: LocalizedStringResource { .history("The Last 90 Days") }

    static func head(_ now: FillState) -> LocalizedStringResource {
        switch now.stage {
        case .running: .history("Coming back now")
        case .stopped: .history("Stopped")
        case .retrying: .history("CareLink didn't finish: it goes on by itself later")
        case .refused: .history("CareLink doesn't let Sukrara download them")
        case .fills where now.hasNothing: .history("CareLink has nothing from the last 90 days")
        case .fills: .history("Missing days come back by themselves")
        }
    }

    static func lines(_ now: FillState) -> [LocalizedStringResource] {
        var lines: [LocalizedStringResource] = []
        if now.days > 0, now.stage != .refused {
            lines.append(.history("\(now.daysDone) of \(now.days) days"))
        }
        switch now.stage {
        case .running: if let doing = doing(now) { lines.append(doing) }
        case .stopped: lines.append(.history("What came stays. Nothing more comes until you ask for it."))
        case .retrying:
            if let why = why(now.why) { lines.append(why) }
            if let at = now.nextTry { lines.append(.history("Again after \(Clock.dateTime(at)), or now.")) }
        case .refused: lines.append(.history("Download them on its site and choose the file here."))
        case .fills: break
        }
        if let since = now.since, now.stage != .refused {
            lines.append(.history("CareLink has your data from \(day(since))"))
        }
        return lines
    }

    /// The button that begins it, or goes on with it.
    static func ask(_ now: FillState) -> LocalizedStringResource? {
        switch now.stage {
        case .stopped: now.days > 0 ? .history("Continue") : .history("Bring Back 90 Days")
        case .retrying: .history("Try Now")
        case .fills, .running, .refused: nil
        }
    }

    private static func doing(_ now: FillState) -> LocalizedStringResource? {
        switch now.wait {
        case .internet: return .history("Waiting for the internet…")
        case .busy: return .history("CareLink is busy: again in a moment")
        case .preparing, nil:
            guard let asked = now.asked else { return nil }
            let (from, to) = (day(asked.lowerBound), day(asked.upperBound))
            return now.wait == .preparing
                ? .history("CareLink is preparing \(from) – \(to)…") : .history("Asking CareLink for \(from) – \(to)")
        }
    }

    private static func why(_ refusal: ImportRefusal?) -> LocalizedStringResource? {
        switch refusal {
        case .offline: .history("There was no internet.")
        case .notStored: .history("There was no room for them on this iPhone.")
        case .unavailable: .history("CareLink isn't answering, or took too long.")
        default: nil
        }
    }

    private static func day(_ date: Date) -> String { date.formatted(.dateTime.day().month(.abbreviated)) }
}
