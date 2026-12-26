// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

nonisolated extension Reading {
    /// Its time as the store keeps it, whole milliseconds: after a restart it must be the same reading still.
    var asKept: Reading {
        var kept = self
        kept.t = Date(timeIntervalSince1970: Double(Int64((t.timeIntervalSince1970 * 1000).rounded())) / 1000)
        return kept
    }
}

/// The readings of one history that the card can show, with their trends and the age each turns old at, kept up to date
/// one reading at a time (a month of them is 45,000).
nonisolated struct Readings: Sendable {
    /// As far back as the chart scrolls.
    static let span = ChartView.maxSpan
    /// How far back a trend and a cadence are worked out from: the reading before that changes neither.
    static let context: TimeInterval = 2 * 3600

    /// Oldest first, one per time.
    private(set) var all: [Reading] = []
    private(set) var graph: [GraphReading] = []
    var trend = TrendUse(.ownStandard)
    /// How late the source brings one, and how often, until its readings show it.
    var delay: TimeInterval = 60
    var every: TimeInterval?

    /// This iPhone's clock stamps them: set back, it leaves out those from before.
    var stampedHere = false
    private(set) var earlier = EarlierClock()
    /// The times of those that somebody's clock ahead of the right one had dated.
    private var theirs: Set<Date> = []
    /// Those left out, oldest first.
    private var out: [Reading] = []
    private var watch = ClockWatch()

    /// `stored` as the card shows them, those from `from` on; beside the main actor: a month of them takes a while.
    @concurrent static func worked(_ stored: [Reading], from: Date, _ earlier: EarlierClock?, _ trend: TrendUse) async
        -> [GraphReading]
    {
        let counted = stored.filter { !(earlier?.leavesOut($0.t) ?? false) }.map(GlucoseRange.normalised)
        return TrendRate.annotate(counted, trend).drop { $0.t < from }.map(GraphReading.init)
    }

    /// The same as readings, for the uploads (`UploadHistories`): the arrow a Nightscout site gets is the card's.
    @concurrent static func outgoing(_ stored: [Reading], from: Date, _ earlier: EarlierClock?, _ trend: TrendUse) async
        -> [Reading]
    {
        let counted = stored.filter { !(earlier?.leavesOut($0.t) ?? false) }.map(GlucoseRange.normalised)
        return TrendRate.annotate(counted, trend).filter { $0.t >= from }
    }

    /// The one that came last: with the clock set back, those from before are left out.
    var newest: Reading? { all.last }
    /// Up to when the source needs to fill nothing.
    var since: Date? { newest?.t ?? out.last?.t }

    /// What the store holds, as a start finds it; `earlier`: what was left out then.
    mutating func open(_ stored: [Reading], _ earlier: EarlierClock, now: Date, monotonic: TimeInterval?) {
        self.earlier = earlier
        self.earlier.forget(before: now.addingTimeInterval(-Self.span))
        out = stored.filter { self.earlier.leavesOut($0.t) }
        _ = put(stored.filter { !self.earlier.leavesOut($0.t) }, now: now)
        look(now: now, monotonic: monotonic)
    }

    /// Whether the clock was set back since the last look. True: other readings show.
    @discardableResult
    mutating func look(now: Date, monotonic: TimeInterval?) -> Bool {
        let back = watch.observe(now, monotonic: monotonic)
        guard stampedHere else { return false }
        // set back with the app not running: no reading of this clock is ahead of it
        let isAhead = all.last.map { $0.t > now.addingTimeInterval(EarlierClock.tolerance) } ?? false
        guard back > 0 || isAhead else { return false }
        earlier.wentBack(back > 0 ? back : nil, all.map(\.t), now: now)
        return sort()
    }

    private func leavesOut(_ t: Date) -> Bool { earlier.leavesOut(t) || theirs.contains(t) }

    /// Puts each reading where it belongs.
    private mutating func sort() -> Bool {
        let gone = all.filter { leavesOut($0.t) }
        let back = out.filter { !leavesOut($0.t) }
        guard !gone.isEmpty || !back.isEmpty else { return false }
        out = (out.filter { leavesOut($0.t) } + gone).sorted { $0.t < $1.t }
        all = (all.filter { !leavesOut($0.t) } + back).sorted { $0.t < $1.t }
        graph = []
        workAll()
        return true
    }

    /// Adds `new` as the store keeps them: another value at a known time is a correction. Returns those that changed
    /// something.
    mutating func add(_ new: [Reading], now: Date) -> [Reading] {
        guard stampedHere else {
            // (one told again that is left out stays so)
            return put(theirs.isEmpty ? new : new.filter { !theirs.contains($0.t) }, now: now)
        }
        let counted = new.map(GlucoseRange.normalised).compactMap { one -> Reading? in
            var one = one
            // stamped before the clock was set back, and only now here
            if one.t > now.addingTimeInterval(EarlierClock.tolerance) { one.t = now }
            let old = out.first { $0.t == one.t }
            guard earlier.takes(one.t, isOther: old?.mgdl != one.mgdl, now: now) else { return nil }
            return one
        }
        out.removeAll { !earlier.leavesOut($0.t) }
        let changed = put(counted, now: now)
        if let newest {
            earlier.reached(newest.t, all.map(\.t))
            _ = sort()
        }
        return changed
    }

    /// Leaves out those that a clock ahead of the right one had dated (`TakenAhead`, #396). True: other readings show.
    mutating func leaveOut(_ times: Set<Date>) -> Bool {
        theirs = times
        return sort()
    }

    private mutating func put(_ new: [Reading], now: Date) -> [Reading] {
        let oldest = now.addingTimeInterval(-Self.span)
        var changed: [Date: Reading] = [:]
        for one in new.map(GlucoseRange.normalised) {
            if let i = index(of: one.t), all[i].mgdl == one.mgdl { changed[one.t] = nil } else { changed[one.t] = one }
        }
        let shown = changed.values.filter { $0.t >= oldest }.sorted { $0.t < $1.t }
        if let first = shown.first {
            let at = lowerBound(first.t)
            let tail = all[at...].filter { changed[$0.t] == nil } + shown
            all.replaceSubrange(at..., with: tail.sorted { $0.t < $1.t })
            work(from: at)
        }
        let gone = lowerBound(oldest)
        if gone > 0 {
            all.removeFirst(gone)
            graph.removeFirst(gone)
        }
        return Array(changed.values)
    }

    /// Works everything out again: the trend setting changed.
    mutating func workAll() { work(from: 0) }

    private mutating func work(from at: Int) {
        guard at < all.count else {
            graph.removeLast(graph.count - at)
            return
        }
        let start = lowerBound(all[at].t.addingTimeInterval(-Self.context))
        let worked = TrendRate.annotate(Array(all[start...]), trend)
        let drawn = Freshness.withStale(worked.map(GraphReading.init), delay: delay, start: every)
        all.replaceSubrange(at..., with: worked[(at - start)...])
        graph.replaceSubrange(min(at, graph.count)..., with: drawn[(at - start)...])
    }

    private func index(of t: Date) -> Int? {
        let i = lowerBound(t)
        return i < all.count && all[i].t == t ? i : nil
    }

    private func lowerBound(_ t: Date) -> Int {
        var (low, high) = (0, all.count)
        while low < high {
            let middle = (low + high) / 2
            if all[middle].t < t { low = middle + 1 } else { high = middle }
        }
        return low
    }
}
