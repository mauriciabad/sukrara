// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// THE pump stores (`PumpStoring`) in files of their own under one folder (`pump/`), apart from the readings and the
/// treatment log, every row kept (no age limit, as readings):
///
/// - `pump.json`: each source (who it is, attached or not, its status and maximum) with its recent rows, what the
///   hub keeps (`PumpFeed.window`) when it was written (bolus details are rows of the update);
/// - `pump-log.jsonl`: every change since, one JSON line each (an update as the hub keeps it, an attach, a detach),
///   so a new update a few minutes apart appends a line instead of rewriting the file;
/// - `pump-months/YYYY-MM.json`: the older rows (UTC months by the row's time), per source.
///
/// Every `compactEvery` lines, and when the store is first read with lines in the log, the log is folded into
/// `pump.json` and the rows the hub no longer keeps move into their months (months first, then `pump.json`, then the
/// log goes: a crash in between leaves rows in two places, and the same key is the same row). A last line cut short
/// by a crash is dropped; an unreadable file is copied aside (`<file>.corrupt-<unix s>`) and `issue` says so.
///
/// A write the disk refuses (full) throws, and what it was to keep stays in memory: the next write that works folds everything
/// into `pump.json`. Reading never needs room on the disk.
public actor PumpFileStore: PumpStoring {
    public static let folderName = "pump"
    static let snapshotFile = "pump.json"
    static let logFile = "pump-log.jsonl"
    static let monthsFolder = "pump-months"
    static let formatVersion = 1
    /// Log lines before they are folded into `pump.json`: about two days of a 5-minute source.
    public static let compactEvery = 500

    public let folder: URL
    private let clock: any TimeSource
    public private(set) var issue: StoreIssue?

    /// Per source: who it is, whether it replays at start, its rows not yet in a month, the latest time sealed.
    struct Source: Codable {
        var info: PumpSourceInfo
        var attached: Bool
        var sealedUntil: Int64?
        var rows: PumpUpdate
    }

    struct Snapshot: Codable {
        var v: Int
        var sources: [Source]
    }

    /// One line of the log.
    struct Op: Codable {
        var store: PumpUpdate?
        var info: PumpSourceInfo?
        var attach: Bool?
        var detach: String?
    }

    private var loaded = false
    private var sources: [String: (feed: PumpFeed, attached: Bool, sealedUntil: Int64?)] = [:]
    private var lines = 0
    /// The files aren't what the memory is (a refused write), or the log ends in a line cut short, which the next one would join:
    /// the next write folds instead of appending.
    private var unsaved = false

    public init(directory: URL, clock: any TimeSource = SystemClock()) {
        folder = directory
        self.clock = clock
    }

    private var snapshotURL: URL { folder.appending(path: Self.snapshotFile, directoryHint: .notDirectory) }
    private var logURL: URL { folder.appending(path: Self.logFile, directoryHint: .notDirectory) }
    private var monthsURL: URL { folder.appending(path: Self.monthsFolder, directoryHint: .isDirectory) }
    private var now: Int64 { Int64(clock.now.timeIntervalSince1970) }

    // MARK: - PumpStoring

    public func store(_ info: PumpSourceInfo, _ u: PumpUpdate) throws {
        load()
        try keep(Op(store: PumpFeed(info: info).accept(u), info: info))
    }

    public func attach(_ info: PumpSourceInfo) throws {
        load()
        try keep(Op(info: info, attach: true))
    }

    public func detach(_ id: String) throws {
        load()
        guard sources[id] != nil else { return }
        try keep(Op(detach: id))
    }

    public func attached() throws -> [PumpSourceInfo] {
        load()
        return sources.values.filter(\.attached).map(\.feed.info).sorted { $0.id < $1.id }
    }

    public func replay(_ id: String, now: Int64) throws -> PumpUpdate? {
        load()
        return sources[id]?.feed.window(now).toUpdate()
    }

    public func rows(_ id: String) throws -> PumpUpdate? {
        load()
        guard let s = sources[id] else { return nil }
        var all = PumpFeed(info: s.feed.info)
        for month in months() { if let rows = readMonth(month)[id] { all = all.merge(rows) } }
        return all.merge(s.feed.toUpdate()).toUpdate()
    }

    /// Source `id`'s rows taken out of the stores (a change of person on this Mac keeps them with that person's history,
    /// `KeptHistory`): who it was and every row, nil = nothing stored.
    public func take(_ id: String) throws -> (info: PumpSourceInfo, rows: PumpUpdate)? {
        guard let all = try rows(id), let info = sources[id]?.feed.info else { return nil }
        sources[id] = nil
        unsaved = true
        for month in months() {
            var stored = readMonth(month)
            if stored.removeValue(forKey: id) != nil { try writeMonth(month, stored) }
        }
        try compact()
        return (info, all)
    }

    /// Rows taken out earlier (`take`) back in, under `info`'s source, not attached.
    public func put(_ info: PumpSourceInfo, _ rows: PumpUpdate) throws {
        load()
        apply(Op(store: rows, info: info))
        unsaved = true
        try compact()
    }

    public func removeAll() throws {
        sources = [:]
        lines = 0
        unsaved = false
        loaded = true
        for url in [snapshotURL, logURL, monthsURL] { try? FileManager.default.removeItem(at: url) }
    }

    // MARK: - memory

    private func apply(_ op: Op) {
        if let u = op.store, let info = op.info {
            let s = sources[info.id]
            var feed = s?.feed ?? PumpFeed(info: info)
            feed.info = info
            sources[info.id] = (feed.merge(u), s?.attached ?? false, s?.sealedUntil)
        } else if let info = op.info, op.attach == true {
            let s = sources[info.id]
            var feed = s?.feed ?? PumpFeed(info: info)
            feed.info = info
            sources[info.id] = (feed, true, s?.sealedUntil)
        } else if let id = op.detach {
            sources[id]?.attached = false
        }
    }

    // MARK: - files

    /// Reads `pump.json` and the log once; folds a log left by an earlier run (when the disk has room for it: until then
    /// with the next write).
    private func load() {
        guard !loaded else { return }
        loaded = true
        if let data = try? Data(contentsOf: snapshotURL) {
            if let snap = try? JSONDecoder().decode(Snapshot.self, from: data), snap.v == Self.formatVersion {
                for s in snap.sources {
                    sources[s.info.id] = (PumpFeed(info: s.info).merge(s.rows), s.attached, s.sealedUntil)
                }
            } else {
                issue = StoreFiles.quarantine(snapshotURL, now: clock.now)
                try? FileManager.default.removeItem(at: snapshotURL)
            }
        }
        if let data = try? Data(contentsOf: logURL) {
            // read also when it was cut in the middle of a letter
            let text = String(decoding: data, as: UTF8.self)
            let all = text.split(separator: "\n", omittingEmptySubsequences: true)
            for (i, line) in all.enumerated() {
                if let op = try? JSONDecoder().decode(Op.self, from: Data(line.utf8)) {
                    apply(op)
                    lines += 1
                } else if i < all.count - 1 || text.hasSuffix("\n") {
                    // not a last line cut short by a crash: the log is damaged
                    issue = StoreFiles.quarantine(logURL, now: clock.now)
                }
            }
            unsaved = !all.isEmpty
        }
        if unsaved { try? compact() }
    }

    /// `op` in memory, then in the files.
    private func keep(_ op: Op) throws {
        let folds = unsaved
        unsaved = true
        apply(op)
        if let id = op.info?.id, let c = op.store?.covers, let sealed = sources[id]?.sealedUntil, c.from <= sealed {
            try cover(id, c)
        }
        if folds { try compact() } else { try append(op) }
        unsaved = false
    }

    private func append(_ op: Op) throws {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        var data = try encoder.encode(op)
        data.append(0x0A)
        if let handle = try? FileHandle(forWritingTo: logURL) {
            defer { try? handle.close() }
            try handle.seekToEnd()
            try handle.write(contentsOf: data)
        } else {
            try StoreFiles.write(data, to: logURL)
        }
        lines += 1
        if lines >= Self.compactEvery { try compact() }
    }

    /// The log folded into `pump.json`; the rows the hub no longer keeps go into their months. They leave the memory only once
    /// everything is written: one that a full disk refused has them all for the next (#385).
    private func compact() throws {
        let now = self.now
        var next = sources
        var byMonth: [String: [String: PumpUpdate]] = [:]
        for (id, s) in sources {
            let kept = s.feed.window(now)
            let old = Self.minus(s.feed.toUpdate(), kept.toUpdate())
            var sealed = s.sealedUntil
            for (month, rows) in Self.byMonth(old) {
                byMonth[month, default: [:]][id] = rows
                sealed = max(sealed ?? .min, Self.latest(rows))
            }
            next[id] = (kept, s.attached, sealed)
        }
        for (month, rows) in byMonth {
            var stored = readMonth(month)
            for (id, u) in rows {
                let info = sources[id]!.feed.info
                stored[id] = PumpFeed(info: info).merge(stored[id] ?? PumpUpdate()).merge(u).toUpdate()
            }
            try writeMonth(month, stored)
        }
        let snap = Snapshot(
            v: Self.formatVersion,
            sources: next.keys.sorted().map { id in
                let s = next[id]!
                return Source(
                    info: s.feed.info, attached: s.attached, sealedUntil: s.sealedUntil, rows: s.feed.toUpdate())
            })
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        try StoreFiles.write(try encoder.encode(snap), to: snapshotURL)
        sources = next
        try? FileManager.default.removeItem(at: logURL)
        lines = 0
        unsaved = false
    }

    /// A cover reaching sealed months: the months it spans drop its rows (the batch's own are in memory). Which rows go is
    /// `PumpFeed.merge`'s: an imported history's cover drops every kind, any other's the doses, intervals and boluses.
    private func cover(_ id: String, _ c: PumpSpan) throws {
        for month in months() where month >= Self.month(c.from) && month <= Self.month(c.to) {
            var stored = readMonth(month)
            guard let rows = stored[id], let info = sources[id]?.feed.info else { continue }
            stored[id] = PumpFeed(info: info).merge(rows).merge(PumpUpdate(covers: c)).toUpdate()
            try writeMonth(month, stored)
        }
    }

    private func months() -> [String] {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: monthsURL.path)) ?? []
        return names.filter { $0.hasSuffix(".json") }.map { String($0.dropLast(5)) }.sorted()
    }

    private func monthURL(_ month: String) -> URL {
        monthsURL.appending(path: "\(month).json", directoryHint: .notDirectory)
    }

    private func readMonth(_ month: String) -> [String: PumpUpdate] {
        let url = monthURL(month)
        guard let data = try? Data(contentsOf: url) else { return [:] }
        if let rows = try? JSONDecoder().decode([String: PumpUpdate].self, from: data) { return rows }
        issue = StoreFiles.quarantine(url, now: clock.now)
        return [:]
    }

    private func writeMonth(_ month: String, _ rows: [String: PumpUpdate]) throws {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        try StoreFiles.write(try encoder.encode(rows), to: monthURL(month))
    }

    // MARK: - rows

    /// The UTC month `YYYY-MM` of epoch second `t`.
    static func month(_ t: Int64) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        let c = calendar.dateComponents([.year, .month], from: Date(timeIntervalSince1970: TimeInterval(t)))
        return String(format: "%04d-%02d", c.year!, c.month!)
    }

    /// The rows of `all` that `kept` lacks (by identity: the window only drops whole rows).
    static func minus(_ all: PumpUpdate, _ kept: PumpUpdate) -> PumpUpdate {
        func drop<T: Hashable>(_ rows: [T], _ keep: [T]) -> [T] {
            let k = Set(keep)
            return rows.filter { !k.contains($0) }
        }
        return PumpUpdate(
            iob: drop(all.iob, kept.iob), doses: drop(all.doses, kept.doses),
            intervals: drop(all.intervals, kept.intervals), modes: drop(all.modes, kept.modes),
            parts: drop(all.parts, kept.parts), alarms: drop(all.alarms, kept.alarms),
            boluses: drop(all.boluses, kept.boluses))
    }

    /// `rows` split by the UTC month of each row's time.
    static func byMonth(_ rows: PumpUpdate) -> [String: PumpUpdate] {
        var out: [String: PumpUpdate] = [:]
        for r in rows.iob { out[month(r.t), default: PumpUpdate()].iob.append(r) }
        for r in rows.doses { out[month(r.t), default: PumpUpdate()].doses.append(r) }
        for r in rows.intervals { out[month(r.start), default: PumpUpdate()].intervals.append(r) }
        for r in rows.modes { out[month(r.start), default: PumpUpdate()].modes.append(r) }
        for r in rows.parts { out[month(r.start), default: PumpUpdate()].parts.append(r) }
        for r in rows.alarms { out[month(r.t), default: PumpUpdate()].alarms.append(r) }
        for r in rows.boluses { out[month(r.t), default: PumpUpdate()].boluses.append(r) }
        return out
    }

    /// The latest time among `rows` (what a cover must reach to touch a month).
    static func latest(_ rows: PumpUpdate) -> Int64 {
        let all =
            rows.iob.map(\.t) + rows.doses.map(\.t) + rows.intervals.map(\.start) + rows.modes.map(\.start)
            + rows.parts.map(\.start) + rows.alarms.map(\.t) + rows.boluses.map(\.t)
        return all.max() ?? .min
    }
}
