// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

// What goes into Apple Health, by Android's rules for Health Connect (`HealthConnectSync`), and the log, which only Apple's takes.

/// One record as Health gets it.
nonisolated struct HealthRecord: Equatable, Sendable {
    /// Written again it replaces the one that is there: also after a new install, or from another iPhone of the same person.
    var id: String
    var kind: HealthKind
    var at: Date
    /// mg/dL, units or grams.
    var amount: Double
    /// Health keeps the one with the highest of an id.
    var version: Int64
    /// The sensor that this iPhone reads itself measured it.
    var isOwnSensors = false
    var isBasal = false
    /// By hand, here.
    var isTyped = false
}

/// One's own glucose and log, as they are now.
nonisolated struct HealthOwn: Sendable {
    /// Whose files they are in (`KeptSource.history`): the readings of another source come in other ones.
    var history: String
    var kind: SourceKind
    /// Oldest first, without what came from files.
    var readings: [Reading]
    /// Changed and deleted ones too, without what came from files.
    var log: LogFacts
}

/// Minutes since 1970, as runs: a month of one-minute readings is a handful of them.
nonisolated struct MinuteRuns: Codable, Equatable, Sendable {
    /// `[first, last]`, oldest first; two never touch.
    private(set) var runs: [[Int64]] = []

    init() {}

    /// Each as the steps from the last number to its two: a source with a reading every 5 minutes makes thousands of runs.
    init(from decoder: any Decoder) throws {
        var (at, last) = (try decoder.unkeyedContainer(), Int64(0))
        while !at.isAtEnd {
            let first = last + (try at.decode(Int64.self))
            last = first + (try at.decode(Int64.self))
            runs.append([first, last])
        }
    }

    func encode(to encoder: any Encoder) throws {
        var (to, last) = (encoder.unkeyedContainer(), Int64(0))
        for run in runs {
            try to.encode(run[0] - last)
            try to.encode(run[1] - run[0])
            last = run[1]
        }
    }

    var isEmpty: Bool { runs.isEmpty }
    var minutes: [Int64] { runs.flatMap { Array($0[0]...$0[1]) } }

    static func minute(_ t: Date) -> Int64 { Int64((t.timeIntervalSince1970 / 60).rounded(.down)) }

    /// `m`, or one at most `near` minutes from it.
    func contains(_ m: Int64, near: Int64 = 0) -> Bool {
        var (low, high) = (0, runs.count)
        while low < high {
            let middle = (low + high) / 2
            if runs[middle][1] < m - near { low = middle + 1 } else { high = middle }
        }
        return low < runs.count && runs[low][0] <= m + near
    }

    mutating func add(_ minutes: some Sequence<Int64>) { join(minutes.map { [$0, $0] }) }
    mutating func add(_ others: MinuteRuns) { join(others.runs) }

    private mutating func join(_ more: [[Int64]]) {
        var all: [[Int64]] = []
        for run in (runs + more).sorted(by: { $0[0] < $1[0] }) {
            if let last = all.last, run[0] <= last[1] + 1 {
                all[all.count - 1][1] = max(last[1], run[1])
            } else {
                all.append(run)
            }
        }
        runs = all
    }

    mutating func remove(_ minutes: some Sequence<Int64>) {
        for m in minutes {
            guard let i = runs.firstIndex(where: { $0[0] <= m && m <= $0[1] }) else { continue }
            let run = runs[i]
            runs.replaceSubrange(i...i, with: [[run[0], m - 1], [m + 1, run[1]]].filter { $0[0] <= $0[1] })
        }
    }

    mutating func forget(before m: Int64) {
        runs = runs.compactMap { $0[1] < m ? nil : [max($0[0], m), $0[1]] }
    }
}

/// What the writer remembers of the glucose, and the switch.
nonisolated struct KeptHealth: Codable, Equatable, Sendable {
    var v = 1
    var isOn = false
    /// The person has said it, on or off; nil = never, or it couldn't be read.
    var isSaid: Bool?
    /// The minutes that are in Health.
    var written = MinuteRuns()
    /// Those of them that another source's readings are for.
    var others = MinuteRuns()
    /// In Health with another value than the reading has now.
    var owed = MinuteRuns()
    /// Whose readings `written` gets now (`HealthOwn.history`).
    var history: String?
    /// Of the last glucose written. The clock may go back; the next one must be higher all the same.
    var version: Int64 = 0
    /// By `HealthKind`, when something went in last.
    var last: [String: Date] = [:]
    var failed: Date?
    var failures = 0
    /// Not before then, after a failure.
    var retry: Date?
}

