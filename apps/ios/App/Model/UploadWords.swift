// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How home and the pages of the uploads word them (App/Texts/Sending.xcstrings).
extension Words {
    static func title(_ note: UploadNote) -> String {
        switch note.what {
        case .behind: String(localized: "\(note.place.name) isn't getting your glucose", table: "Sending")
        case .waits: String(localized: "Earlier glucose not sent to \(note.place.name)", table: "Sending")
        }
    }

    static func line(_ note: UploadNote, now: Date, calendar: Calendar = .current) -> String {
        switch note.what {
        case .behind(let since):
            String(localized: "Nothing since \(dayAndTime(since, now: now, calendar: calendar)).", table: "Sending")
        case .waits:
            String(localized: "Another app or phone may have sent it already. You decide.", table: "Sending")
        }
    }
}
