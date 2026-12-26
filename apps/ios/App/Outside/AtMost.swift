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
    await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
        var waiting: CheckedContinuation<Void, Never>? = continuation
        func goOn() {
            waiting?.resume()
            waiting = nil
        }
        Task.immediate {
            answer = await ask()
            goOn()
        }
        Task {
            let began = ContinuousClock.now
            // no tolerance: iOS lets the timers of an app in the background come late
            try? await Task.sleep(for: .seconds(seconds), tolerance: .zero)
            // iOS had put the app to sleep meanwhile: the answer may be about to come
            if ContinuousClock.now - began > .seconds(seconds + 1) { try? await Task.sleep(for: .seconds(1)) }
            goOn()
        }
    }
    return answer
}
