// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

@main
struct SukraraApp: App {
    #if DEBUG
        @State private var stage = DebugStage.asked
    #endif
    private let live: Live?

    init() {
        #if DEBUG
            // a made-up scene never touches the real app's files, and no source runs beside it
            live = DebugStage.asked == nil ? .shared : nil
        #else
            live = .shared
        #endif
    }

    var body: some Scene {
        WindowGroup {
            #if DEBUG
                if let stage { ExampleRoot(stage: stage) } else if let live { LiveRoot(live: live) }
            #else
                if let live { LiveRoot(live: live) }
            #endif
        }
    }
}

/// The real app.
private struct LiveRoot: View {
    let live: Live
    @Environment(\.scenePhase) private var phase

    var body: some View {
        RootView()
            #if DEBUG
                .modifier(ExampleMark(isShown: live.isMadeUp))
            #endif
            .environment(live.model)
            .onChange(of: phase, initial: true) {
                switch phase {
                case .active:
                    live.logic.cameToFront()
                    OutsideTheApp.shared.cameToFront()
                case .background: leave()
                default: break
                }
            }
    }

    /// iOS gives some seconds more to put everything away.
    private func leave() {
        BackgroundLook.ask()
        let time = UIApplication.shared.beginBackgroundTask()
        Task {
            await live.logic.wentAway()
            await PhoneAlerts.shared.settled()
            UIApplication.shared.endBackgroundTask(time)
        }
    }
}

#if DEBUG
    /// Made-up glucose, under the yellow top. It never leaves the app: no widget, no Live Activity.
    private struct ExampleRoot: View {
        let stage: DebugStage
        @Environment(\.scenePhase) private var phase

        var body: some View {
            Group {
                if let page = DebugPage.atLaunch {
                    DebugPageView(page: page).task { await stage.model.readPhone() }
                } else {
                    RootView()
                }
            }
            .modifier(ExampleMark(isShown: true))
            .environment(stage.model)
            .environment(stage)
            .id(stage.run)
            .onChange(of: phase) { old, _ in if old == .background { stage.comeBack() } }
        }
    }
#endif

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
    }
}
