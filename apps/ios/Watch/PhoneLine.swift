// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
@preconcurrency import WatchConnectivity

/// The watch's end of the line to the iPhone, off the main thread.
nonisolated final class PhoneLine: NSObject, WCSessionDelegate, @unchecked Sendable {
    typealias Heard = @Sendable (Data, AgeNote.What) -> Void

    private let queue = DispatchQueue(label: "app.mauri.sukrara.phone", qos: .userInitiated)
    /// Set once, before the session is activated.
    private var heard: Heard = { _, _ in }
    /// Those who wait for the session.
    private var waiting: [CheckedContinuation<Void, Never>] = []
    private let lock = NSLock()

    func start(_ heard: @escaping Heard) {
        self.heard = heard
        queue.async { [self] in
            WCSession.default.delegate = self
            WCSession.default.activate()
        }
    }

    /// Asks for what stands now: that starts Sukrara on an iPhone that is near, too.
    func ask(opensOn: WatchOpensOn?) async -> WatchModel.Phone {
        await ready()
        let s = WCSession.default
        guard s.activationState == .activated else { return .away }
        if s.iOSDeviceNeedsUnlockAfterRebootForReachability { return .locked }
        guard s.isReachable else { return .away }
        var question: [String: Any] = ["ask": WatchMessage.version]
        question[WatchMessage.opensOnKey] = opensOn?.rawValue
        nonisolated(unsafe) let asks = question
        return await withCheckedContinuation { done in
            // iOS may answer both, or neither
            let once = Once(done)
            queue.asyncAfter(deadline: .now() + 12) { once.say(.away) }
            queue.async { [self] in
                s.sendMessage(
                    asks,
                    replyHandler: { [self] in
                        if let data = $0[WatchMessage.key] as? Data { heard(data, .answer) }
                        once.say(.fine)
                    }, errorHandler: { _ in once.say(.away) })
            }
        }
    }

    private func ready() async {
        if WCSession.default.activationState == .activated { return }
        await withCheckedContinuation { c in
            let isLate = lock.withLock {
                if WCSession.default.activationState == .activated { return true }
                waiting.append(c)
                return false
            }
            if isLate { c.resume() }
        }
    }

    func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: (any Error)?) {
        let all = lock.withLock {
            defer { waiting = [] }
            return waiting
        }
        for c in all { c.resume() }
    }

    func session(_ session: WCSession, didReceiveMessage message: [String: Any]) { take(message, .message) }
    func session(_ session: WCSession, didReceiveUserInfo info: [String: Any]) { take(info, .queue) }

    private func take(_ envelope: [String: Any], _ what: AgeNote.What) {
        if let data = envelope[WatchMessage.key] as? Data { heard(data, what) }
    }
}

nonisolated private final class Once: @unchecked Sendable {
    private var done: CheckedContinuation<WatchModel.Phone, Never>?
    private let lock = NSLock()

    init(_ done: CheckedContinuation<WatchModel.Phone, Never>) { self.done = done }

    func say(_ phone: WatchModel.Phone) {
        let done = lock.withLock {
            defer { self.done = nil }
            return self.done
        }
        done?.resume(returning: phone)
    }
}
