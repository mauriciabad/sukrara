// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// Its places on the screens, each a function or list of `Places` written here: rows of Settings, what the search finds, cards of home, steps of
// the first start, pages for `-page`. Example: `static func settings(_ model: AppModel) -> [SettingsRow] { [SettingsRow("pens", …)] }`.

/// Insulin pens by NFC: on the screens.
enum PensPlaces: Places {
    static func settings(_ model: AppModel) -> [SettingsRow] {
        [
            SettingsRow(
                "pens", .at(.pens), title: .pens("Insulin Pens"), line: .pens("Hold a NovoPen to the iPhone"),
                mark: .own("dia-pen"),
                colour: .tileBlue, why: model.doors.pens.pens.isEmpty ? Greyed.pens(model) : nil,
                inside: [
                    .pens("Read Insulin Pen"), .pens("Your Pens"), .pens("Automatic Detection"), .pens("Doses Read"),
                ]
            ) { PensPage() }
        ]
    }

    static func home(_ model: AppModel, now: Date) -> [HomeCard] {
        let door = model.doors.pens
        guard door.block == nil else { return [] }
        var cards: [HomeCard] = []
        if let question = door.questions.first {
            cards.append(
                HomeCard("penQuestion") {
                    PenQuestionCard(question: question, more: door.questions.count - 1, now: now)
                })
        }
        if let last = door.lastScan {
            cards.append(HomeCard("readPen", .afterLog) { ReadPenCard(last: last, now: now) })
        }
        return cards
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            var all: [String: AnyView] = [
                "pen": AnyView(NavigationStack { PenPage(serial: "example1") }),
                "penDoses": AnyView(NavigationStack { PenDosesPage(serial: "example1") }),
                "penRules": AnyView(NavigationStack { PenRulesPage() }),
                "penQuestion": AnyView(NavigationStack { PenQuestionPage(question: PenScript.same(.now)) }),
                "penEntry": AnyView(PenEntryView(entry: PenScript.entry(.now))),
                "penSession": AnyView(PenSessionView(session: PenScript.sessions(.now)[3])),
            ]
            for (name, read) in PenScript.reads(.now) { all[name] = AnyView(PenReadView(read: read)) }
            return all
        }
    #endif
}
