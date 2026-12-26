// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SwiftUI

    /// `-page everyPlace`: every package is asked for all it adds to Settings, home and the first start, in every scene. The
    /// tests can't have the screens, so this is where one that asks for itself shows (`Turns`): the app ends here.
    struct EveryPlacePage: View {
        @State private var lines: [String] = []

        var body: some View {
            List(lines, id: \.self) { Text(verbatim: $0).font(.footnote.monospaced()) }
                .navigationTitle(Text(verbatim: "Every place"))
                .task {
                    lines = []
                    for scene in DebugScene.allCases {
                        let model = scene.model()
                        await model.readPhone()
                        for _ in 0..<20 where !model.isReady { try? await Task.sleep(for: .milliseconds(50)) }
                        say("\(scene.rawValue): \(Self.asked(model))")
                    }
                    say("all asked")
                }
        }

        private func say(_ line: String) {
            lines.append(line)
            print("every place:", line)
        }

        private static func asked(_ model: AppModel) -> String {
            let rows = AllPlaces.settings(model)
            let cards = AllPlaces.home(model, now: .now)
            let steps = AllPlaces.start(model)
            let groups = SettingsRow.groups(SettingsFacts(model), rows)
            let found = (groups.here.flatMap { $0 } + groups.later).flatMap { $0.found("a") }
            return
                "\(rows.count) rows, \(cards.map(\.id)) on home, \(steps.map(\.id)) at the start, \(found.count) found"
        }
    }
#endif
