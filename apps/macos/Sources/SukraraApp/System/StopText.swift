// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What Sukrara says about having stopped (#321), in Android's words (*Sukrara stopped at 3:12*).
enum StopText {
    static func title(_ news: StopNews) -> String {
        sameDay(news)
            ? L10n.t("Sukrara stopped at \(Clock.time(news.stopped))")
            : L10n.t("Sukrara stopped on \(Clock.dateTime(news.stopped))")
    }

    /// `missed`: alerts may have been missed (`AppModel.stopNews`).
    static func text(_ news: StopNews, missed: Bool) -> String {
        // two sentences in English too: Spanish words a time and a date differently
        let back =
            sameDay(news)
            ? L10n.t("It has worked again since \(Clock.time(news.back)).")
            : L10n.t("It has been working again since \(Clock.dateTime(news.back)).")
        return missed ? back + " " + L10n.t("Alerts may have been missed in between.") : back
    }

    private static func sameDay(_ news: StopNews) -> Bool {
        Calendar.current.isDate(news.stopped, inSameDayAs: news.back)
    }

    /// The helper's, once it has stopped trying or macOS can't open Sukrara.
    static var gaveUp: RestartOrder.Words {
        RestartOrder.Words(
            title: L10n.t("Sukrara keeps stopping"),
            text: L10n.t(
                "It opened again by itself several times and stopped each time. Until it works, there is no glucose in the menu bar and no alert will ring on this Mac."
            ),
            cannotOpenTitle: L10n.t("Sukrara stopped"),
            cannotOpenText: L10n.t(
                "macOS couldn't open it again. Until it is open, there is no glucose in the menu bar and no alert will ring on this Mac."
            ),
            open: L10n.t("Open Sukrara"), close: L10n.t("Close"))
    }
}
