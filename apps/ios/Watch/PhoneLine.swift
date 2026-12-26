// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
@preconcurrency import WatchConnectivity

/// The watch's end of the line to the iPhone, off the main thread.
nonisolated final class PhoneLine: NSObject, WCSessionDelegate, @unchecked Sendable {
    enum News: Sendable {
        /// `asked`: when it was asked for; nil = it came by itself.
        case message(Data, AgeNote.What, asked: Date?)
        /// Its word on what was pressed, by iOS's queue.
        case said(Data)
        /// It can be reached again.
        case near
    }

    private let queue = DispatchQueue(label: "app.mauri.sukrara.phone", qos: .userInitiated)
    /// Set once, before the session is activated.
    private var heard: @Sendable (News) -> Void = { _ in }
    private let lock = NSLock()
    /// Those who wait for the session.
    private var waiting: [Once<Void>] = []
    /// What is to lie with iOS and isn't there yet; `.some(nil)` = nothing.
    private var toLeave: Data??

    /// iOS may answer a message twice, or never.
    private static let patience: TimeInterval = 12
    private static let start: TimeInterval = 5

    func start(_ heard: @escaping @Sendable (News) -> Void) {
        self.heard = heard
        queue.async { [self] in
            WCSession.default.delegate = self
            WCSession.default.activate()
        }
    }

    /// Asks for what stands now: that starts Sukrara on an iPhone that is near, too.
    func ask(opensOn: WatchOpensOn?) async -> WatchModel.Phone {
        var question: [String: any Sendable] = ["ask": WatchMessage.version]
        question[WatchMessage.opensOnKey] = opensOn?.rawValue
        let asked = Date.now
        switch await tell(question, for: WatchMessage.key) {
        case .away: return .away
        case .locked: return .locked
        case .answer(let data):
            if let data { heard(.message(data, .answer, asked: asked)) }
            return .fine
        }
    }

    private enum Answer: Sendable {
        case away, locked
        /// nil = it had nothing to say.
        case answer(Data?)
    }

    private func tell(_ message: [String: any Sendable], for key: String) async -> Answer {
        await ready()
        return await withCheckedContinuation { done in
            let once = Once(done)
            queue.asyncAfter(deadline: .now() + Self.patience) { once.say(.away) }
            queue.async {
                let s = WCSession.default
                guard s.activationState == .activated else { return once.say(.away) }
                if s.iOSDeviceNeedsUnlockAfterRebootForReachability { return once.say(.locked) }
                guard s.isReachable else { return once.say(.away) }
                s.sendMessage(
                    message, replyHandler: { @Sendable reply in once.say(.answer(reply[key] as? Data)) },
                    errorHandler: { @Sendable _ in once.say(.away) })
            }
        }
    }

    /// Once the session is active, or after some seconds without.
    private func ready() async {
        await withCheckedContinuation { (done: CheckedContinuation<Void, Never>) in
            let once = Once(done)
            queue.async { [self] in
                if WCSession.default.activationState == .activated { return once.say(()) }
                lock.withLock { waiting.append(once) }
                queue.asyncAfter(deadline: .now() + Self.start) { once.say(()) }
                // one that failed is tried again
                WCSession.default.activate()
            }
        }
    }

    /// Only the newest parcel lies with iOS: it has all that waits.
    private func bring() {
        let s = WCSession.default
        guard s.activationState == .activated else { return }
        let next: Data?? = lock.withLock { () -> Data?? in
            defer { toLeave = nil }
            return toLeave
        }
        guard case .some(let parcel) = next else { return }
        for old in s.outstandingUserInfoTransfers where old.userInfo[WatchParcel.key] != nil { old.cancel() }
        if let parcel { s.transferUserInfo([WatchParcel.key: parcel]) }
    }

    func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: (any Error)?) {
        let all = lock.withLock {
            defer { waiting = [] }
            return waiting
        }
        for once in all { once.say(()) }
        queue.async { self.bring() }
    }

    func sessionReachabilityDidChange(_ session: WCSession) { if session.isReachable { heard(.near) } }
    func session(_ session: WCSession, didReceiveMessage message: [String: Any]) { take(message, .message) }
    func session(_ session: WCSession, didReceiveUserInfo info: [String: Any]) { take(info, .queue) }

    private func take(_ envelope: [String: Any], _ what: AgeNote.What) {
        if let data = envelope[WatchMessage.key] as? Data { heard(.message(data, what, asked: nil)) }
        if let data = envelope[WatchSaid.key] as? Data { heard(.said(data)) }
    }
}

extension PhoneLine: WatchCarrying {
    func ask(_ parcel: Data) async -> Data? {
        if case .answer(let data) = await tell([WatchParcel.key: parcel], for: WatchSaid.key) { data } else { nil }
    }

    func leave(_ parcel: Data?) {
        lock.withLock { toLeave = .some(parcel) }
        queue.async { self.bring() }
    }
}

/// Goes on with the first answer only.
nonisolated private final class Once<Value: Sendable>: @unchecked Sendable {
    private var done: CheckedContinuation<Value, Never>?
    private let lock = NSLock()

    init(_ done: CheckedContinuation<Value, Never>) { self.done = done }

    func say(_ value: Value) {
        let done = lock.withLock {
            defer { self.done = nil }
            return self.done
        }
        done?.resume(returning: value)
    }
}
