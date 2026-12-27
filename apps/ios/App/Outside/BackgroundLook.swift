// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import BackgroundTasks

/// iOS opens Sukrara now and then by itself, and it alone decides when. Nothing here is a promise, and no page speaks of it as one.
///
/// - **A look**, for a source that can't wake Sukrara (an account, not a sensor): some 20 minutes apart at best, never in Low Power Mode,
///   never once it was swiped away.
/// - **While the iPhone lies idle** (`BGProcessingTask`), some minutes: the only one that Apple gives an app that was swiped away too
///   ([thread 793189](https://developer.apple.com/forums/thread/793189)). A sensor calls once a minute, so it can be heard then. Whether
///   its readings go on waking Sukrara afterwards is unproven: the Sensor Log says when such a moment came, and whether a reading did.
///
/// Each is over for iOS as soon as its time is, however long the work itself takes: an app that says nothing is ended.
enum BackgroundLook {
    private nonisolated static let look = "app.mauri.sukrara.look"
    private nonisolated static let idle = "app.mauri.sukrara.idle"
    /// Not sooner: while Sukrara runs, the sensor wakes it anyway.
    private nonisolated static let idleFrom: TimeInterval = 15 * 60
    /// iOS ends an app that asks without it.
    private static var registered: Set<String> = []

    /// Called while the app starts. `look` takes as long as fits what is read, comes back when everything is done, and says whether a
    /// reading came. `isIdle`: the longer one.
    static func start(_ look: @escaping @MainActor (_ isIdle: Bool) async -> Bool, log: @escaping (String) -> Void) {
        register(Self.look) { _ = await look(false) }
        register(idle) {
            log("the iPhone lies idle: iOS gives Sukrara a moment")
            let came = await look(true)
            log(came ? "a reading came in it" : "no reading came in it")
        }
    }

    private static func register(_ id: String, _ look: @escaping @MainActor () async -> Void) {
        let isTaken = BGTaskScheduler.shared.register(forTaskWithIdentifier: id, using: .main) { task in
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
        if isTaken { registered.insert(id) }
    }

    /// Asks for the next of each: when the app leaves the screen, and whenever one of them comes.
    ///
    /// Not on the main thread: Apple's header says that it takes as long as it takes, and a scheduler that hung was seen.
    static func ask() {
        let asked = registered
        let release = ThisApp.time.take("next look")
        line.tell {
            defer { release() }
            if asked.contains(look) { try? BGTaskScheduler.shared.submit(BGAppRefreshTaskRequest(identifier: look)) }
            guard asked.contains(idle) else { return }
            let request = BGProcessingTaskRequest(identifier: idle)
            request.earliestBeginDate = .now.addingTimeInterval(idleFrom)
            try? BGTaskScheduler.shared.submit(request)
        }
    }
    private static let line = IOSLine("background-look")
}
