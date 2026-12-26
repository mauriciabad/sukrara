// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation

/// Where imported history came from. The raw value is the origin's id: its readings rank as `import-<id>`
/// (contracts/sources/dedup.json).
public enum ImportSource: String, Codable, Sendable {
    /// LibreView's *Download glucose data* file.
    case libreView = "libreview"
    /// A Sukrara export (contracts/export).
    case file
    /// CareLink's *Data export (CSV)*: a MiniMed pump's glucose, boluses and meals. Its entries are the pump's: nobody changes them.
    case careLink = "carelink"
    /// A Tidepool account, all of it.
    case tidepool
    /// What a Tandem pump sent to Tandem Source.
    case tandem
}

/// An entry a file brings, with the device that wrote it: two entries of one device are two events, those of two may be
/// one.
public struct ImportEntry: Equatable, Sendable {
    public var treatment: Treatment
    public var device: String

    public init(_ treatment: Treatment, device: String = "") {
        self.treatment = treatment
        self.device = device
    }
}

/// THE rules of an import, Android's `HistoryImport` without a pump's own report (contracts/history/glucose-files.json
/// has the cases of both). Nothing is counted twice, no real dose is swallowed, and an import run twice changes
/// nothing.
public enum ImportRules {
    /// How far apart (s) two entries may be and still be the same one (as Nightscout linking).
    public static let sameEntry: Int64 = 120
    static let insulinUnits = 0.05
    static let carbGrams = 0.5
    /// Imported readings are at least this old: the alerts and the current value are the source's.
    public static let newestAge: TimeInterval = 15 * 60

    /// Those of `new` that fill a gap in `stored` (both oldest first): no measurement of `stored` within 2 minutes, not
    /// between two of its readings at most 5:30 apart; and of two of `new` within 2 minutes the first. `last` = when
    /// the one kept before was, for a history read in parts.
    public static func filling<T>(
        _ stored: [T], with new: [T], after last: TimeInterval? = nil, at time: (T) -> TimeInterval
    ) -> [T] {
        var out: [T] = []
        out.reserveCapacity(new.count)
        var last = last
        // the first stored one at or after the reading looked at
        var next = 0
        for r in new {
            let t = time(r)
            while next < stored.count, time(stored[next]) < t { next += 1 }
            let before = next > 0 ? time(stored[next - 1]) : -.infinity
            let after = next < stored.count ? time(stored[next]) : .infinity
            guard t - before > ReadingRank.window, after - t > ReadingRank.window, after - before > ReadingRank.gap,
                t - (last ?? -.infinity) > ReadingRank.window
            else { continue }
            last = t
            out.append(r)
        }
        return out
    }

    public static func filling(_ stored: [Reading], with new: [Reading], after last: Date? = nil) -> [Reading] {
        filling(stored, with: new, after: last?.timeIntervalSince1970) { $0.t.timeIntervalSince1970 }
    }

    /// `stored` with what `new` fills in it, oldest first.
    public static func joined<T>(_ stored: [T], _ new: [T], at time: (T) -> TimeInterval) -> [T] {
        let filling = filling(stored, with: new, at: time)
        return filling.isEmpty ? stored : merged(stored, filling) { time($0) < time($1) }
    }

    public static func joined(_ stored: [Reading], _ new: [Reading]) -> [Reading] {
        joined(stored, new) { $0.t.timeIntervalSince1970 }
    }

    /// Two sorted lists as one.
    public static func merged<T>(_ a: [T], _ b: [T], by comesFirst: (T, T) -> Bool) -> [T] {
        var out: [T] = []
        out.reserveCapacity(a.count + b.count)
        var (i, j) = (0, 0)
        while i < a.count, j < b.count {
            if comesFirst(b[j], a[i]) {
                out.append(b[j])
                j += 1
            } else {
                out.append(a[i])
                i += 1
            }
        }
        out += a[i...]
        out += b[j...]
        return out
    }

