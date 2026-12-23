// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// This Mac's clock against its source's readings (#353; Android `GlucoseHubImpl.noteClock`, #50).
public enum SourceClock {
    /// A reading stamped further ahead of this Mac's clock than this is dropped: it would look fresh for too long.
    public static let tolerance: TimeInterval = 300

    /// How far this Mac's clock is behind: the newest reading of an answer is dated that long after now. Nil: it isn't (a
    /// clock set right clears it with the next answer).
    public static func behind(newest: Date?, now: Date) -> TimeInterval? {
        newest.map { $0.timeIntervalSince(now) }.flatMap { $0 > tolerance ? $0 : nil }
    }
}
