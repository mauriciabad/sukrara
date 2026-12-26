// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import UserNotifications

extension WatchModel {
    /// Whose alerts these are, by the iPhone's last word.
    var alertsOf: String? { bell?.whose }
    var bell: WatchBell? { post.bell }

    /// An answer to an alert goes to the iPhone, and its page says what becomes of it.
    func answer(_ what: WatchAct.What, whose: String?) {
        sheet = .answer(post.press(what, whose: whose), what, whose: whose)
    }

    /// A button under an alert, or a tap on it. Never its dismissal: whoever sweeps it off, perhaps asleep, has answered nothing.
    func pressed(_ action: String, on note: WristNote) {
        guard let side = note.side else { return }
        let whose = note.whose(bell)
        looksBack = false
        page = .overview
        sheet = nil
        showsBell = false
        defer { asked = nil }
        switch action {
        case WristNote.Answer.less.id: answer(.repeatLess(side), whose: whose)
        case WristNote.Answer.usual.id: answer(.repeatAsUsual(side), whose: whose)
        case WristNote.Answer.mute.id: sheet = .lengths(side, whose: whose)
        case WristNote.Answer.treatment.id:
            hears(side, whose: whose)
            // the form is for the log that the pages show: an alert about somebody else's glucose opens none
            if message != nil, whose == nil || whose == self.whose {
                sheet = .log(side == .low || side == .fallingFast ? .carbs : .rapid)
            }
        case UNNotificationDefaultActionIdentifier:
            hears(side, whose: whose)
            sheet = asked
        default: break
        }
    }

    /// Somebody is there: the iPhone's alarm falls silent, as when its notification is opened there. The alert goes on.
    func hears(_ side: WatchAct.Side, whose: String?) { _ = post.press(.heard(side), whose: whose) }
}
