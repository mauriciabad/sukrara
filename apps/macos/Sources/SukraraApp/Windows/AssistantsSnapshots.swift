// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SukraraCore
    import SukraraGraph
    import SwiftUI

    /// Settings › Assistants as it is drawn: off, on with one app connected, and following a source that names nobody.
    extension WindowSnapshots {
        static func assistantScenes(follow: FollowModel) -> [(String, AnyView)] {
            func pane(
                _ name: String, on: Bool, whose: AssistantFacts.Whose?, _ fill: (AssistantsModel) -> Void = { _ in }
            )
                -> (String, AnyView)
            {
                let model = SettingsModel(store: InMemorySettingsStore(), follow: follow, version: "0.12.0")
                model.pane = .assistants
                model.assistantsAsk = on
                model.assistants = AssistantsModel()
                model.assistants.whose = { whose }
                fill(model.assistants)
                return (
                    name,
                    AnyView(
                        SettingsView(
                            model: model, loginItem: nil, updates: nil, openFollow: {}, answerSource: {}, openAbout: {}
                        ).settingsWindow(model, width: 600, height: 640))
                )
            }
            return [
                pane("settings-assistants-off", on: false, whose: .person("Marta")),
                pane("settings-assistants", on: true, whose: .person("Marta")) {
                    _ = $0.connect(.claude, name: "Claude")
                    _ = $0.connect(.other, name: "Claude Code")
                },
                pane("settings-assistants-source", on: true, whose: .source("Dexcom Share")) {
                    $0.installed = { _ in nil }
                },
                ("assistants-connect", AnyView(ConnectAppSheet(assistants: AssistantsModel()))),
            ]
        }
    }
#endif
