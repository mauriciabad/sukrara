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
            // the wearer's phone was well ahead and is right again: it says the same as this device's clock. (Not for a few minutes: a
            // message that comes a little late would say the same with this clock behind)
            if said == nil, Self.near(at, here), now > here.addingTimeInterval(Self.told) {
                return Self.set(here, &k, here, steady)
            }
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
        let was = k.now(here, steady)
        k.mark = Mark(at: at, here: here, steady: steady)
        k.doubt = nil
        // (a late word with this clock right moves nothing)
        if was.timeIntervalSince(k.now(here, steady)) > tolerance { k.takenBack += 1 }
    }

    private static func near(_ a: Date, _ b: Date) -> Bool { abs(a.timeIntervalSince(b)) <= tolerance }
}

/// What one keeper of readings took in only because somebody else said that it is later than this device's clock says (#396): without
/// that word they'd have been refused as from the future. Once the word proves wrong (`TimeSource.takenBack`: the wearer's clock was
/// ahead, this one right) they are left `out` of what shows and of what the alert rules hear: else the last of them would be the newest
/// until its time comes, and a new low reach neither. Nothing is deleted, and if the word was right after all they are back at once.
///
/// **With this device's clock right no right reading is ever left out:** one is noted only if it is dated over 5 minutes after that
/// clock as it comes. What was read from a history, an import or a sensor of its own never is.
public struct TakenAhead: Sendable {
    /// How far ahead of now a reading is taken in anyway (`reading-in-future`, Android's `EarlierClock.AHEAD`).
    static let limit: TimeInterval = 300
    private static let most = 1500

    private struct Came {
        /// When it came first, on the clock that never jumps: a clock moved by hand meanwhile changes nothing.
        let steady: TimeInterval
        let mgdl: Int
    }

    private var came: [Date: Came] = [:]
    private var seen: Int
    /// The times of those left out.
    public private(set) var out: Set<Date> = []

    public init(_ clock: any TimeSource) { seen = clock.takenBack }

    /// `new` came (or nothing, and the time may have proved another). True: others are left out than before.
    public mutating func took(_ new: [Reading], _ clock: any TimeSource) -> Bool {
        guard let steady = clock.monotonic else { return false }
        let before = out
        let now = clock.now
        let latest = now.addingTimeInterval(Self.limit - clock.put)
        // (the same one told again says nothing new: it is as wrong as it was)
        for r in new where came[r.t]?.mgdl != r.mgdl {
            came[r.t] = r.t > latest ? Came(steady: steady, mgdl: r.mgdl) : nil
            out.remove(r.t)
        }
        if came.count > Self.most {
            for t in came.keys.sorted().prefix(came.count - Self.most + 60) { came[t] = nil }
        }
        let turned = clock.takenBack != seen
        seen = clock.takenBack
        guard turned || !out.isEmpty else { return out != before }
        // from the future still, by what is known now of the moment it came
        let wrong = came.filter { t, one in t > now.addingTimeInterval(one.steady - steady + Self.limit) }.keys
        out = turned ? Set(wrong) : out.intersection(wrong)
        return out != before
    }

    /// `readings` without those left out.
    public func shown(_ readings: [Reading]) -> [Reading] {
        out.isEmpty ? readings : readings.filter { !out.contains($0.t) }
    }
}

extension HeardClock {
    /// `shared`'s: for what the app's windows date and count by themselves (a dose logged as *Now* is judged by the alert rules' now).
    public static func rightNow() -> Date { shared.now }
}
