// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The app as iOS runs it.
nonisolated enum ThisApp {
    /// The time iOS gives it in the background: nobody else asks iOS for it.
    static let time = BackgroundTime(giver: ExpiringTime()) {
        AppLog.alerts.error("background time ran out: \($0.joined(separator: ", "), privacy: .public)")
    }
}

/// iOS's own, for the app: `performExpiringActivity`, not `beginBackgroundTask`. Both keep it awake for some 30 seconds.
/// Whoever has the second and doesn't give it back in the last few is ended (0x2182BAD2; a phone too busy to let the app
/// answer is enough), and until iOS starts Sukrara again no reading comes and no low rings. With the first it is only put
/// to sleep, and the next reading wakes it; ended too (0x2182BAAD) when the process stands still, all its threads, until some 6 seconds
/// after those 30: nothing of ours runs then that could give anything back. UIKit's own background tasks end a process that stands
/// still in the same way (0x2182BAD2), whatever Sukrara holds. All seen on iOS 27.0's simulator, on a very busy Mac.
private nonisolated final class ExpiringTime: TimeGiver, @unchecked Sendable {
    private let lock = NSLock()
    private var out: [Int: DispatchSemaphore] = [:]
    private var count = 0

    func begin(_ over: @escaping @Sendable () -> Void) -> Int {
        let back = DispatchSemaphore(value: 0)
        let id = lock.withLock {
            count += 1
            out[count] = back
            return count
        }
        // iOS runs this on a thread of its own, and gives the time for as long as it doesn't come back from it
        ProcessInfo.processInfo.performExpiringActivity(withReason: "sukrara") { isOver in
            if isOver { over() } else { back.wait() }
        }
        return id
    }

    func end(_ id: Int) { lock.withLock { out.removeValue(forKey: id) }?.signal() }
}

extension SharingNotices {
    /// The real app's, told by its model.
    static let shared: SharingNotices = {
        let notices = SharingNotices(system: IPhoneRings.shared, paths: SourcePlaces.atLaunch.paths)
        notices.hold = { ThisApp.time.take("sharing") }
        return notices
    }()
}
