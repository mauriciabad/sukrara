// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

@main
struct SukraraApp: App {
    #if DEBUG
        @State private var stage = DebugStage()
    #else
        @State private var model = AppModel(logic: UnconnectedLogic(), phone: UnconnectedPhone())
    #endif

    var body: some Scene {
        WindowGroup {
            #if DEBUG
                // another scene is another model: everything on screen starts anew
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
                .id(stage.scene)
            #else
                RootView().environment(model)
            #endif
        }
    }
}

/// The first start until it is over, then home.
struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase

    var body: some View {
        Group {
            if !model.knowsPhone {
                Color(uiColor: .systemBackground)
            } else if model.phone.setUp {
                HomeView()
            } else {
                StartView()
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