    /// The entries of `new` that aren't in `stored` yet (every one kept, deleted ones too: a deleted entry stays
    /// deleted). One whose id is stored is that entry; the others are paired with the stored ones **one to one**
    /// (`pairs`), each device's on their own: a second equal dose is never taken for the first one's copy. Oldest
    /// first.
    public static func entries(_ stored: [Treatment], adding new: [ImportEntry]) -> [Treatment] {
        let known = Set(stored.map(\.id))
        var seen = Set<String>()
        let batch = new.sorted { order($0.treatment, $1.treatment) }.filter { seen.insert($0.treatment.id).inserted }
        var add: [Treatment] = []
        for (_, device) in Dictionary(grouping: batch, by: \.device).sorted(by: { $0.key < $1.key }) {
            let ids = Set(device.map(\.treatment.id))
            let free = device.map(\.treatment).filter { !known.contains($0.id) }
            let copies = pairs(stored.filter { !ids.contains($0.id) } + add, free)
            add += free.filter { !copies.contains($0.id) }
        }
        return add.sorted(by: order)
    }

    private static func order(_ a: Treatment, _ b: Treatment) -> Bool { (a.t, a.id) < (b.t, b.id) }

    /// The ids of `new` (one device's) that are a copy of one of `stored`, one to one: of every way to pair them in
    /// their order in time, the one that pairs the most, then the nearest.
    static func pairs(_ stored: [Treatment], _ new: [Treatment]) -> Set<String> {
        var out = Set<String>()
        let mine = Dictionary(grouping: new, by: \.k)
        for (kind, theirs) in Dictionary(grouping: stored, by: \.k) {
            guard let es = mine[kind]?.sorted(by: order) else { continue }
            let rs = theirs.sorted(by: order)
            // stretches with nothing near on either side are paired on their own
            var from = 0
            var r0 = 0
            while from < es.count {
                var to = from + 1
                while to < es.count, es[to].t <= es[to - 1].t + 2 * sameEntry { to += 1 }
                while r0 < rs.count, rs[r0].t < es[from].t - sameEntry { r0 += 1 }
                var r1 = r0
                while r1 < rs.count, rs[r1].t <= es[to - 1].t + sameEntry { r1 += 1 }
                pair(Array(rs[r0..<r1]), Array(es[from..<to]), &out)
                from = to
            }
        }
        return out
    }

    /// More of both than this within minutes of each other is nobody's day: each then takes the next one in time.
    private static let mostPaired = 1_000_000

    private static func pair(_ rs: [Treatment], _ es: [Treatment], _ out: inout Set<String>) {
        guard !rs.isEmpty, !es.isEmpty else { return }
        guard rs.count * es.count <= mostPaired else {
            var next = 0
            for e in es {
                while next < rs.count, rs[next].t < e.t - sameEntry { next += 1 }
                if next < rs.count, rs[next].t <= e.t + sameEntry, alike(rs[next], e) {
                    out.insert(e.id)
                    next += 1
                }
            }
            return
        }
        // of the first i stored and j new: how many pair, and how far apart those are in all
        struct Best: Equatable {
            var count = 0
            var cost: Int64 = 0
            func isBetter(than other: Best) -> Bool {
                count > other.count || (count == other.count && cost < other.cost)
            }
        }
        var best = [[Best]](repeating: [Best](repeating: Best(), count: es.count + 1), count: rs.count + 1)
        for i in 1...rs.count {
            for j in 1...es.count {
                var now = best[i - 1][j]
                if best[i][j - 1].isBetter(than: now) { now = best[i][j - 1] }
                let apart = abs(rs[i - 1].t - es[j - 1].t)
                if apart <= sameEntry, alike(rs[i - 1], es[j - 1]) {
                    let paired = Best(count: best[i - 1][j - 1].count + 1, cost: best[i - 1][j - 1].cost + apart)
                    if paired.isBetter(than: now) { now = paired }
                }
                best[i][j] = now
            }
        }
        var (i, j) = (rs.count, es.count)
        while i > 0, j > 0 {
            if best[i][j] == best[i - 1][j] {
                i -= 1
            } else if best[i][j] == best[i][j - 1] {
                j -= 1
            } else {
                out.insert(es[j - 1].id)
                i -= 1
                j -= 1
            }
        }
    }

    /// The same kind and amount (a file rounds them), or the same note.
    static func alike(_ a: Treatment, _ b: Treatment) -> Bool {
        guard a.k == b.k else { return false }
        return switch a.k {
        case .rapid, .long: abs(a.a - b.a) <= insulinUnits + 1e-9
        case .carbs: abs(a.a - b.a) <= carbGrams + 1e-9
        case .note:
            a.n.trimmingCharacters(in: .whitespacesAndNewlines) == b.n.trimmingCharacters(in: .whitespacesAndNewlines)
        case .site: true
        }
    }

