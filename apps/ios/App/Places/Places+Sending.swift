// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// Its places on the screens, each a function or list of `Places` written here: rows of Settings, what the search finds, cards of home, steps of
// the first start, pages for `-page`. Example: `static func settings(_ model: AppModel) -> [SettingsRow] { [SettingsRow("sending", …)] }`.

/// Sending to LibreView, Nightscout and Tidepool: on the screens.
enum SendingPlaces: Places {
    static func home(_ model: AppModel, now: Date) -> [HomeCard] {
        let isAlerting = !model.alerts.active.isEmpty
        let door = model.doors.sending
        guard let note = UploadNote.first(model.uploadNotes, hidden: door.hidden, isAlerting: isAlerting) else {
            return []
        }
        return [HomeCard("upload") { UploadOnHome(note: note, now: now) }]
    }
}
