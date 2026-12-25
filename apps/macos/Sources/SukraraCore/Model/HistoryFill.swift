// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What the automatic history fill remembers (#299): the site it is about, the days already asked, the person's
/// *Stop*, its back-off, and how far its one read-back of everything has got. Kept in the source's own state (the
/// Nightscout source's `state.json`).
public struct FillMemory: Codable, Equatable, Sendable {
    /// The site (its root) this memory is about; another starts over.
    public var account: String
    /// Days asked for once they had ended (`yyyy-MM-dd`, local) → the 5-minute stretches held of them right after.
    public var settled: [String: Int]
    /// The person stopped a read-back: nothing starts by itself until they bring the history back by hand.
    public var off: Bool
    /// Read-backs in a row that didn't finish.
    public var failures: Int
    /// The last start by itself (epoch s, 0 = never).
    public var triedAt: TimeInterval
    /// Days asked (`yyyy-MM-dd`) → when (epoch s): one asked under `retryOpen` ago isn't asked again yet.
    public var asked: [String: TimeInterval]
    /// The source's whole history came back once, to its first reading (`HistoryFill.plan`): missing days only after.
    public var whole: Bool
    /// A read-back of everything under way: the epoch s it got back to (what is older comes next; kept through the
    /// app ending, a failure and a stop); 0 = none under way.
    public var wholeTo: TimeInterval

    public init(
        account: String = "", settled: [String: Int] = [:], off: Bool = false, failures: Int = 0,
        triedAt: TimeInterval = 0, asked: [String: TimeInterval] = [:], whole: Bool = false, wholeTo: TimeInterval = 0
    ) {
        self.account = account
        self.settled = settled
        self.off = off
        self.failures = failures
        self.triedAt = triedAt
        self.asked = asked
        self.whole = whole
        self.wholeTo = wholeTo
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        account = try c.decodeIfPresent(String.self, forKey: .account) ?? ""
        settled = try c.decodeIfPresent([String: Int].self, forKey: .settled) ?? [:]
        off = try c.decodeIfPresent(Bool.self, forKey: .off) ?? false
        failures = try c.decodeIfPresent(Int.self, forKey: .failures) ?? 0
        triedAt = try c.decodeIfPresent(TimeInterval.self, forKey: .triedAt) ?? 0
        asked = try c.decodeIfPresent([String: TimeInterval].self, forKey: .asked) ?? [:]
        whole = try c.decodeIfPresent(Bool.self, forKey: .whole) ?? false
        wholeTo = try c.decodeIfPresent(TimeInterval.self, forKey: .wholeTo) ?? 0
    }
}

/// What a fill reads next (`HistoryFill.plan`, fill.json `plan`).
public enum FillPlan: Equatable, Sendable {
    /// Nothing now (not due, stopped, someone else's source not asked for).
    case none
    /// The missing days of the look-back (`HistoryFill.missing`).
    case missing
    /// Everything the source has older than `until`, newest first.
    case whole(until: Date)
}

/// What the automatic fill is doing, for Settings › Source.
public enum FillStatus: String, Sendable, Equatable, CaseIterable {
    /// No automatic fill (not read yet, signed out).
    case none
    /// Missing days come back by themselves.
    case fills
    case running
    /// The person stopped it.
    case stopped
    /// The last tries didn't finish: it tries again later.
    case retrying

    /// Only the person's own ask can bring the days now (Android's home tip shows then; the Mac has no tip).
    public var needsHand: Bool { self == .none || self == .stopped || self == .retrying }

    public static func of(online: Bool, running: Bool, memory: FillMemory) -> FillStatus {
        if running { return .running }
        if !online { return .none }
        if memory.off { return .stopped }
        if memory.failures > 0 { return .retrying }
        return .fills
    }
}

/// THE automatic fill's rules (#299, contracts/history/fill.json; Android's `HistoryFill` passes the same cases): the
/// days of the kept history whose part older than the live window holds under `minCover` of its 5-minute stretches
/// come back by themselves; a day asked once it had ended is settled while the device still holds what it held then;
/// a stop sticks, failures back off, two starts by itself are `minGap` apart.
public enum HistoryFill {
    /// The live window: the source's own read brings it.
    public static let live: TimeInterval = 86_400
    /// A day asked this recently isn't asked again yet (today never settles: not at every read).
    public static let retryOpen: TimeInterval = 2 * 3600
    public static let minCover = 0.8
    public static let settleAfter: TimeInterval = 7_200
    public static let backOff: [TimeInterval] = [3_600, 14_400, 86_400]
    public static let minGap: TimeInterval = 1_800
    static let slotsPerHour = 12

    /// `memory` when it is about `account`, else a fresh one for it.
    public static func memory(_ memory: FillMemory?, for account: String) -> FillMemory {
        if let memory, memory.account == account { return memory }
        return FillMemory(account: account)
    }

    /// A fill may start by itself now.
    public static func due(_ m: FillMemory, now: Date) -> Bool {
        if m.off { return false }
        if m.triedAt == 0 { return true }
        let since = now.timeIntervalSince1970 - m.triedAt
        if since < minGap { return false }
        if m.failures == 0 { return true }
        return since >= backOff[min(m.failures, backOff.count) - 1]
    }

    /// What a source that keeps more than the look-back (Nightscout) reads next, when `due`: a read-back of everything
    /// under way goes on where it got to (`wholeTo`); an `own` source's whole history once, from where the live window
    /// starts; then only the missing days. Not `own`: nothing by itself (the Mac's Nightscout source is always its own:
    /// it never asks whose).
    public static func plan(_ m: FillMemory, own: Bool, now: Date) -> FillPlan {
        guard due(m, now: now) else { return .none }
        if m.wholeTo > 0 { return .whole(until: Date(timeIntervalSince1970: m.wholeTo)) }
        guard own else { return .none }
        return m.whole ? .missing : .whole(until: now.addingTimeInterval(-live))
    }

