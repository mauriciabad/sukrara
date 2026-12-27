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
            .background { FirstTouch(touched: logic.touched, focusMoved: logic.focusMoved) }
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
                    DebugPageView(page: page)
                        // `-lower YES`: a page's lower end, for pictures
                        .defaultScrollAnchor(UserDefaults.standard.bool(forKey: "lower") ? .bottom : nil)
                        .task { await stage.model.readPhone() }
                } else if let name = PlacePicture.atLaunch {
                    PlacePicture(name: name).task { await stage.model.readPhone() }
                } else {
                    RootView()
                }
            }
            .modifier(ExampleMark(isShown: true))
            .task { await ExampleScroll.atLaunch() }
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

/// A sensor that this iPhone never met is found only with Sukrara on the screen, so the iPhone doesn't lock itself until
/// then: ten minutes at most.
private struct StaysLit: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase

    func body(content: Content) -> some View {
        let isLooking = model.why.needsOpenApp && phase == .active
        content.task(id: isLooking) {
            UIApplication.shared.isIdleTimerDisabled = isLooking
            guard isLooking else { return }
            try? await Task.sleep(for: .seconds(600))
            if !Task.isCancelled { UIApplication.shared.isIdleTimerDisabled = false }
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
            case .start: StartView()
            case .home: HomeView()
            }
        }
        .modifier(StaysLit())
        .modifier(ComparesNearbyCode())
        // an invite, also the one that started the app; the Live Activity and the widgets too; a CSV or a settings file
        .onOpenURL { if $0.isFileURL { model.open(file: $0) } else { model.open($0) } }
        .takesFiles()
        // Settings may have changed what iOS allows while the app was away
        .onChange(of: phase, initial: true) {
            guard phase == .active else { return }
            Task { await model.readPhone() }
        }
    }
}