    /// The id of an entry the file says `key` about: the same on every device and at every import of it (a name-based
    /// UUID).
    static func entryId(_ source: ImportSource, _ key: String) -> String {
        var bytes = Array(Insecure.MD5.hash(data: Data("sukrara-import|\(source.rawValue)|\(key)".utf8)))
        bytes[6] = bytes[6] & 0x0F | 0x30
        bytes[8] = bytes[8] & 0x3F | 0x80
        let hex = bytes.map { String(format: "%02x", $0) }.joined()
        let cuts = [0, 8, 12, 16, 20, 32]
        return zip(cuts, cuts.dropFirst()).map { from, to in
            String(hex[hex.index(hex.startIndex, offsetBy: from)..<hex.index(hex.startIndex, offsetBy: to)])
        }.joined(separator: "-")
    }
}

/// The time zone a file's local times were written in, Android's `FileClock` (#315). LibreView's file has the Libre
/// phone's wall clock and no zone, so it is read in this phone's; the days of a trip are then hours off. Each day's
/// readings are lined up with those kept here: when they agree a whole number of quarter hours away and not where they
/// are, the day moves, its entries too.
public struct FileClock: Sendable {
    private static let quarter = 900
    /// No two places are further apart than this.
    public static let reach = 26 * 3600
    /// A day's readings that must agree on another zone before it moves.
    static let agree = 12

    /// Days (epoch day as read) that move, by how much (s).
    private var shifts: [Int: Int] = [:]

    public init() {}

    /// `readings` (whole days of the file) at their right times; `stored`: those kept from `reach` before to `reach`
    /// after them.
    public mutating func place(_ readings: [Reading], beside stored: [Reading]) -> [Reading] {
        guard stored.count >= Self.agree else { return readings }
        // in time, as they are stored
        let byValue = Dictionary(grouping: stored, by: \.mgdl).mapValues { $0.map { Int($0.t.timeIntervalSince1970) } }
        for (day, rs) in Dictionary(grouping: readings, by: { Self.day($0.t) }) where shifts[day] == nil {
            shifts[day] = Self.shift(rs, byValue)
        }
        return readings.map { r in
            guard let shift = shifts[Self.day(r.t)] else { return r }
            var r = r
            r.t += TimeInterval(shift)
            return r
        }
    }

    /// `entries` at their right times, after their days' readings.
    public func place(_ entries: [ImportEntry]) -> [ImportEntry] {
        entries.map { e in
            guard let shift = shifts[Self.day(Date(timeIntervalSince1970: TimeInterval(e.treatment.t)))] else {
                return e
            }
            var e = e
            e.treatment.t += Int64(shift)
            e.treatment.u = e.treatment.t * 1000
            return e
        }
    }

    private static func shift(_ day: [Reading], _ byValue: [Int: [Int]]) -> Int? {
        var votes: [Int: Int] = [:]
        for r in day {
            let t = Int(r.t.timeIntervalSince1970)
            var said = Set<Int>()
            let same = byValue[r.mgdl] ?? []
            // only those within reach: a sensor that says one number for weeks has all of them here
            var (low, high) = (0, same.count)
            while low < high {
                let middle = (low + high) / 2
                if same[middle] < t - reach { low = middle + 1 } else { high = middle }
            }
            for s in same[low...].prefix(while: { $0 <= t + reach }) {
                let quarters = Int((Double(s - t + quarter / 2) / Double(quarter)).rounded(.down))
                if abs(s - t - quarters * quarter) <= Int(ReadingRank.window) { said.insert(quarters) }
            }
            for q in said { votes[q, default: 0] += 1 }
        }
        guard let best = votes.max(by: { ($0.value, -abs($0.key)) < ($1.value, -abs($1.key)) }) else { return nil }
        let other = votes.filter { $0.key != best.key }.values.max() ?? 0
        return best.key != 0 && best.value >= agree && best.value >= 2 * other ? best.key * quarter : nil
    }

    private static func day(_ t: Date) -> Int { Int((t.timeIntervalSince1970 / 86_400).rounded(.down)) }
}
