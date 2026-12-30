// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What `ask` answers, or nil after `seconds`: iOS may leave a question without an answer for minutes (right after a
/// restart) or for good, and neither the next ring nor the first page may wait for it. `ask` goes on by itself.
///
/// The question goes out in the turn that asks it: away from the screen the next one may be seconds later.
func atMost<T>(_ seconds: Double, _ ask: @escaping () async -> T) async -> T? {
    var answer: T?
    await withCheckedContinuation { (waiting: CheckedContinuation<Void, Never>) in
        atMost(seconds, ask) {
            answer = $0
            waiting.resume()
        }
    }
    return answer
}

/// The same for what can't wait for one more turn: `heard` runs in the one in which the answer comes.
func atMost<T>(_ seconds: Double, _ ask: @escaping () async -> T, heard: @escaping (T?) -> Void) {
    var waiting: ((T?) -> Void)? = heard
    func goOn(_ answer: T?) {
        let heard = waiting
        waiting = nil
        heard?(answer)
    }
    Task.immediate { goOn(await ask()) }
    Task {
        let began = ContinuousClock.now
        // no tolerance: iOS lets the timers of an app in the background come late
        try? await Task.sleep(for: .seconds(seconds), tolerance: .zero)
        // iOS had put the app to sleep meanwhile: the answer may be about to come
        if ContinuousClock.now - began > .seconds(seconds + 1) { try? await Task.sleep(for: .seconds(1)) }
        goOn(nil)
    }
}

/// Calls of iOS's that keep the thread waiting that makes them, by what they are about: on a thread of their own, one after another. One
/// that never comes back holds up only what is behind it in the same line, so whoever waits for an answer asks with `atMost`.
nonisolated final class IOSLine: Sendable {
    private let queue: DispatchQueue

    init(_ name: String, qos: DispatchQoS = .utility) {
        queue = DispatchQueue(label: "app.mauri.sukrara.\(name)", qos: qos)
    }

    func ask<T: Sendable>(_ what: @escaping @Sendable () -> T) async -> T {
        await withCheckedContinuation { answer in queue.async { answer.resume(returning: what()) } }
    }

    func tell(_ what: @escaping @Sendable () -> Void) { queue.async(execute: what) }
}
