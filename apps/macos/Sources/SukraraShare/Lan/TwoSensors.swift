// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore

/// One sensor's readings as the rule sees them: when each was taken (s, oldest first, on a clock that never jumps) and when the
/// sensor was started (on the same clock).
public struct SensorSeen: Sendable, Equatable {
    public var start: Double
    public var times: [Double]

    public init(start: Double, times: [Double]) {
        self.start = start
        self.times = times
    }
}

/// THE sensor whose readings count when a source reads two at once (#374; contracts/sensor/two-sensors.json, Android's
/// `TwoSensors` is the same). It is decided only here: `next`.
public enum TwoSensors {
    /// The one that counts has given nothing for this long: the other's turn, a minute before it would be said to have ended.
    public static let changeAfter = SensorTiming.stoppedAfter - 60
    /// The other gives readings alone for this long first: both may have been cut off, and the first come back seconds later.
    public static let settle: Double = 180
    /// A longer gap between two readings starts another run (two readings of a 5-minute sensor and some slack).
    public static let runGap: Double = 660
    /// Changed by itself, the other's readings count from this long after the first one's last: a trend never goes over
    /// such a step (contracts/trend), so the difference between two sensors is never an arrow.
    public static let handOver: Double = 751

    /// The sensor that counts at `now`: `counts` was until now (nil = none known), `sensors` by name.
    public static func next(_ counts: String?, _ sensors: [String: SensorSeen], now: Double) -> String? {
        let seen = sensors.filter { !$0.value.times.isEmpty }
        let first = counts.flatMap { seen[$0] }
        if let last = first?.times.last, now - last < changeAfter { return counts }
        var ready = seen.filter { $0.key != counts && now - ($0.value.times.last ?? 0) <= SensorTiming.stoppedAfter }
        if let last = first?.times.last {
            ready = ready.filter { alone($0.value, since: last) }
        }
        return longest(ready) ?? counts
            ?? seen.max { ($0.value.times.last ?? 0) < ($1.value.times.last ?? 0) }?.key
    }

    /// It began after the first one's `last`, or went on without it: its unbroken readings since then span `settle`.
    private static func alone(_ s: SensorSeen, since last: Double) -> Bool {
        guard let first = s.times.first, let newest = s.times.last else { return false }
        var run = newest
        if first > last { return true }
        for t in s.times.reversed() {
            guard run - t <= runGap else { break }
            run = t
        }
        return newest - max(run, last) >= settle
    }

    /// The one started first.
    private static func longest(_ sensors: [String: SensorSeen]) -> String? {
        sensors.min { ($0.value.start, $0.key) < ($1.value.start, $1.key) }?.key
    }
}
