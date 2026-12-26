// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// When Dexcom Share is asked next (contracts/sources/dexcomshare/poll.json; Android's `DexcomSharePoll` passes the same
/// cases). Whole seconds, as the contract counts them.
public enum DexcomSharePoll {
    /// A sensor's reading every 5 minutes.
    static let cadence = 300
    public static let margin = 20
    static let marginDown = 5
    static let marginHold = 2
    static let marginMax = 150
    static let retry = [30, 60, 90]
    static let minimum = 15
    static let backoff = [60, 120, 300, 600]
    static let refused = [900]
    static let locked = [1800, 3600]
    static let rateLimitedMin = 600
    static let retired = 1800
    /// After this many odd answers to the readings call a new session is asked for, at most once in `renewEvery`.
    static let renewAfter = 3
    static let renewEvery = 3600
    /// *Sign In* stays greyed this long after the last sign-in a locked account refused (docs/56).
    public static let lockedForm = 900

    /// What the answers taught about how late Share has a reading.
    public struct Timing: Equatable, Sendable {
        /// How long after a reading is due it is asked for.
        public var margin: Int
        /// The readings in a row that were there at their first call.
        public var streak: Int
        /// The calls in a row that didn't have the reading due.
        public var misses: Int

        public init(margin: Int = DexcomSharePoll.margin, streak: Int = 0, misses: Int = 0) {
            self.margin = margin
            self.streak = streak
            self.misses = misses
        }

        /// After an answer at `now` whose newest reading is `found`, `before` the newest known before it (nil = none). A
        /// reading that wasn't there at its call and was at a later one says how late Share has it: the margin goes half
        /// the way there. In time `marginHold` times in a row: a little sooner again. One more than a cadence old says
        /// nothing (a phone that was away caught up).
        public func learned(now: Int, before: Int?, found: Int?) -> Timing {
            guard let found, let before, found > before else {
                let late = before.map { now >= DexcomSharePoll.due($0, now: now, margin: margin) } ?? false
                return Timing(margin: margin, streak: streak, misses: late ? misses + 1 : misses)
            }
            let age = now - found
            if misses > 0 {
                guard age <= cadence else { return Timing(margin: margin) }
                return Timing(margin: min(margin + max(0, age - margin + 1) / 2, marginMax))
            }
            if streak + 1 >= marginHold { return Timing(margin: max(margin - marginDown, DexcomSharePoll.margin)) }
            return Timing(margin: margin, streak: streak + 1)
        }
    }

    /// When the reading after `newest` should be there. One stamped ahead of this clock counts as now.
    static func due(_ newest: Int, now: Int, margin: Int) -> Int { min(newest, now) + cadence + margin }

    /// Seconds to the call after an answer: the reading due isn't there: again after each of `retry`, then once for each
    /// reading due.
    static func timed(now: Int, newest: Int?, timing: Timing) -> Int {
        guard let newest else { return cadence }
        var at = due(newest, now: now, margin: timing.margin)
        if at > now { return max(at - now, minimum) }
        if timing.misses <= retry.count { return retry[max(timing.misses, 1) - 1] }
        while at - now < minimum { at += cadence }
        return at - now
    }

    /// Whether the next round asks for a new session although nobody said the kept one is over: `odd` = the odd answers
    /// since the last good one (`DexcomShareAnswer.odd`), `renewed` = when the last such try was (nil = never).
    public static func renews(odd: Int, now: Int, renewed: Int?) -> Bool {
        odd >= renewAfter && renewed.map { now - $0 >= renewEvery } ?? true
    }

    /// Seconds to the next call after a round that ended in `outcome`; nil = only when the person acts. `failures` = the
    /// rounds in a row that ended in it. A refused password is tried once more by itself (a server in trouble has refused
    /// good ones), and never again. A locked account: long waits, a try during the lock makes it longer.
    public static func after(
        _ outcome: DexcomShareRound.Outcome?, failures: Int = 1, now: Int = 0, newest: Int? = nil,
        timing: Timing = Timing(), retryAfter: TimeInterval? = nil
    ) -> Int? {
        func step(_ waits: [Int]) -> Int { waits[min(max(failures, 1) - 1, waits.count - 1)] }
        switch outcome {
        case nil: return nil
        case .ok: return timed(now: now, newest: newest, timing: timing)
        case .refused: return failures <= refused.count ? refused[max(failures, 1) - 1] : nil
        case .retired: return retired
        case .rateLimited: return max(rateLimitedMin, Int((retryAfter ?? 0).rounded(.up)))
        case .locked: return step(locked)
        case .network, .server: return step(backoff)
        }
    }
}

/// What the sign-ins of one account left behind (poll.json `tries`; Android's `DexcomTries` passes the same cases), kept
/// with it: a restart grants no try. Refusals and locks are counted apart, and only a sign-in Dexcom took clears them: a
/// lock, no network or a server in trouble between two refusals never makes the next one the first again.
public struct DexcomShareTries: Codable, Equatable, Sendable {
    public private(set) var refusals = 0
    /// Epoch seconds, as every time here.
    private var refusedAt = 0
    public private(set) var locks = 0
    private var lockedAt = 0

    public init() {}

    /// After a sign-in that met `outcome`; anything but a refusal or a lock leaves it as it is.
    public func after(_ outcome: DexcomShareRound.Outcome?, now: Int) -> DexcomShareTries {
        var t = self
        switch outcome {
        case .refused: (t.refusals, t.refusedAt) = (refusals + 1, now)
        case .locked: (t.locks, t.lockedAt) = (locks + 1, now)
        default: break
        }
        return t
    }

    /// After a round that ended so.
    public func after(_ end: DexcomShareRound.End, now: Int) -> DexcomShareTries {
        (end.signedIn ? DexcomShareTries() : self).after(end.outcome, now: now)
    }

    /// Seconds until the source may sign in by itself: both waits count, the longer one holds. 0 = now, nil = never, only
    /// the person. A clock set back never makes a wait longer than it was.
    public func wait(now: Int) -> Int? {
        func left(_ outcome: DexcomShareRound.Outcome, _ count: Int, _ at: Int) -> Int? {
            guard count > 0 else { return 0 }
            return DexcomSharePoll.after(outcome, failures: count).map { min($0, max(0, at + $0 - now)) }
        }
        guard let refused = left(.refused, refusals, refusedAt), let locked = left(.locked, locks, lockedAt) else {
            return nil
        }
        return max(refused, locked)
    }
}
