// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import UserNotifications

/// What is asked or said over the pages.
nonisolated enum WatchSheet: Identifiable, Equatable, Sendable {
    /// *Mute* asks how long.
    case lengths(WatchAct.Side)
    /// An answer to an alert was pressed: what becomes of it. nil = this watch couldn't keep it.
    case answer(String?, WatchAct.What)

    var id: String {
        switch self {
        case .lengths(let side): "lengths \(side.rawValue)"
        case .answer(let id, _): "answer \(id ?? "")"
        }
    }
}

extension WatchModel {
    /// Whose alerts these are, by the iPhone's last word.
    var alertsOf: String? { bell?.whose }
    var bell: WatchBell? { post.bell }

    /// An answer to an alert goes to the iPhone, and its page says what becomes of it.
    func answer(_ what: WatchAct.What, whose: String?) {
        sheet = .answer(post.press(what, whose: whose), what)
    }

    /// A button under an alert, or a tap on it. Never its dismissal: whoever sweeps it off, perhaps asleep, has answered nothing.
    func pressed(_ action: String, on note: WristNote) {
        guard let side = note.side else { return }
        let whose = note.alert?.whose ?? alertsOf
        looksBack = false
        page = .overview
        sheet = nil
        showsBell = false
        switch action {
        case WristNote.Name.less: answer(.repeatLess(side), whose: whose)
        case WristNote.Name.usual: answer(.repeatAsUsual(side), whose: whose)
        case WristNote.Name.mute: sheet = .lengths(side)
        case WristNote.Name.treatment:
            hears(side, whose: whose)
            openForm?(side == .low || side == .fallingFast ? .carbs : .rapid)
        case UNNotificationDefaultActionIdentifier: hears(side, whose: whose)
        default: break
        }
    }

    /// Somebody is there: the iPhone's alarm falls silent, as when its notification is opened there. The alert goes on.
    func hears(_ side: WatchAct.Side, whose: String?) { _ = post.press(.heard(side), whose: whose) }
}
