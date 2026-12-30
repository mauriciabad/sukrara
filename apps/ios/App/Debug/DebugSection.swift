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
                    Button {
                        stage.renew()
                    } label: {
                        Text(verbatim: "Begin This Scene Again")
                    }
                    Picker(selection: Bindable(stage).scene) {
                        ForEach(DebugScene.allCases) { Text(verbatim: $0.name).tag($0) }
                    } label: {
                        Text(verbatim: "Scene")
                    }
                    .pickerStyle(.navigationLink)
                    Picker(selection: Bindable(stage).sharing) {
                        ForEach(SharingScene.allCases) { Text(verbatim: $0.name).tag($0) }
                    } label: {
                        Text(verbatim: "Sharing")
                    }
                    .pickerStyle(.navigationLink)
                    Picker(selection: Bindable(stage).upload) {
                        ForEach(LibreViewScene.allCases) { Text(verbatim: $0.name).tag($0) }
                    } label: {
                        Text(verbatim: "LibreView")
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
        var scene: DebugScene { didSet { renew() } }
        var sharing = SharingScene.atLaunch { didSet { renew() } }
        var upload = LibreViewScene.atLaunch { didSet { renew() } }
        private(set) var model: AppModel
        /// Another number is another model: everything on screen starts anew.
        private(set) var run = 0
        private var began = Date.now
        /// `-example live`: the real hub, with made-up glucose.
        private let throughHub: Bool

        /// The stage of a launch that asked for made-up data (`-scene`, `-page`, `-example`); nil = the real app.
        static let asked: DebugStage? = {
            let arguments = UserDefaults.standard
            let example = arguments.string(forKey: "example") != nil
            guard example || ["scene", "page"].contains(where: { arguments.string(forKey: $0) != nil }) else {
                return nil
            }
            return DebugStage(.atLaunch, throughHub: example)
        }()

        init(_ scene: DebugScene, throughHub: Bool = false) {
            self.scene = scene
            self.throughHub = throughHub
            model = throughHub ? Self.hubModel() : scene.model()
        }

        private static func hubModel() -> AppModel {
            let every = UserDefaults.standard.double(forKey: "every")
            return Live.example(every: every > 0 ? every : 60)
        }

        func renew() {
            model = throughHub ? Self.hubModel() : scene.model(sharing: sharing, upload: upload)
            run += 1
            began = .now
        }

        /// A scene's readings are made once: after five minutes away it begins again, with new ones. Not in the first
        /// start, which the person leaves for Settings in its middle.
        func comeBack() {
            if !throughHub, model.page == .home, Date.now.timeIntervalSince(began) > 5 * 60 { renew() }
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
