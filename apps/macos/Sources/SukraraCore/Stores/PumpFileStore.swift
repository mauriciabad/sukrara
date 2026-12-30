// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// THE pump stores (`PumpStoring`) in files of their own under one folder (`pump/`), apart from the readings and the
/// treatment log, every row kept (no age limit, as readings):
///
/// - `pump.json`: each source (who it is, attached or not, its status and maximum) with its recent rows, what the
///   hub keeps (`PumpFeed.window`) when it was written (bolus details are rows of the update);
/// - `pump-log.jsonl`: every change since, one JSON line each (an update as the hub keeps it, an attach, a detach, a forget),
///   so a new update a few minutes apart appends a line instead of rewriting the file;
/// - `pump-months/YYYY-MM.json`: the older rows (UTC months by the row's time), per source.
///
/// Every `compactEvery` lines, and when the store is first read with lines in the log, the log is folded into
/// `pump.json` and the rows the hub no longer keeps move into their months (months first, then `pump.json`, then the
/// log goes: a crash in between leaves rows in two places, and the same key is the same row). A last line cut short
/// by a crash is dropped; a damaged file is copied aside (`<file>.corrupt-<unix s>`) and `issue` says so.
///
/// A file that is there and can't be read now, or a damaged one that can't be copied, stays untouched (#426). While `pump.json`
/// or the log can't be read nothing is folded: each change goes as a line into a stand-in of the log
/// (`pump-log.jsonl.meanwhile-<unix s>`), and what is known is what came since. A month has a stand-in of its own, the changes to
/// it in the same lines. All are looked at again with the next use, at most every `StoreFiles.lookEvery`, and at the next start;
/// then the changes are made to what the files had, in their order.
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
        var forget: String?
    }

    private var loaded = false
    private var sources: [String: (feed: PumpFeed, attached: Bool, sealedUntil: Int64?)] = [:]
    private var lines = 0
    /// The files aren't what the memory is (a refused write), or the log ends in a line cut short, which the next one would join:
    /// the next write folds instead of appending.
    private var unsaved = false
    /// `pump.json` or the log can't be read now.
    private var held: Held?
    /// Stand-ins whose changes are in memory: they go once `pump.json` is written.
    private var spent: [URL] = []

    /// The changes since, all of them in `standIn` once a write worked.
    private struct Held {
        var ops: [Op]
        var standIn: URL
        /// Those of earlier runs, which `ops` has: they go once it is written.
        var spent: [URL]
        var lookedAt: Date
    }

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
        guard held != nil || sources[id] != nil else { return }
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
        for month in months() { if let rows = readMonth(month).rows[id] { all = all.merge(rows) } }
        return all.merge(s.feed.toUpdate()).toUpdate()
    }

    /// Throws when a file can't be read now: whoever puts the rows elsewhere and deletes them here must have all of them.
    public func needAll() throws {
        held?.lookedAt = .distantPast
        load()
        if FileManager.default.fileExists(atPath: monthsURL.path) {
            _ = try FileManager.default.contentsOfDirectory(atPath: monthsURL.path)
        }
        guard held == nil, months().allSatisfy({ readMonth($0).isWhole }) else {
            throw CocoaError(.fileReadUnknown, userInfo: [NSFilePathErrorKey: folder.path])
        }
    }

    /// Source `id`'s rows taken out of the stores (a change of person on this Mac keeps them with that person's history,
    /// `KeptHistory`): who it was and every row, nil = nothing stored. Throws, with everything still here, when not all can be
    /// read now.
    public func take(_ id: String) throws -> (info: PumpSourceInfo, rows: PumpUpdate)? {
        try needAll()
        guard let all = try rows(id), let info = sources[id]?.feed.info else { return nil }
        sources[id] = nil
        unsaved = true
        for month in months() {
            var stored = readMonth(month).rows
            if stored.removeValue(forKey: id) != nil { try writeMonth(month, stored) }
        }
        try compact()
        return (info, all)
    }

    /// Source `id` and every row of it go. Of a file that can't be read now they go as soon as it can be, before anything of the
    /// same source that came since (the next followed person's).
    public func forget(_ id: String) throws {
        load()
        // which months there are isn't known: their rows wait for it too
        if held == nil, !isMonthsListed {
            held = Held(
                ops: [], standIn: StoreFiles.newStandIn(of: logURL, now: clock.now), spent: [], lookedAt: clock.now)
            UnreadFiles.shared.add(monthsURL, now: clock.now)
        }
        let op = Op(forget: id)
        // from the months that can be read now, too: until the rest can, only new rows are to show
        if held != nil { try? coverSealed(op) }
        try keep(op)
    }

    /// Rows taken out earlier (`take`) back in, under `info`'s source, not attached.
    public func put(_ info: PumpSourceInfo, _ rows: PumpUpdate) throws {
        load()
        let op = Op(store: rows, info: info)
        if held != nil { return try keep(op) }
        apply(op)
        unsaved = true
        try compact()
    }

    public func removeAll() throws {
        sources = [:]
        lines = 0
        unsaved = false
        loaded = true
        (held, spent) = (nil, [])
        for url in [snapshotURL, logURL, monthsURL] + StoreFiles.standIns(of: logURL) {
            try? FileManager.default.removeItem(at: url)
        }
        UnreadFiles.shared.remove(in: folder)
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
        } else if let id = op.forget {
            sources[id] = nil
        }
    }

    // MARK: - files

    /// Reads `pump.json` and the log once (again while one can't be read); folds a log left by an earlier run (when the disk has
    /// room for it: until then with the next write).
    private func load() {
        let now = clock.now
        guard !loaded || held.map({ abs(now.timeIntervalSince($0.lookedAt)) >= StoreFiles.lookEvery }) == true else {
            return
        }
        loaded = true
        (sources, lines) = ([:], 0)
        let isSnapshotRead = loadSnapshot()
        let isLogRead = loadLog()
        // what an earlier run couldn't put into them, then what this one couldn't
        var ops: [Op] = []
        var read = held?.spent ?? []
        for one in StoreFiles.standIns(of: logURL) where one != held?.standIn && !read.contains(one) {
            guard case .data(let data) = StoreFiles.look(one) else { continue }
            ops += Self.ops(data).ops
            read.append(one)
        }
        ops += held?.ops ?? []
        for op in ops { apply(op) }
        // a cover of months that `pump.json` alone says are sealed
        let areMonthsListed = isMonthsListed || ops.allSatisfy { $0.forget == nil }
        let isCovered =
            isSnapshotRead && isLogRead && areMonthsListed && ops.allSatisfy { (try? coverSealed($0)) != nil }
        guard isCovered else {
            let before = held == nil && !read.isEmpty
            held = Held(
                ops: ops, standIn: held?.standIn ?? StoreFiles.newStandIn(of: logURL, now: now), spent: read,
                lookedAt: now)
            for (url, isRead) in [
                (snapshotURL, isSnapshotRead), (logURL, isLogRead), (monthsURL, areMonthsListed),
            ] where !isRead {
                UnreadFiles.shared.add(url, now: now, before: before)
            }
            return
        }
        if let held { read.append(held.standIn) }
        held = nil
        spent = read
        for url in [snapshotURL, logURL, monthsURL] { UnreadFiles.shared.remove(url) }
        if lines > 0 || !ops.isEmpty { unsaved = true }
        if unsaved { try? compact() } else { dropSpent() }
    }

    private func dropSpent() {
        for one in spent { try? FileManager.default.removeItem(at: one) }
        spent = []
    }

    /// false = it is there and isn't to be touched now.
    private func loadSnapshot() -> Bool {
        switch StoreFiles.look(snapshotURL) {
        case .none: return true
        case .unread: return false
        case .data(let data):
            if let snap = try? JSONDecoder().decode(Snapshot.self, from: data), snap.v == Self.formatVersion {
                for s in snap.sources {
                    sources[s.info.id] = (PumpFeed(info: s.info).merge(s.rows), s.attached, s.sealedUntil)
                }
                return true
            }
            guard isCopied(snapshotURL) else { return false }
            try? FileManager.default.removeItem(at: snapshotURL)
            return true
        }
    }

    private func loadLog() -> Bool {
        switch StoreFiles.look(logURL) {
        case .none: return true
        case .unread: return false
        case .data(let data):
            let found = Self.ops(data)
            for op in found.ops { apply(op) }
            lines = found.ops.count
            // a line cut short alone: the next one must not join it
            if !data.isEmpty { unsaved = true }
            return !found.isDamaged || isCopied(logURL)
        }
    }

    private func isCopied(_ url: URL) -> Bool {
        let damage = StoreFiles.quarantine(url, now: clock.now)
        issue = damage
        return damage.quarantined != nil
    }

    /// The lines of a log. A last one cut short by a crash is no damage.
    private static func ops(_ data: Data) -> (ops: [Op], isDamaged: Bool) {
        // read also when it was cut in the middle of a letter
        let text = String(decoding: data, as: UTF8.self)
        let all = text.split(separator: "\n", omittingEmptySubsequences: true)
        var ops: [Op] = []
        var isDamaged = false
        for (i, line) in all.enumerated() {
            if let op = try? JSONDecoder().decode(Op.self, from: Data(line.utf8)) {
                ops.append(op)
            } else if i < all.count - 1 || text.hasSuffix("\n") {
                isDamaged = true
            }
        }
        return (ops, isDamaged)
    }

    private static func write(_ ops: [Op], to url: URL) throws {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        var data = Data()
        for op in ops {
            data.append(try encoder.encode(op))
            data.append(0x0A)
        }
        try StoreFiles.write(data, to: url)
    }

    /// `op` in memory, then in the files.
    private func keep(_ op: Op) throws {
        if held != nil {
            apply(op)
            held?.ops.append(op)
            guard let now = held else { return }
            try Self.write(now.ops, to: now.standIn)
            for one in now.spent { try? FileManager.default.removeItem(at: one) }
            held?.spent = []
            return
        }
        let folds = unsaved
        unsaved = true
        apply(op)
        try coverSealed(op)
        if folds { try compact() } else { try append(op) }
        unsaved = false
    }

    private func coverSealed(_ op: Op) throws {
        if let info = op.info, let c = op.store?.covers, let sealed = sources[info.id]?.sealedUntil, c.from <= sealed {
            try cover(info, c)
        }
        if let id = op.forget {
            for month in months() {
                let stored = readMonth(month)
                guard stored.isUnread || stored.rows[id] != nil else { continue }
                try change(month, [op])
            }
        }
    }

    private func append(_ op: Op) throws {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        var data = try encoder.encode(op)
        data.append(0x0A)
        do {
            let handle = try FileHandle(forWritingTo: logURL)
            defer { try? handle.close() }
            try handle.seekToEnd()
            try handle.write(contentsOf: data)
        } catch  where lines == 0 && StoreFiles.isNoFile(error) {
            try StoreFiles.write(data, to: logURL)
        } catch {
            // it has changes that nothing else has, and the memory has them all: never a new log in its place
            return try compact()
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
            try change(
                month, rows.sorted { $0.key < $1.key }.map { Op(store: $0.value, info: sources[$0.key]!.feed.info) })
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
        dropSpent()
        lines = 0
        unsaved = false
    }

    /// A cover reaching sealed months: the months it spans drop its rows (the batch's own are in memory). Which rows go is
    /// `PumpFeed.merge`'s: an imported history's cover drops every kind, any other's the doses, intervals and boluses.
    private func cover(_ info: PumpSourceInfo, _ c: PumpSpan) throws {
        for month in months() where month >= Self.month(c.from) && month <= Self.month(c.to) {
            let stored = readMonth(month)
            guard stored.isUnread || stored.rows[info.id] != nil else { continue }
            try change(month, [Op(store: PumpUpdate(covers: c), info: info)])
        }
    }

    /// Makes `ops` to a month, or keeps them beside it while it can't be read.
    private func change(_ month: String, _ ops: [Op]) throws {
        let stored = readMonth(month)
        guard stored.isUnread else { return try writeMonth(month, Self.changed(stored.rows, by: ops)) }
        let standIn = stored.standIns.last ?? StoreFiles.newStandIn(of: monthURL(month), now: clock.now)
        try Self.write(stored.ops + ops, to: standIn)
        for one in stored.standIns.dropLast() { try? FileManager.default.removeItem(at: one) }
    }

    private static func changed(_ rows: [String: PumpUpdate], by ops: [Op]) -> [String: PumpUpdate] {
        var rows = rows
        for op in ops {
            if let id = op.forget { rows[id] = nil }
            guard let info = op.info, let u = op.store else { continue }
            rows[info.id] = PumpFeed(info: info).merge(rows[info.id] ?? PumpUpdate()).merge(u).toUpdate()
        }
        return rows
    }

    private var isMonthsListed: Bool {
        do { _ = try FileManager.default.contentsOfDirectory(atPath: monthsURL.path) } catch {
            return StoreFiles.isNoFile(error)
        }
        return true
    }

    private func months() -> [String] {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: monthsURL.path)) ?? []
        let all = names.compactMap { name -> String? in
            guard !name.contains(".corrupt-") else { return nil }
            let file = name.range(of: StoreFiles.meanwhile).map { String(name[..<$0.lowerBound]) } ?? name
            return file.hasSuffix(".json") ? String(file.dropLast(5)) : nil
        }
        return Set(all).sorted()
    }

    private func monthURL(_ month: String) -> URL {
        monthsURL.appending(path: "\(month).json", directoryHint: .notDirectory)
    }

    private struct MonthRead {
        var rows: [String: PumpUpdate] = [:]
        /// Its file isn't to be touched now.
        var isUnread = false
        /// Nothing of it is missing in `rows`.
        var isWhole = true
        /// What stands in for its file: read, and its changes.
        var standIns: [URL] = []
        var ops: [Op] = []
    }

    /// A month as it is known now; what stood in for its file is put into it once it can be read.
    private func readMonth(_ month: String) -> MonthRead {
        let url = monthURL(month)
        var found = MonthRead()
        switch StoreFiles.look(url) {
        case .none: break
        case .unread: found.isUnread = true
        case .data(let data):
            if let rows = try? JSONDecoder().decode([String: PumpUpdate].self, from: data) {
                found.rows = rows
            } else {
                found.isUnread = !isCopied(url)
                if !found.isUnread { try? FileManager.default.removeItem(at: url) }
            }
        }
        found.isWhole = !found.isUnread
        for one in StoreFiles.standIns(of: url) {
            guard case .data(let data) = StoreFiles.look(one) else {
                found.isWhole = false
                continue
            }
            found.ops += Self.ops(data).ops
            found.standIns.append(one)
        }
        found.rows = Self.changed(found.rows, by: found.ops)
        if found.isUnread {
            UnreadFiles.shared.add(url, now: clock.now)
        } else {
            UnreadFiles.shared.remove(url)
            if !found.standIns.isEmpty, (try? writeMonth(month, found.rows)) != nil {
                for one in found.standIns { try? FileManager.default.removeItem(at: one) }
            }
        }
        return found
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
