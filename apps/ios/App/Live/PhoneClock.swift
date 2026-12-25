// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Synchronization

/// The iPhone's time. How long the iPhone slept says nothing here: what counts is whether Sukrara heard its source
/// (`ListeningClock`).
nonisolated struct PhoneClock: TimeSource {
    private let system = SystemClock()
    var now: Date { system.now }
    var monotonic: TimeInterval? { system.monotonic }
}

/// The time as the alert rules read it: the time in which nobody could hear the source counts as a Mac's asleep does
/// (SPEC §1 "A source that must be asked"). Read at any moment it is right, also at the first line that runs after iOS had
/// stopped the app: nothing has to notice that it was stopped.
///
/// It begins unheard: iOS may start the app for a notification's answer and stop it again without a word.
nonisolated final class ListeningClock: TimeSource {
    private struct Unheard {
        var before: TimeInterval = 0
        /// Since when, on the clock that never jumps; nil = it is heard now.
        var since: TimeInterval?
    }
    private let clock: any TimeSource
    private let unheard: Mutex<Unheard>

    init(_ clock: any TimeSource) {
        self.clock = clock
        unheard = Mutex(Unheard(since: Self.steady(clock)))
    }

    var now: Date { clock.now }
    var monotonic: TimeInterval? { clock.monotonic }
    var asleep: TimeInterval? {
        let t = Self.steady(clock)
        return (clock.asleep ?? 0) + unheard.withLock { $0.before + ($0.since.map { max(0, t - $0) } ?? 0) }
    }

    func hears(_ on: Bool) {
        let t = Self.steady(clock)
        unheard.withLock {
            if on, let since = $0.since {
                $0.before += max(0, t - since)
                $0.since = nil
            } else if !on, $0.since == nil {
                $0.since = t
            }
        }
    }

    private static func steady(_ clock: any TimeSource) -> TimeInterval {
        clock.monotonic ?? clock.now.timeIntervalSinceReferenceDate
    }
}