    /// The person's *Bring Back Your History* at `now`: their stop and the back-off are lifted (it starts now), and a
    /// read-back of everything goes on where it got to, else starts from where the live window starts.
    public static func ask(_ m: FillMemory, now: Date) -> FillMemory {
        var out = m
        out.off = false
        out.failures = 0
        out.triedAt = 0
        if out.wholeTo <= 0 { out.wholeTo = now.timeIntervalSince1970 - live }
        return out
    }

    /// `m` with a read-back of everything got back to `t` (rounded up to the second: the second holding it is read
    /// again). Further back than before, the failures on the way are forgotten: they weren't in a row.
    public static func reached(_ m: FillMemory, _ t: Date) -> FillMemory {
        var out = m
        out.wholeTo = ceil(t.timeIntervalSince1970)
        if out.wholeTo < m.wholeTo { out.failures = 0 }
        return out
    }

    /// `m` after a read-back of everything reached the source's first reading.
    public static func wholeDone(_ m: FillMemory) -> FillMemory {
        var out = m
        out.whole = true
        out.wholeTo = 0
        out.failures = 0
        return out
    }

    /// The missing days of the `days` up to today (oldest first, `yyyy-MM-dd`) from the stretches held per epoch hour.
    /// `leftOut`: where the live channel's span starts when it left out what came before (CareLink on Android, two
    /// pump clocks it couldn't tell apart): the part of a day before it counts too. A day `asked` under `retryOpen` ago
    /// waits.
    public static func missing(
        now: Date, zone: TimeZone, slots: [Int: Int], settled: [String: Int], days: Int, leftOut: Date? = nil,
        asked: [String: TimeInterval] = [:]
    ) -> [String] {
        var liveFrom = Int(floor((now.timeIntervalSince1970 - live) / 3600))
        if let leftOut { liveFrom = max(liveFrom, Int(ceil(leftOut.timeIntervalSince1970 / 3600))) }
        let today = day(of: now, zone)
        return (0..<days).reversed().map { shift(today, by: -$0, zone) }.filter { d in
            if let at = asked[d], now.timeIntervalSince1970 - at < retryOpen { return false }
            let (first, end) = hours(d, zone)
            let old = min(end, liveFrom)
            if old <= first { return false }
            let held = (first..<old).reduce(0) { $0 + min(slotsPerHour, slots[$1] ?? 0) }
            if Double(held) >= minCover * Double((old - first) * slotsPerHour) { return false }
            guard let was = settled[d] else { return true }
            return self.held(d, zone: zone, slots: slots) < was
        }
    }

    /// The stretches held of the whole day `d`.
    public static func held(_ d: String, zone: TimeZone, slots: [Int: Int]) -> Int {
        let (first, end) = hours(d, zone)
        return (first..<end).reduce(0) { $0 + min(slotsPerHour, slots[$1] ?? 0) }
    }

    /// `m` with the days `asked` settled as held now: each that ended `settleAfter` before `now`; older than `days` go.
    public static func settle(
        _ m: FillMemory, asked: [String], now: Date, zone: TimeZone, slots: [Int: Int], days: Int
    ) -> FillMemory {
        let oldest = shift(day(of: now, zone), by: -(days - 1), zone)
        var out = m
        for d in asked where start(shift(d, by: 1, zone), zone).addingTimeInterval(settleAfter) <= now {
            out.settled[d] = held(d, zone: zone, slots: slots)
        }
        out.settled = out.settled.filter { $0.key >= oldest }
        return out
    }

    /// Epoch hour → the 5-minute stretches holding a reading.
    public static func slots(_ readings: [Reading]) -> [Int: Int] {
        var sets: [Int: Set<Int>] = [:]
        for r in readings {
            let t = Int(floor(r.t.timeIntervalSince1970))
            sets[Int(floor(Double(t) / 3600)), default: []].insert(Int(floor(Double(t) / 300)))
        }
        return sets.mapValues(\.count)
    }

    // MARK: local days

    static func calendar(_ zone: TimeZone) -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }

    /// The local day of `date` (`yyyy-MM-dd`).
    public static func day(of date: Date, _ zone: TimeZone) -> String {
        let c = calendar(zone).dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    /// When the local day `d` starts.
    public static func start(_ d: String, _ zone: TimeZone) -> Date {
        let p = d.split(separator: "-").compactMap { Int($0) }
        let c = calendar(zone)
        return c.date(from: DateComponents(year: p[0], month: p[1], day: p[2])) ?? .distantPast
    }

    /// The day `n` days after `d`.
    public static func shift(_ d: String, by n: Int, _ zone: TimeZone) -> String {
        let c = calendar(zone)
        let s = start(d, zone)
        // noon avoids a clock change's missing or doubled hour
        let noon = c.date(byAdding: .hour, value: 12, to: s) ?? s
        return day(of: c.date(byAdding: .day, value: n, to: noon) ?? noon, zone)
    }

    /// The epoch hours `d` starts in and ends before.
    static func hours(_ d: String, _ zone: TimeZone) -> (Int, Int) {
        let a = start(d, zone).timeIntervalSince1970
        let b = start(shift(d, by: 1, zone), zone).timeIntervalSince1970
        return (Int(floor(a / 3600)), Int(floor(b / 3600)))
    }
}