/// What Health has of the log, by the entry's id.
nonisolated struct KeptHealthLog: Codable, Equatable, Sendable {
    struct Entry: Codable, Equatable, Sendable {
        var kind: HealthKind
        var version: Int64
        /// It is in Health; false = it was, and has been deleted there since.
        var isIn = true
        /// As it is there; nil = it is to be written again.
        var amount: Double?
        var t: Int64
        var isBasal = false
    }

    var v = 1
    var entries: [String: Entry] = [:]
}

nonisolated enum HealthRules {
    /// This much goes in when it is turned on.
    static let span: TimeInterval = 30 * 86400
    /// What Health has of the log is known this long: older entries are neither changed nor deleted there.
    static let logSpan: TimeInterval = 366 * 86400
    /// Readings of two sources this near are one measurement (contracts/sources/dedup.json, `window_s`), in minutes.
    static let near: Int64 = 2
    /// Records in one go.
    static let batch = 500

    static func glucoseID(_ minute: Int64) -> String { "sukrara-glucose-\(minute)" }
    static func logID(_ id: String, _ kind: HealthKind) -> String { "sukrara-\(kind.rawValue)-\(id)" }

    /// The glucose that Health lacks or has with another value, newest first, and the minutes it has a number for where the sensor
    /// says *Low* or *High* by now. One record a minute, its newest reading; never a *Low* or *High*, which have no number; nothing of
    /// a minute that another source's reading went in for.
    @concurrent static func glucose(_ own: HealthOwn, _ kept: KeptHealth, now: Date) async
        -> (due: [HealthRecord], gone: [Int64])
    {
        let from = now.addingTimeInterval(-span)
        let version = max(Int64(now.timeIntervalSince1970 * 1000), kept.version + 1)
        var due: [(minute: Int64, record: HealthRecord)] = [], gone: [Int64] = []
        for one in own.readings where one.t >= from && one.t <= now {
            let m = MinuteRuns.minute(one.t)
            let isOwed = kept.owed.contains(m)
            guard isOwed || !(kept.written.contains(m) || kept.others.contains(m, near: near)) else { continue }
            guard !GlucoseRange.isLo(one.mgdl), !GlucoseRange.isHi(one.mgdl) else {
                if isOwed {
                    due.removeAll { $0.minute == m }
                    gone.append(m)
                }
                continue
            }
            if due.last?.minute == m { due.removeLast() }
            if gone.last == m { gone.removeLast() }
            due.append(
                (
                    m,
                    HealthRecord(
                        id: glucoseID(m), kind: .glucose, at: one.t, amount: Double(one.mgdl), version: version,
                        isOwnSensors: own.kind == .sensor)
                ))
        }
        return (due.reversed().map(\.record), gone)
    }

    /// The entries that Health lacks or has otherwise, and those it has that aren't in the log any more.
    static func log(_ log: LogFacts, _ kept: KeptHealthLog, now: Date) -> (
        due: [(id: String, record: HealthRecord)], gone: [String]
    ) {
        let from = Int64(now.timeIntervalSince1970 - span), until = Int64(now.timeIntervalSince1970)
        // after a new install what is there was written before now
        let version = Int64(now.timeIntervalSince1970 * 1000)
        var due: [(id: String, record: HealthRecord)] = [], gone: [String] = []
        for one in log.entries {
            let known = kept.entries[one.id], kind = one.inHealth
            if let known, known.isIn, kind != known.kind { gone.append(one.id) }
            guard let kind, one.t <= until, known != nil || one.t >= from else { continue }
            let isSame =
                known.map {
                    $0.isIn && $0.kind == kind && $0.amount == one.a && $0.t == one.t && $0.isBasal == (one.k == .long)
                } ?? false
            guard !isSame else { continue }
            due.append(
                (
                    one.id,
                    HealthRecord(
                        id: logID(one.id, kind), kind: kind, at: Date(timeIntervalSince1970: TimeInterval(one.t)),
                        amount: one.a, version: max(version, (known?.version ?? 0) + 1), isBasal: one.k == .long,
                        isTyped: !one.fromPen && log.locks[one.id] == nil)
                ))
        }
        return (due, gone)
    }
}

extension Treatment {
    /// What it is in Health; nil = nothing: a note, an infusion set, or deleted.
    nonisolated fileprivate var inHealth: HealthKind? {
        guard !del, a > 0 else { return nil }
        return switch k {
        case .rapid, .long: .insulin
        case .carbs: .carbs
        case .note, .site: nil
        }
    }
}
