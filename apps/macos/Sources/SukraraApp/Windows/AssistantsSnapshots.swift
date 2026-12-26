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
                _ name: String, on: Bool, whose: AssistantFacts.Whose?, _ programs: [AssistantProgram] = [],
                installed: Bool = true
            ) -> (String, AnyView) {
                let model = SettingsModel(store: InMemorySettingsStore(), follow: follow, version: "0.12.0")
                model.pane = .assistants
                model.assistantsAsk = on
                model.assistants = AssistantsModel(programs: programs)
                model.assistants.whose = { whose }
                if !installed { model.assistants.installed = { _ in nil } }
                return (
                    name,
                    AnyView(
                        SettingsView(
                            model: model, loginItem: nil, updates: nil, openFollow: {}, answerSource: {}, openAbout: {}
                        ).settingsWindow(model, width: 600, height: 760))
                )
            }
            let asked = Date().addingTimeInterval(-150)
            let connected = [
                AssistantProgram(kind: .claude, name: "Claude", hash: "", asked: asked),
                AssistantProgram(kind: .chatGPT, name: "ChatGPT", hash: ""),
                AssistantProgram(kind: .other, name: "Claude Code", hash: ""),
            ]
            return [
                pane("settings-assistants-off", on: false, whose: .person("Marta")),
                pane("settings-assistants", on: true, whose: .person("Marta"), connected),
                pane(
                    "settings-assistants-waiting", on: true, whose: .person("Marta"),
                    [AssistantProgram(kind: .claude, name: "Claude", hash: "")]),
                pane("settings-assistants-paused", on: false, whose: .person("Marta"), connected),
                pane("settings-assistants-source", on: true, whose: .source("Dexcom Share"), installed: false),
                ("assistants-connect", AnyView(ConnectAppSheet(assistants: AssistantsModel()))),
            ]
        }
    }
#endif
