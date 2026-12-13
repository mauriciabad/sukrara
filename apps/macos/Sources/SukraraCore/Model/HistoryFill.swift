// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What the automatic history fill remembers (#299): the site it is about, the days already asked, the person's
/// *Stop*, its back-off. Kept in the Nightscout source's `state.json`.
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

    public init(
        account: String = "", settled: [String: Int] = [:], off: Bool = false, failures: Int = 0,
        triedAt: TimeInterval = 0, asked: [String: TimeInterval] = [:]
    ) {
        self.account = account
        self.settled = settled
        self.off = off
        self.failures = failures
        self.triedAt = triedAt
        self.asked = asked
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        account = try c.decodeIfPresent(String.self, forKey: .account) ?? ""
        settled = try c.decodeIfPresent([String: Int].self, forKey: .settled) ?? [:]
        off = try c.decodeIfPresent(Bool.self, forKey: .off) ?? false
        failures = try c.decodeIfPresent(Int.self, forKey: .failures) ?? 0
        triedAt = try c.decodeIfPresent(TimeInterval.self, forKey: .triedAt) ?? 0
        asked = try c.decodeIfPresent([String: TimeInterval].self, forKey: .asked) ?? [:]
    }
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
