// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The two clocks a sensor's times need: the phone's, which a person or the network can change, and one that only runs.
public struct SensorClock {
    public var now: () -> TimeInterval
    /// Seconds since some moment, through the phone's sleep, never set.
    public var running: () -> TimeInterval

    public init(now: @escaping () -> TimeInterval, running: @escaping () -> TimeInterval) {
        self.now = now
        self.running = running
    }

    public static var phone: SensorClock {
        SensorClock(
            now: { Date().timeIntervalSince1970 },
            running: { TimeInterval(clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW)) / 1e9 })
    }
}

/// When the sensor started, on the phone's clock as it runs now (Android `SensorStart`): a sensor only counts its own
/// minutes, so every value's time is this start plus the count. The phone's clock may be changed: while the app runs the
/// start moves with it, and after a restart the sensor's own count puts it right.
final class SensorStart {
    /// Off by this much is the same start: the network's small corrections, a value on its way.
    static let jitter: TimeInterval = 30

    private let clock: SensorClock
    private let moved: (TimeInterval) -> Void
    private var start: TimeInterval?
    /// The phone's clock less the running one when `start` was last right.
    private var offset: TimeInterval

    /// `saved`: 0 = not known yet.
    init(saved: TimeInterval, clock: SensorClock, moved: @escaping (TimeInterval) -> Void) {
        self.clock = clock
        self.moved = moved
        start = saved > 0 ? saved : nil
        offset = clock.now() - clock.running()
    }

    var time: TimeInterval? {
        follow()
        return start
    }

    /// The sensor has run for `age` now, or up to `late` longer, or `early` less. The start known stays while it fits.
    func says(age: TimeInterval, late: TimeInterval = 0, early: TimeInterval = SensorStart.jitter) {
        follow()
        let latest = clock.now() - age
        if let start, start >= latest - late - Self.jitter, start <= latest + early { return }
        set(latest)
    }

    /// The sensor had run for `age` when it measured something, maybe a while ago: only a start that would put it in the
    /// future moves.
    func measured(age: TimeInterval, early: TimeInterval = SensorStart.jitter) {
        follow()
        let latest = clock.now() - age
        if let start, start <= latest + early { return }
        set(latest)
    }

    private func follow() {
        let now = clock.now() - clock.running()
        let by = now - offset
        guard abs(by) > Self.jitter else { return }
        offset = now
        if let start { set(start + by) }
    }

    private func set(_ time: TimeInterval) {
        start = time.rounded()
        offset = clock.now() - clock.running()
        moved(time.rounded())
    }
}
