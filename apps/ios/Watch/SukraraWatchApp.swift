// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import WatchKit

/// Sukrara on the Apple Watch: it shows what the iPhone sends, and sends back what is pressed. The iPhone reads, decides and rings; nothing
/// rings from here.
@main
struct SukraraWatchApp: App {
    @WKApplicationDelegateAdaptor private var notes: WatchNotes
    @State private var model = WatchModel.atLaunch
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Group {
                #if DEBUG
                    if let page = DebugPage.atLaunch { page } else { RootView() }
                #else
                    RootView()
                #endif
            }
            .environment(model)
            .task(id: phase) { if phase == .active { await model.tend() } }
        }
        .onChange(of: phase, initial: true) {
            if phase == .active { model.opened() }
            if phase == .background { Self.lookLater() }
        }
        .backgroundTask(.appRefresh(Self.look)) {
            await model.look()
            await Self.lookLater()
        }
        AlertScenes()
    }

    private static let look = "look"

    /// watchOS grants a complication's app about four looks an hour: what the iPhone has by then comes along.
    private static func lookLater() {
        WKApplication.shared().scheduleBackgroundRefresh(
            withPreferredDate: .now.addingTimeInterval(15 * 60), userInfo: look as NSString
        ) { @Sendable _ in }
    }
}
