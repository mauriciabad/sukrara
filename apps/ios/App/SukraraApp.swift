// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

@main
struct SukraraApp: App {
    #if DEBUG
        @State private var stage = DebugStage()
        @Environment(\.scenePhase) private var phase
    #else
        @State private var model = AppModel(logic: UnconnectedLogic(), phone: UnconnectedPhone())
    #endif

    var body: some Scene {
        WindowGroup {
            #if DEBUG
                Group {
                    if let page = DebugPage.atLaunch {
                        DebugPageView(page: page).task { await stage.model.readPhone() }
                    } else {
                        RootView()
                    }
                }
                .modifier(ExampleMark())
                .environment(stage.model)
                .environment(stage)
                .id(stage.run)
                .onChange(of: phase) { old, _ in if old == .background { stage.comeBack() } }
            #else
                RootView().environment(model)
            #endif
        }
    }
}

/// The first start until it is over, and again when there is no source; else home.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase

    var body: some View {
        Group {
            switch model.page {
            case .blank: Color(uiColor: .systemBackground)
            case .start: StartView()
            case .home: HomeView()
            }
        }
        // Settings may have changed what iOS allows while the app was away
        .onChange(of: phase, initial: true) {
            guard phase == .active else { return }
            Task { await model.readPhone() }
        }
        #if !DEBUG
            // made-up glucose never leaves the app: no widget, no Live Activity
            .modifier(OutsideTheApp())
        #endif
    }
}
