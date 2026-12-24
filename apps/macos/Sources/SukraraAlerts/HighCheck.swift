// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The wearer's pump as the check needs it: she uses one, and when the set went in (`start`, nil = not known).
public struct PumpSetNow: Equatable, Sendable {
    public var start: Date?
    public init(start: Date?) { self.start = start }
}

/// What the check does (SPEC §9): ask (without sound when her Alert sources quiet highs), show again, take it away.
public enum HighCheckEffect: Equatable, Sendable {
    case ask(quiet: Bool)
    /// On screen again without sound after a restart (unless swiped away).
    case resume
    case clear
}

/// THE unexplained-high checklist (contracts/alerts/SPEC.md §9, docs/50 "Alerts and prompts"; Android's HighCheck the
/// same), pure: a pump wearer's high that isn't coming down some time after a bolus she gave, on a set past day 1,
/// asks once per high to check the site, the tubing and ketones. Never a dose. Runs on her own device only.
public struct HighCheck: Sendable {
    /// At or above this (or a HI): ISPAD's 14 mmol/L, pump makers' and clinics' "unexplained 250" (SPEC §9).
    public static let highMgdl = 250.0
    /// Her newest bolus at least this long ago (rapid insulin works within 1–2 h) …
    public static let afterS: TimeInterval = 90 * 60
    /// … and at most this long ago (a rapid dose's action is over by then).
    public static let withinS: TimeInterval = 4 * 3600
    /// The set's day from which it asks: day 0 is the day it went in (contracts/pump "Set days").
    public static let fromDay: Int64 = 2
    /// Coming down: at least this much lower than `fallS` before (a reading 10–20 min before).
    public static let fallMgdl = 10.0
    public static let fallS: TimeInterval = 15 * 60
    public static let fallFromS: TimeInterval = 10 * 60
    public static let fallToS: TimeInterval = 20 * 60

    /// The check as saved: asked in this high, up on screen, swiped away, when it asked, its own recent readings.
    public struct State: Codable, Equatable, Sendable {
        public var asked = false
        public var up = false
        public var seen = false
        public var askedAt: Date = .distantPast
        public var recent: [GlucoseSample] = []
        public init() {}
    }

    public private(set) var state: State

    public init(_ saved: State? = nil) { state = saved ?? State() }

    /// Its notification is up now.
    public var showing: Bool { state.up && !state.seen }

    /// A new reading (an older one is kept too: it may be the reference a fall is read from).
    public mutating func reading(_ r: GlucoseSample) {
        var all = state.recent.filter { $0.at != r.at } + [r]
        all.sort { $0.at < $1.at }
        let newest = all.last!.at
        state.recent = all.filter { newest.timeIntervalSince($0.at) <= Self.fallToS }
    }

    /// The clock was set back by `d`: what it keeps moves with it, as the engine's times (`AlertEngine.observeClock`).
    public mutating func shiftBack(_ d: TimeInterval) {
        if state.asked { state.askedAt.addTimeInterval(-d) }
        for i in state.recent.indices { state.recent[i].at.addTimeInterval(-d) }
    }

    /// The rules at `now`: `s` this device's alert settings, `pump` the wearer's pump (nil = not a pump wearer, or not
    /// her own device), `boluses` the times of the boluses she gave (rapid treatments: never an automatic dose),
    /// `muteAllUntil` this device's Mute all, `zone` for the set's days.
    public mutating func evaluate(
        _ s: AlertSettings, pump: PumpSetNow?, boluses: [Date], muteAllUntil: Date?, now: Date, zone: TimeZone
    ) -> [HighCheckEffect] {
        var out: [HighCheckEffect] = []
        let r = state.recent.last.flatMap { now.timeIntervalSince($0.at) <= AlertEngine.freshness ? $0 : nil }
        guard let pump, s.on, s.highCheck else {
            clear(&out)
            return out
        }
        // the high is over: back under the high alert's threshold (or 250 when that is higher)
        if let r, !GlucoseRange.isHi(r.mgdl), r.mgdl < min(s[.high].threshold, Self.highMgdl) {
            clear(&out)
            state.asked = false
            return out
        }
        // she changed the set since it asked: that was the answer
        if state.up, let start = pump.start, start > state.askedAt { clear(&out) }
        let muted = muteAllUntil.map { $0 > now } ?? false
        if !state.asked, let r, !muted, due(r, pump, boluses, s, now, zone) {
            state.asked = true
            state.up = true
            state.seen = false
            state.askedAt = now
            out.append(.ask(quiet: s.ring(.high) == .silent))
        }
        return out
    }

    private func due(
        _ r: GlucoseSample, _ pump: PumpSetNow, _ boluses: [Date], _ s: AlertSettings, _ now: Date, _ zone: TimeZone
    ) -> Bool {
        if !GlucoseRange.isHi(r.mgdl), r.mgdl < Self.highMgdl { return false }
        guard let bolus = boluses.filter({ $0 <= now }).max() else { return false }
        let since = now.timeIntervalSince(bolus)
        if since < Self.afterS || since > Self.withinS { return false }
        if falling(r) != false { return false }
        guard let start = pump.start else { return true }
        let t = Int64(now.timeIntervalSince1970)
        let day =
            PumpDays.dayOf(t, dayStartMin: s.night.to, zone: zone)
            - PumpDays.dayOf(Int64(start.timeIntervalSince1970), dayStartMin: s.night.to, zone: zone)
        return day >= Self.fromDay
    }

    /// Whether the readings are coming down: the newest at least `fallMgdl` below the reading nearest `fallS` before
    /// it (one taken 10–20 min before); nil = no such reading (a gap): can't tell, so it waits.
    private func falling(_ r: GlucoseSample) -> Bool? {
        let ref = state.recent
            .filter { (Self.fallFromS...Self.fallToS).contains(r.at.timeIntervalSince($0.at)) }
            .min { abs(r.at.timeIntervalSince($0.at) - Self.fallS) < abs(r.at.timeIntervalSince($1.at) - Self.fallS) }
        guard let ref else { return nil }
        return r.mgdl <= ref.mgdl - Self.fallMgdl
    }

    /// The person dismissed it: it stays away (it asks once per high).
    public mutating func seen() { state.seen = true }

    /// After a restart: still up, shown again without sound (unless dismissed).
    public func resume() -> [HighCheckEffect] { showing ? [.resume] : [] }

    /// Not her own glucose any more: it goes, nothing is kept.
    public mutating func clearAll() -> [HighCheckEffect] {
        var out: [HighCheckEffect] = []
        clear(&out)
        state = State()
        return out
    }

    private mutating func clear(_ out: inout [HighCheckEffect]) {
        guard state.up else { return }
        if !state.seen { out.append(.clear) }
        state.up = false
        state.seen = false
    }
}
