// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import SwiftUI

    /// Settings › Debug: every made-up state. The words are the developers', so they aren't in the String Catalog.
    struct DebugSection: View {
        @Environment(DebugStage.self) private var stage: DebugStage?

        var body: some View {
            if let stage {
                Section {
                    Picker(selection: Bindable(stage).scene) {
                        ForEach(DebugScene.allCases) { Text(verbatim: $0.name).tag($0) }
                    } label: {
                        Text(verbatim: "Scene")
                    }
                    .pickerStyle(.navigationLink)
                } header: {
                    Text(verbatim: "Debug")
                } footer: {
                    Text(verbatim: "Made-up data. A release build has none of it.")
                }
            }
        }
    }

    /// Which scene the app shows; a new one starts the screens anew.
    @Observable
    final class DebugStage {
        var scene: DebugScene { didSet { model = scene.model() } }
        private(set) var model: AppModel

        init(_ scene: DebugScene = .atLaunch) {
            self.scene = scene
            model = scene.model()
        }
    }

    /// A state for a preview.
    struct SceneModifier: PreviewModifier {
        let scene: DebugScene

        func body(content: Content, context: Void) -> some View { SceneHost(scene: scene) { content } }
    }

    /// Keeps the scene's one model while the preview draws again.
    private struct SceneHost<Content: View>: View {
        @State private var model: AppModel
        private let content: Content

        init(scene: DebugScene, @ViewBuilder content: () -> Content) {
            self.content = content()
            model = scene.model()
        }

        var body: some View { content.environment(model).task { await model.readPhone() } }
    }

    extension PreviewTrait where T == Preview.ViewTraits {
        static func scene(_ scene: DebugScene) -> Self { .modifier(SceneModifier(scene: scene)) }
    }
#endif
