// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import BackgroundTasks

/// iOS opens Sukrara now and then to look for readings, for a source that can't wake it by itself (an account, not a
/// sensor). iOS alone decides when: some 20 minutes apart at best, never in Low Power Mode. The look is over for iOS as
/// soon as its time is, however long the work itself takes: an app that says nothing is ended.
enum BackgroundLook {
    private static let id = "app.mauri.sukrara.look"
    /// iOS ends an app that asks without it.
    private static var isRegistered = false

    /// Called while the app starts. `look` comes back when everything is done; it has some 20 seconds.
    static func start(_ look: @escaping @MainActor () async -> Void) {
        isRegistered = BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: .main) { task in
            nonisolated(unsafe) let task = task
            MainActor.assumeIsolated {
                ask()
                let over = Once { task.setTaskCompleted(success: $0) }
                let work = Task {
                    await look()
                    await PhoneAlerts.shared.settled()
                    over(true)
                }
                task.expirationHandler = {
                    over(false)
                    work.cancel()
                }
            }
        }
    }

    /// Asks for the next one, as soon as iOS likes: when the app leaves the screen, and at each of them.
    static func ask() {
        if isRegistered { try? BGTaskScheduler.shared.submit(BGAppRefreshTaskRequest(identifier: id)) }
    }
}
