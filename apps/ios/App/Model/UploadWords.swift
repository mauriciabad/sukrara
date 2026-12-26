// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How home and the pages of the uploads word them (App/Texts/Sending.xcstrings).
extension Words {
    static func title(_ note: UploadNote) -> String {
        switch note.what {
        case .behind: String(localized: .sending("\(note.place.name) isn't getting your glucose"))
        case .waits: String(localized: .sending("Earlier glucose not sent to \(note.place.name)"))
        case .stopped: String(localized: .sending("The Libre app stopped sending your glucose"))
        }
    }

    static func line(_ note: UploadNote, now: Date, calendar: Calendar = .current) -> String {
        switch note.what {
        case .behind(let since):
            String(localized: .sending("Nothing since \(dayAndTime(since, now: now, calendar: calendar))."))
        case .waits:
            String(localized: .sending("Another app or phone may have sent it already. You decide."))
        case .stopped(let since):
            String(
                localized: .sending("Since \(dayAndTime(since, now: now, calendar: calendar)). Sign in to it again."))
        }
    }
}
