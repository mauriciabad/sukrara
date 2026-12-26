// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization

/// This device's time, put right by the readings that come from elsewhere (#396; contracts/sources/clock.json, Android's
/// `HeardClock`): **it can't be earlier than a reading was when it came, plus the time that has passed since**, measured on the
/// clock that never jumps (`monotonic`). So with this device's clock behind, a reading keeps the age it has, a new one is taken in
/// as what it is, and the alert rules see no jump. With the clock right (or ahead) it is the device's own, to the millisecond.
///
/// Only a source that brings its own times says anything (`heard`): another Sukrara, an account, a site. What this device stamps
/// itself (an iPhone's sensor) goes by its clock, whatever that says (`stamps`); a change of source forgets what was heard (`forget`).
public final class HeardClock: TimeSource {
    /// Two right clocks differ by less (`ClockWatch.tolerance`).
    static let tolerance: TimeInterval = 60
    /// Behind by more than this the person is told.
    static let told: TimeInterval = 300
    /// Two times heard one after the other are of one clock: as far apart as the time that passed between them.
    static let agrees: TimeInterval = 30
    /// A stored reading dated after now, at a start: nobody knows how old it is. As old as this: struck through, never a value of now.
    static let unknownAge: TimeInterval = 600
    /// A stored one dated further ahead than this says nothing about the clock.
    static let kept: TimeInterval = 2 * 86_400
    /// Nor does anything heard that is further ahead: no clock is set back this far, a damaged or absurd time is.
    static let most: TimeInterval = 366 * 86_400

    /// It was `at` when this device's clock said `here` and the one that never jumps `steady`.
    private struct Mark {
        let at: Date
        let here: Date
        let steady: TimeInterval?
        /// A stored reading's time alone: how old it is by now nobody knows.
        var guess = false

        /// What time it is by this mark, with this device's clock at `now`.
        func by(_ now: Date, _ steady: TimeInterval?) -> Date {
            let passed = self.steady.flatMap { was in steady.flatMap { $0 >= was ? $0 - was : nil } }
            return at.addingTimeInterval(passed ?? max(0, now.timeIntervalSince(here)))
        }
    }

    private struct Known {
        var mark: Mark?
        /// A time earlier than `mark`'s, heard once: the next one decides.
        var doubt: Mark?
        /// The last answer of a server, by its own time.
        var server: Mark?
        /// The readings in use are stamped by this device: nobody else's word counts.
        var own = false
        var takenBack = 0

        func now(_ here: Date, _ steady: TimeInterval?) -> Date {
            guard let by = mark?.by(here, steady), by > here.addingTimeInterval(HeardClock.tolerance) else {
                return here
            }
            return by
        }
    }

    private let device: any TimeSource
    private let known = Mutex(Known())

    /// This device's own: one for the whole app, so what its source hears counts for the card and the alerts alike.
    public static let shared = HeardClock(SystemClock())

    public init(_ device: any TimeSource) { self.device = device }

    public var now: Date {
        let here = device.now, steady = device.monotonic
        return known.withLock { $0.now(here, steady) }
    }
    public var monotonic: TimeInterval? { device.monotonic }
    public var asleep: TimeInterval? { device.asleep }

    /// A server that says this clock is right: the other one is ahead.
    public var behind: TimeInterval? {
        let here = device.now, steady = device.monotonic
        return known.withLock { k in
            if let server = k.server?.by(here, steady), Self.near(server, here) { return nil }
            let behind = k.now(here, steady).timeIntervalSince(here)
            return behind > Self.told && k.mark?.guess == false ? behind : nil
        }
    }

    public var put: TimeInterval {
        let here = device.now, steady = device.monotonic
        return known.withLock { $0.now(here, steady).timeIntervalSince(here) }
    }

    public var takenBack: Int { known.withLock { $0.takenBack } }

    public func served(_ at: Date) {
        let here = device.now, steady = device.monotonic
        known.withLock { k in
            k.server = Mark(at: at, here: here, steady: steady)
            // somebody ahead of this device's clock was believed before: it was right
            if Self.near(at, here), k.now(here, steady) != here { Self.set(here, &k, here, steady) }
        }
    }

    public func heard(answer times: [Date]) {
        let here = device.now, steady = device.monotonic
        let latest = known.withLock { $0.server?.by(here, steady) }.map { $0.addingTimeInterval(Self.told) }
        if let newest = times.filter({ $0 <= latest ?? .distantFuture }).max() { heard(newest, live: false) }
    }

