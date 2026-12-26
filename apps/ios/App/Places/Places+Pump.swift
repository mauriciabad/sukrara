// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// The pump's pages and alerts: on the screens.
enum PumpPlaces: Places {
    static func settings(_ model: AppModel) -> [SettingsRow] {
        [
            SettingsRow(
                "pump", .at(.pump), title: .pump("Insulin Pump"), line: .pump("Its state and alarms"),
                mark: .own("dia-pump"), colour: .tilePurple,
                inside: [
                    .pump("Where Alerts Ring"), .pump("High That Won’t Come Down"), .pump("Pump’s Clock"),
                    .pump("Mode Names"),
                ]
            ) { PumpView() },
            SettingsRow(
                "set", .at(.set), title: .pump("Infusion Set"), line: .pump("Its days and reminders"),
                mark: .own("dia-set"), colour: .tileGrey,
                inside: [.pump("My Infusion Sets"), .pump("Reminders")]
            ) { SetView() },
        ]
    }

    static var finds: [SettingsPage: [LocalizedStringResource]] {
        [.alerts: [.pump("Where Alerts Ring"), .pump("High That Won’t Come Down"), .pump("Their Pump")]]
    }

    static func home(_ model: AppModel, now: Date) -> [HomeCard] { PumpCards.all(model, now: now) }

    /// Asked of one's own glucose, unless its source has said which pump it is.
    static func start(_ model: AppModel) -> [StartPlace] {
        let isOwn = model.source.person == .yours && !model.source.isLinked && model.pumpUse.pump?.source == nil
        guard isOwn, !model.pumpUse.isAnswered || model.doors.pump.isAskedInStart else { return [] }
        return [StartPlace("pump") { PumpQuestionPage(goOn: $0) }]
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            func home(_ page: PumpPage) -> AnyView { AnyView(HomeView(route: .pump(page))) }
            return [
                "theirPump": AnyView(NavigationStack { TheirPumpView() }),
                "rings": home(.rings), "addSet": AnyView(NavigationStack { AddSetPage() }),
                "setChange": AnyView(
                    HomeView(route: .pump(.set)).sheet(isPresented: .constant(true)) { SetChangeSheet() }),
                "pumpLog": AnyView(HomeView(route: .log)),
                "pumpQuestion": AnyView(NavigationStack { PumpQuestionPage {} }),
            ]
        }
    #endif
}
