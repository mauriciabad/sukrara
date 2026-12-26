// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// When the watch face may have an update that is sure to arrive at once. iOS gives 50 a day; what is asked beyond them waits in
/// the queue. What changes something goes when it happens, the rest is spread evenly over the time the person is awake.
nonisolated struct WatchPace: Equatable, Sendable {
    enum Reason: Int, Comparable, Sendable {
        /// The next reading, much like the one before.
        case even
        /// Another range, something logged, muted or unmuted.
        case change
        /// An alert begins or ends.
        case alert

        static func < (a: Self, b: Self) -> Bool { a.rawValue < b.rawValue }
    }

    static let closest: TimeInterval = 600
    /// Kept for the night while it is day; of those, kept at night for what matters.
    static let forNight = 8, atNight = 3

    /// The last one that was sent.
    private(set) var last: Date?

    /// How far apart even updates are now; nil = none is left for them. `night`: minutes after midnight.
    static func every(left: Int, now: Date, night: (from: Int, to: Int), calendar: Calendar = .current) -> TimeInterval?
    {
        let (isNight, rest) = part(now, night, calendar)
        let spare = left - (isNight ? atNight : forNight)
        return spare > 0 ? max(closest, rest / Double(spare)) : nil
    }

    func isDue(
        _ reason: Reason, left: Int, now: Date, night: (from: Int, to: Int), calendar: Calendar = .current
    ) -> Bool {
        guard left > 0 else { return false }
        switch reason {
        case .alert: return true
        case .change: return Self.part(now, night, calendar).isNight || left > Self.forNight
        case .even:
            guard let every = Self.every(left: left, now: now, night: night, calendar: calendar) else { return false }
            // a clock set back would hold it up for as long
            guard let last, last <= now else { return true }
            return now.timeIntervalSince(last) >= every - 30
        }
    }

    mutating func sent(at now: Date) { last = now }

    /// Whether it is night, and how long it stays so (or stays day).
    private static func part(_ now: Date, _ night: (from: Int, to: Int), _ calendar: Calendar)
        -> (isNight: Bool, rest: TimeInterval)
    {
        let time = calendar.dateComponents([.hour, .minute], from: now)
        let minute = (time.hour ?? 0) * 60 + (time.minute ?? 0)
        guard night.from != night.to else { return (false, 86_400) }
        let length = (night.to - night.from + 1440) % 1440
        let since = (minute - night.from + 1440) % 1440
        let isNight = since < length
        return (isNight, TimeInterval((isNight ? length : 1440) - since) * 60)
    }
}