    public func heard(_ at: Date, live: Bool) {
        let here = device.now, steady = device.monotonic
        known.withLock { k in
            guard !k.own, at < here.addingTimeInterval(Self.most) else { return }
            let now = k.now(here, steady)
            let said = k.server?.by(here, steady)
            // a server says that this device's clock is right, whatever a reading or the wearer's phone does: nothing moves
            if let said, Self.near(said, here) { return Self.set(here, &k, here, steady) }
            // without one only what is said at that very moment tells the time: a message kept somewhere may be dated by a clock that
            // was ahead then
            guard live || said != nil else { return }
            // the wearer's phone was ahead and is right again: it says the same as this device's clock
            if said == nil, Self.near(at, here) { return Self.set(here, &k, here, steady) }
            let server = live ? nil : said
            func set(_ at: Date) { Self.set(at, &k, here, steady) }
            if let server, at > server.addingTimeInterval(Self.told) {
                // ahead of what a server says too: one entry with a wrong date, an uploader whose clock is fast
            } else if at > now.addingTimeInterval(Self.tolerance) || (k.mark?.guess == true && now != here) {
                set(server.map { max(at, $0) } ?? at)
            } else if now == here {
                // nothing is known better than that this device's clock is right
                if Self.near(at, here) {
                    set(here)
                } else if k.mark.map({ at > $0.by(here, steady) }) ?? true {
                    set(at)
                }
            } else if Self.near(at, now) || server.map({ Self.near($0, now) }) == true {
                set(now)
            } else {
                // earlier than it should be: late, or the clock that was ahead is right again
                let again =
                    k.doubt.map { at > $0.at && abs($0.by(here, steady).timeIntervalSince(at)) <= Self.agrees } ?? false
                if again, live || at > here.addingTimeInterval(-Self.told) {
                    set(at)
                } else {
                    k.doubt = Mark(at: at, here: here, steady: steady)
                }
            }
        }
    }

    public func stored(_ newest: Date) {
        let here = device.now, steady = device.monotonic
        known.withLock { k in
            guard !k.own, k.mark == nil, newest > here.addingTimeInterval(Self.tolerance),
                newest < here.addingTimeInterval(Self.kept)
            else { return }
            k.mark = Mark(at: newest.addingTimeInterval(Self.unknownAge), here: here, steady: steady, guess: true)
        }
    }

    public func forget() {
        known.withLock {
            $0.mark = nil
            $0.doubt = nil
        }
    }

    public func stamps(own: Bool) {
        known.withLock {
            $0.own = own
            guard own else { return }
            $0.mark = nil
            $0.doubt = nil
        }
    }

    /// It is `at` now. Earlier than it was taken to be: somebody's clock was ahead and believed.
    private static func set(_ at: Date, _ k: inout Known, _ here: Date, _ steady: TimeInterval?) {
        if k.now(here, steady).timeIntervalSince(at) > tolerance { k.takenBack += 1 }
        k.mark = Mark(at: at, here: here, steady: steady)
        k.doubt = nil
    }

    private static func near(_ a: Date, _ b: Date) -> Bool { abs(a.timeIntervalSince(b)) <= tolerance }
}

/// What one keeper of readings took in although this device's own clock says that they are of later (#396). If that clock was right
/// after all (`TimeSource.takenBack`: the wearer's was ahead), they go again, as if they had been refused when they came: else the last
/// of them would stay the newest until its time comes, and a new low reach neither the card nor the alert rules.
public struct TakenAhead: Sendable {
    /// Those to forget: these times, and all dated `after` that.
    public struct Wrong: Sendable, Equatable {
        public let times: Set<Date>
        public let after: Date

        public init(times: Set<Date>, after: Date) { (self.times, self.after) = (times, after) }

        public func has(_ t: Date) -> Bool { t > after || times.contains(t) }
    }

    private static let most = 1500
    private var times: Set<Date> = []
    private var seen: Int

    public init(_ clock: any TimeSource) { seen = clock.takenBack }

    /// Readings of `times` came. Ask `wrong` after it.
    public mutating func took(_ times: some Sequence<Date>, _ clock: any TimeSource) {
        let latest = clock.now.addingTimeInterval(HeardClock.tolerance - clock.put)
        for t in times { if t > latest { self.times.insert(t) } else { self.times.remove(t) } }
        if self.times.count > Self.most { self.times = Set(self.times.sorted().suffix(Self.most - 60)) }
    }

    /// Once, after this device's clock proved right: what is to go.
    public mutating func wrong(_ clock: any TimeSource) -> Wrong? {
        let now = clock.takenBack
        guard now != seen else {
            // this device's clock was put right: they were
            if clock.put == 0 { times = [] }
            return nil
        }
        defer { (seen, times) = (now, []) }
        return Wrong(times: times, after: clock.now.addingTimeInterval(HeardClock.tolerance))
    }
}

extension HeardClock {
    /// `shared`'s: for what the app's windows date and count by themselves (a dose logged as *Now* is judged by the alert rules' now).
    public static func rightNow() -> Date { shared.now }
}
