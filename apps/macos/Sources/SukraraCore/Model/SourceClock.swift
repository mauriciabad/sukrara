// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// This Mac's clock against its source's (#353; Android `GlucoseHubImpl.noteClock`, #50).
public enum SourceClock {
    /// A reading stamped further ahead of this Mac's clock than this is dropped: it would look fresh for too long.
    public static let tolerance: TimeInterval = 300

    /// How far this Mac's clock is behind, when that is why the newest reading is dropped. Both must say so: the reading is
    /// dated after now, and the service's own time (`ahead`: its answer's `Date` header less this Mac's time) is ahead too.
    /// One entry with a wrong date, or an uploader whose clock is fast, says nothing about this Mac. Nil: it isn't
    /// behind, or the service didn't say its time.
    public static func behind(ahead: TimeInterval?, newest: Date?, now: Date) -> TimeInterval? {
        guard let ahead, let newest, newest.timeIntervalSince(now) > tolerance, ahead > tolerance else { return nil }
        return ahead
    }

    /// A clock found behind, and when: how far it still is after the person (or macOS) moved it, without asking anyone.
    public struct Seen: Sendable, Equatable {
        public var behind: TimeInterval
        public var now: Date
        /// On the clock that never jumps (nil = not known: it counts as not moved).
        public var monotonic: TimeInterval?

        public init(behind: TimeInterval, now: Date, monotonic: TimeInterval?) {
            self.behind = behind
            self.now = now
            self.monotonic = monotonic
        }

        /// How far behind it is at `now`; nil = it is right again.
        public func left(now: Date, monotonic: TimeInterval?) -> TimeInterval? {
            var moved: TimeInterval = 0
            if let was = self.monotonic, let monotonic {
                moved = now.timeIntervalSince(self.now) - (monotonic - was)
            }
            let left = behind - moved
            return left > SourceClock.tolerance ? left : nil
        }
    }
}
