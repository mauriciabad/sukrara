// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

@main
struct SukraraApp: App {
    #if DEBUG
        @State private var stage = DebugStage.asked
        #if targetEnvironment(simulator)
            @UIApplicationDelegateAdaptor private var wake: ExampleWake
        #endif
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

    #if DEBUG
        private static var isSimulated: Bool {
            #if targetEnvironment(simulator)
                SimulatedSensor.isThere
            #else
                false
            #endif
        }
    #endif

    var body: some View {
        RootView()
            #if DEBUG
                .modifier(ExampleMark(isShown: live.isMadeUp || Self.isSimulated))
            #endif
            .environment(live.model)
            .modifier(Life(logic: live.logic))
    }
}

/// The hub knows whether the app is on the screen.
private struct Life: ViewModifier {
    let logic: LiveLogic
    @Environment(\.scenePhase) private var phase

    func body(content: Content) -> some View {
        content
            .background { FirstTouch { logic.touched() } }
            .onChange(of: phase, initial: true) {
                switch phase {
                case .active:
                    logic.cameToFront()
                    OutsideTheApp.shared.cameToFront()
                case .background: leave()
                default: break
                }
            }
    }

    /// iOS gives some seconds more to put everything away.
    private func leave() {
        BackgroundLook.ask()
        let release = ThisApp.time.take("leave")
        Task {
            await logic.wentAway()
            await PhoneAlerts.shared.settled()
            release()
        }
    }
}

#if DEBUG
    /// `-example live`: its hub is told as the real one is.
    private struct ExampleLife: ViewModifier {
        func body(content: Content) -> some View {
            if let logic = Live.exampleLogic { content.modifier(Life(logic: logic)) } else { content }
        }
    }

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
            .modifier(ExampleLife())
            .onChange(of: phase) { old, _ in if old == .background { stage.comeBack() } }
            #if targetEnvironment(simulator)
                .onChange(of: phase, initial: true) { if phase == .active { ExampleOutside.atLaunch() } }
                .task(id: stage.run) { await ExampleOutside.notify(stage.model) }
            #endif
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
            case .start: StartView()
            case .home: HomeView()
            }
        }
        // an invite, also the one that started the app; the Live Activity and the widgets too, whose link only says that somebody tapped
        // them. A link is a person's tap, as one on a notification
        .onOpenURL {
            PhoneAlerts.shared.opened?()
            model.open($0)
        }
        // Settings may have changed what iOS allows while the app was away
        .onChange(of: phase, initial: true) {
            guard phase == .active else { return }
            Task { await model.readPhone() }
        }
    }
}
