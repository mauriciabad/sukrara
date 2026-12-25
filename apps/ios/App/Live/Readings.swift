// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// The readings of one history that the card can show, with their trends and the age each turns old at, kept up to date
/// one reading at a time (a month of them is 45,000).
nonisolated struct Readings: Sendable {
    /// As far back as the chart scrolls.
    static let span = ChartView.maxSpan
    /// How far back a trend and a cadence are worked out from: the reading before that changes neither.
    private static let context: TimeInterval = 2 * 3600

    /// Oldest first, one per time.
    private(set) var all: [Reading] = []
    private(set) var graph: [GraphReading] = []
    var trend = TrendUse(.ownStandard)
    /// How late the source brings one, and how often, until its readings show it.
    var delay: TimeInterval = 60
    var every: TimeInterval?

    var newest: Reading? { all.last }

    /// Adds `new` as the store keeps them: another value at a known time is a correction. Returns those that changed
    /// something.
    mutating func add(_ new: [Reading], now: Date) -> [Reading] {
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
