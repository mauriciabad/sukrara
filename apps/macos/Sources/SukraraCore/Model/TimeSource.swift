// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The time source. Everything that compares against "now" (staleness, alert timers, snoozes) takes a `TimeSource`, so
/// tests drive time with a fake instead of sleeping.
public protocol TimeSource: Sendable {
    var now: Date { get }
    /// A clock that never jumps, in seconds (nil = none): how much time really passed, also when `now` was set back.
    var monotonic: TimeInterval? { get }
    /// How long the Mac has slept in all since it started, in seconds (nil = not known).
    var asleep: TimeInterval? { get }
    /// How far this device's clock is behind the readings' (over 5 min: the person is told); nil = it isn't (`HeardClock`).
    var behind: TimeInterval? { get }
    /// How much later than this device's clock `now` is (s; 0 = it is the clock's): for what goes by that clock alone, a widget.
    var put: TimeInterval { get }
    /// How many times it proved earlier than others had said (`HeardClock`, `TakenAhead`).
    var takenBack: Int { get }
    /// A reading taken `at` came from elsewhere, the newest of its answer; `live` = its phone said so at that very moment.
    func heard(_ at: Date, live: Bool)
    /// The times of all readings of one answer: the newest counts (`heard`), but not one dated later than its server's own time (one
    /// entry with a wrong date).
    func heard(answer times: [Date])
    /// A server answered, `at` by its own clock (its `Date`).
    func served(_ at: Date)
    /// The `newest` reading stored that came from elsewhere, before anything was heard.
    func stored(_ newest: Date)
    /// Another source: what the last one said counts no more.
    func forget()
    /// This device's own clock stamps the readings of the source in use (`own`: an iPhone's sensor): they and the time go by that
    /// one then, whatever anybody else says of it (somebody still followed, an account just signed in).
    func stamps(own: Bool)
}

extension TimeSource {
    public var monotonic: TimeInterval? { nil }
    public var asleep: TimeInterval? { nil }
    public var behind: TimeInterval? { nil }
    public var put: TimeInterval { 0 }
    public var takenBack: Int { 0 }
    public func heard(_ at: Date, live: Bool) {}
    public func heard(answer times: [Date]) { if let newest = times.max() { heard(newest, live: false) } }
    public func served(_ at: Date) {}
    public func stored(_ newest: Date) {}
    public func forget() {}
    public func stamps(own: Bool) {}
}

/// Wall-clock time.
public struct SystemClock: TimeSource {
    public init() {}
    public var now: Date { Date() }
    /// `CLOCK_MONOTONIC`: counts on while the Mac sleeps, never moved by a clock change.
    public var monotonic: TimeInterval? { TimeInterval(clock_gettime_nsec_np(CLOCK_MONOTONIC)) / 1e9 }
    /// `CLOCK_MONOTONIC_RAW` goes on while the Mac sleeps, `CLOCK_UPTIME_RAW` doesn't.
    public var asleep: TimeInterval? {
        let awake = clock_gettime_nsec_np(CLOCK_UPTIME_RAW)
        return max(0, TimeInterval(clock_gettime_nsec_np(CLOCK_MONOTONIC_RAW)) - TimeInterval(awake)) / 1e9
    }
}
