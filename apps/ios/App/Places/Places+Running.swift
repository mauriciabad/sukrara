// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

// Its places on the screens, each a function or list of `Places` written here: rows of Settings, what the search finds, cards of home, steps of
// the first start, pages for `-page`. Example: `static func settings(_ model: AppModel) -> [SettingsRow] { [SettingsRow("running", …)] }`.

/// Juggluco, running: on the screens.
enum RunningPlaces: Places {
    static var finds: [SettingsPage: [LocalizedStringResource]] {
        [.source: ["Juggluco"], .reliability: [.running("Say When It Hasn't Looked")]]
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            [
                "juggluco": AnyView(StartView(path: [.whereFrom, .account(.lanJuggluco, .yours)])),
                "jugglucoRefused": AnyView(
                    NavigationStack { JugglucoPage(whose: .yours, trouble: .juggluco(.networkRefused)) {} }),
                "jugglucoFound": AnyView(
                    NavigationStack {
                        JugglucoPage(
                            whose: .yours,
                            found: FoundJuggluco(
                                host: "192.168.1.23", sensor: "3MH00MADE1",
                                newest: Reading(t: .now.addingTimeInterval(-120), mgdl: 124))
                        ) {}
                    }),
                "jugglucoOther": AnyView(source(model, "other")),
                "jugglucoTwo": AnyView(source(model, "two")),
                "looks": AnyView(
                    NavigationStack { ReliabilityView() }.task { _ = await model.choose(.theirs, .libreLinkUp) }),
            ]
        }

        /// Settings › Source with Juggluco, as `ScriptedAccounts` has it for `script`.
        private static func source(_ model: AppModel, _ script: String) -> some View {
            NavigationStack { SourceView() }.task {
                _ = await model.signIn(.juggluco(address: script, secret: ""))
                _ = await model.choose(.theirs, .lanJuggluco)
            }
        }
    #endif
}
