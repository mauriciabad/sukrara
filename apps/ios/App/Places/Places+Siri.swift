// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// Siri, Shortcuts, controls, the Action button: on the screens.
enum SiriPlaces: Places {
    static func settings(_ model: AppModel) -> [SettingsRow] {
        [
            SettingsRow(
                "siri", .after(.widgets), title: .siri("Siri and Controls"),
                line: .siri("Siri, Control Center, Action button"), mark: .symbol("waveform"), colour: .tileGrey,
                inside: inside
            ) { SiriPage() }
        ]
    }

    private static var inside: [LocalizedStringResource] {
        #if ASKS_YES
            let asks: [LocalizedStringResource] = [.siri("Ask Siri")]
        #else
            let asks: [LocalizedStringResource] = []
        #endif
        return asks + [
            .siri("Log with Siri"), .siri("On an Alert"), .siri("Controls"), .siri("Control Center"),
            .siri("Lock Screen"), .siri("Action button"), .siri("With the iPhone Locked"),
        ]
    }

    #if DEBUG
        /// What Siri draws under its question and its answers.
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            let now = Int64(model.now.timeIntervalSince1970)
            let doses = [
                Dose(kind: .rapid, amount: 4.5, at: now), Dose(kind: .long, amount: 18, at: now),
                Dose(kind: .carbs, amount: 45, at: now - 1200),
            ].map(\.entry)
            let quiets = Words.mutes(
                rapid: true, carbs: false, at: now, now: now, rules: AlertSettings(), mirroring: false)
            return [
                "siriAnswers": AnyView(
                    List {
                        Section {
                            DosesView(
                                entries: doses, whose: QuickWords.log(of: "Ana"),
                                line: QuickWords.pen(doses[0]) + "\n" + (quiets ?? ""))
                        }
                        Section { DosesView(entries: [doses[2]], line: nil) }
                        Section { LoggedView(shown: .there([doses[0]]), saved: "", line: quiets) }
                        Section { LoggedView(shown: .undone, saved: "", line: nil) }
                        Section { LoggedView(shown: .changed, saved: "", line: nil) }
                    })
            ]
        }
    #endif
}
