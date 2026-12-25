// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG && targetEnvironment(simulator)
    import SukraraCore
    import UIKit

    /// Wakes the asleep `-example live` on a simulator as a sensor's Bluetooth wakes the real app: a push from this Mac
    /// brings the reading in `tmp/next` of the app's files, and iOS is told at once that it's done, so only the time the
    /// app takes itself keeps it awake. `xcrun simctl push <device> app.mauri.sukrara -` with
    /// `{"aps":{"content-available":1,"alert":{"title":"wake"}}}`.
    final class ExampleWake: NSObject, UIApplicationDelegate {
        func application(
            _ application: UIApplication,
            didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?
        ) -> Bool {
            if DebugStage.asked != nil { application.registerForRemoteNotifications() }
            return true
        }

        /// What a simulator makes of a push with `content-available`.
        func application(
            _ application: UIApplication,
            performFetchWithCompletionHandler done: @escaping (UIBackgroundFetchResult) -> Void
        ) {
            let next = URL.temporaryDirectory.appending(path: "next", directoryHint: .notDirectory)
            if let text = try? String(contentsOf: next, encoding: .utf8) {
                if let mgdl = Int(text.trimmingCharacters(in: .whitespacesAndNewlines)) {
                    ExampleDesk.current?.send(Reading(t: .now, mgdl: mgdl))
                } else {
                    ExampleOutside.show(text)
                }
            }
            done(.newData)
        }
    }
#endif
