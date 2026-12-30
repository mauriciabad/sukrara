// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// CareLink, Medtrum, whose and which pump: on the screens. The pump in use stands in Settings › Source (`PumpSection`).
enum CareLinkPlaces: Places {
    static var finds: [SettingsPage: [LocalizedStringResource]] {
        [
            .source: [
                .careLink("Insulin Pump"), .careLink("Choose Pump"), .careLink("Whose Pump"), "MiniMed CareLink",
                "Medtrum Nano", "EasyView",
            ]
        ]
    }

    #if DEBUG
        /// With `-pump <name>` (`ScriptedPumps.Scene`).
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            func page(_ view: some View) -> AnyView { AnyView(NavigationStack { view }) }
            return [
                "pumpSource": page(SourceView()), "choosePump": page(ChoosePumpView()), "medtrum": page(MedtrumView()),
                "medtrumSignIn": AnyView(EasyViewSignIn()),
                "careLink": page(AccountPage(kind: .careLink, whose: .yours) {}),
                "careLinkTheirs": page(AccountPage(kind: .careLink, whose: .theirs) {}),
            ]
        }
    #endif
}
