// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A readings history under one folder, every reading kept (no time limit, #302): the open part `readings.csv` and the
/// sealed months `readings-months/YYYY-MM.csv` (UTC calendar months).
///
/// Format of every file: a header line `t_ms,mgdl,rate`, then one line per reading, oldest first — Unix epoch
/// milliseconds, mg/dL, mg/dL per minute or empty. CSV rather than JSONL: half the size, appendable, the same columns
/// as the export.
///
/// A month is sealed once it ended more than `hotWindow` ago: its readings move from `readings.csv` into the month's
/// own file, so `readings.csv` holds the last 90–121 days. Only it is read at launch and kept in memory (every view
/// reads at most `hotWindow`); a `load` from further back reads the month files it reaches, a `merge` of older
/// readings rewrites only their months. Sealing writes the month file first, then `readings.csv` (each atomic): a
/// crash in between leaves a reading in both, and loading keeps the first per `t`. A `readings.csv` from before the
/// months were sealed is the open part with months to seal: the first load seals them.
///
/// A merge of readings newer than the newest stored appends to `readings.csv` (the common case: one reading a minute);
/// anything else rewrites the file it touches atomically. A last line cut short by a crash during an append is
/// dropped, or kept when only its line end is missing, and the file is written again either way: the next append would join
/// it. Any other unreadable line copies the file aside (`<file>.corrupt-<unix s>`), keeps the good lines and
/// sets `issue`.
///
/// A write the disk refuses (full) throws, and the open part's readings stay in memory: every load has them, and the
/// next write that works puts them all in the file. Reading never needs room on the disk.
public actor ReadingsFileStore: ReadingsStoring {
    public static let fileName = "readings.csv"
    public static let monthsFolder = "readings-months"
    /// Every file and folder a store keeps in its folder (what `KeptHistory.keep` moves).
    public static let files = [fileName, monthsFolder]
    /// How far back `readings.csv` reaches at least: a month is sealed once it ended this long ago. Not shorter than
    /// the longest period a view reads (the glucose report's 90 days), so a view reads no month file.
    public static let hotWindow: TimeInterval = 90 * 86_400
    static let header = "t_ms,mgdl,rate"

    public let url: URL
    /// `readings-months/`.
    public let months: URL
    private let clock: any TimeSource
    /// `readings.csv`'s readings (nil = not read yet).
    private var cache: [Reading]?
    /// `cache` holds readings a refused write left out of the file: the next one writes the whole file.
    private var unsaved = false
    public private(set) var issue: StoreIssue?

    public init(directory: URL, clock: any TimeSource = SystemClock()) {
        url = directory.appending(path: Self.fileName, directoryHint: .notDirectory)
        months = directory.appending(path: Self.monthsFolder, directoryHint: .isDirectory)
        self.clock = clock
    }

    public func load(since: Date) throws -> [Reading] {
        let open = openPart()
        let reach = Month(since)
        let sealed = sealedMonths().filter { $0 >= reach }
        guard !sealed.isEmpty else { return Array(open[Self.firstIndex(in: open) { $0.t >= since }...]) }
        var all: [Reading] = []
        for month in sealed { all += monthReadings(month) }
        all += open
        all = Self.ordered(all)
        return Array(all[Self.firstIndex(in: all) { $0.t >= since }...])
    }

    /// Reads only the month files it touches: a far day costs that day's month, whatever was stored since. (`async`, as `oldest`:
    /// who has a `ReadingsFileStore` and awaits would else get the protocol's own, which reads all the years.)
    public func load(from: Date, to: Date) async throws -> [Reading] {
        var all = openPart()
        let reach = Month(from)...Month(max(from, to))
        let sealed = sealedMonths().filter { reach.contains($0) }.flatMap(monthReadings)
        if !sealed.isEmpty { all = Self.ordered(sealed + all) }
        let start = Self.firstIndex(in: all) { $0.t >= from }
        return Array(all[start..<max(start, Self.firstIndex(in: all) { $0.t >= to })])
    }

    public func oldest() async throws -> Date? {
        for month in sealedMonths() { if let first = monthReadings(month).first { return first.t } }
        return openPart().first?.t
    }

    /// The first index of sorted `all` where `after` holds (binary search; `endIndex` when none).
    static func firstIndex(in all: [Reading], where after: (Reading) -> Bool) -> Int {
        var lo = all.startIndex
        var hi = all.endIndex
        while lo < hi {
            let mid = (lo + hi) / 2
            if after(all[mid]) { hi = mid } else { lo = mid + 1 }
        }
        return lo
    }

    public func merge(_ new: [Reading]) throws { try add(new, correcting: false) }

    public func correct(_ new: [Reading]) throws { try add(new, correcting: true) }

    private func add(_ new: [Reading], correcting: Bool) throws {
        var open = openPart()
        let boundary = Month(clock.now.addingTimeInterval(-Self.hotWindow)).start
        let sorted = new.sorted(by: { $0.t < $1.t })
        // a sealed month's readings go into its own file, one rewrite per month touched (a backfill, an import), after the
        // newer ones: a month that can't be written never keeps today's out
        let split = Self.firstIndex(in: sorted) { $0.t >= boundary }
        let newer = sorted[split...]
        try addOpen(newer, to: &open, correcting: correcting)
        try seal(sorted[..<split])
    }

    /// `readings` (sorted, all of months sealed by now) into their months' files.
    private func seal(_ readings: ArraySlice<Reading>) throws {
        var byMonth: [Month: [Reading]] = [:]
        for reading in readings { byMonth[Month(reading.t), default: []].append(reading) }
        for (month, readings) in byMonth.sorted(by: { $0.key < $1.key }) { try add(readings, to: month) }
    }

    private func addOpen(_ newer: ArraySlice<Reading>, to open: inout [Reading], correcting: Bool) throws {
        // only the stored readings from the oldest new one on can be the same (a new reading a minute checks none)
        let from = newer.first.map { first in Self.firstIndex(in: open) { $0.t >= first.t } } ?? open.endIndex
        var known = Set(open[from...].map(\.t))
        // a stored reading sent again with another value was corrected by its source: the new value holds
        var corrected = false
        for r in newer where correcting && known.contains(r.t) {
            if let i = open[from...].firstIndex(where: { $0.t == r.t }), open[i].mgdl != r.mgdl {
                open[i] = r
                corrected = true
            }
        }
        let added = newer.filter { known.insert($0.t).inserted }
        guard corrected || !added.isEmpty else { return }
        let appendable = !corrected && !unsaved && (open.last.map { added[0].t > $0.t } ?? false)
        cache = nil  // the only copy: appending copies no month of readings
        open.append(contentsOf: added)
        if appendable {
            cache = open
            try append(added)
        } else {
            cache = Self.ordered(open)
            try rewrite()
        }
    }

    public func remove(_ wrong: TakenAhead.Wrong) throws {
        let open = openPart()
        let right = open.filter { !wrong.has($0.t) }
        guard right.count != open.count else { return }
        cache = right
        try rewrite()
    }

    public func removeAll() throws {
        cache = []
        unsaved = false
        try? FileManager.default.removeItem(at: url)
        try? FileManager.default.removeItem(at: months)
    }

    // MARK: - the open part

    /// `readings.csv`'s readings, read once; the months that ended more than `hotWindow` ago are sealed first (when the
    /// disk has room for it: until then they stay here).
    private func openPart() -> [Reading] {
        var open: [Reading]
        if let cache {
            open = cache
        } else {
            let loaded = parse(url)
            open = loaded.readings
            cache = open
            if loaded.needsRewrite { try? rewrite() }
        }
        let boundary = Month(clock.now.addingTimeInterval(-Self.hotWindow)).start
        guard let first = open.first, first.t < boundary else { return open }
        let split = Self.firstIndex(in: open) { $0.t >= boundary }
        guard (try? seal(open[..<split])) != nil else { return open }
        open = Array(open[split...])
        cache = open
        try? rewrite()
        return open
    }

    private func rewrite() throws {
        unsaved = true
        try Self.write(cache ?? [], to: url)
        unsaved = false
    }

    private func append(_ readings: [Reading]) throws {
        guard let handle = try? FileHandle(forWritingTo: url) else { return try rewrite() }
        unsaved = true
        defer { try? handle.close() }
        try handle.seekToEnd()
        try handle.write(contentsOf: Data((readings.map(Self.encode).joined(separator: "\n") + "\n").utf8))
        unsaved = false
    }

    // MARK: - sealed months

    /// The months with a file, oldest first.
    private func sealedMonths() -> [Month] {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: months.path)) ?? []
        return names.compactMap(Month.init(fileName:)).sorted()
    }

    private func monthURL(_ month: Month) -> URL {
        months.appending(path: month.fileName, directoryHint: .notDirectory)
    }

    /// A month file's readings, oldest first (a damaged one is reported and rewritten with its good lines).
    private func monthReadings(_ month: Month) -> [Reading] {
        let url = monthURL(month)
        let loaded = parse(url)
        if loaded.needsRewrite { try? Self.write(loaded.readings, to: url) }
        return loaded.readings
    }

    /// Adds `readings` (all of `month`) to the month's file; a time it holds keeps its reading.
    private func add(_ readings: [Reading], to month: Month) throws {
        let stored = monthReadings(month)
        var known = Set(stored.map(\.t))
        let added = readings.filter { known.insert($0.t).inserted }
        guard !added.isEmpty else { return }
        try Self.write(Self.ordered(stored + added), to: monthURL(month))
    }

    // MARK: - files

    /// A file's readings, sorted, one per `t` (the first kept), and whether the file needs writing again (a cut-short
    /// last line, damaged lines, or out of order).
    private func parse(_ file: URL) -> (readings: [Reading], needsRewrite: Bool) {
        guard let data = try? Data(contentsOf: file) else { return ([], false) }
        let lines = Self.lines(data)
        if lines.bad > 0 { issue = StoreFiles.quarantine(file, now: clock.now) }
        let inOrder = Self.inOrder(lines.readings)
        return (
            inOrder ? lines.readings : Self.ordered(lines.readings), lines.bad > 0 || lines.truncatedTail || !inOrder
        )
    }

    /// The readings of a file's bytes (the header skipped, empty lines too), how many lines are damaged, and whether
    /// the last line is one cut short (no line end after it). Reads the bytes in place: a year is ~525,000 lines.
    static func lines(_ data: Data) -> (readings: [Reading], bad: Int, truncatedTail: Bool) {
        data.withUnsafeBytes { (bytes: UnsafeRawBufferPointer) in
            let header = Array(Self.header.utf8)
            var out: [Reading] = []
            out.reserveCapacity(bytes.count / 20)
            var bad = 0
            var truncatedTail = false
            var first = true
            var start = 0
            while start < bytes.count {
                var end = start
                while end < bytes.count && bytes[end] != 0x0A { end += 1 }
                let line = UnsafeRawBufferPointer(rebasing: bytes[start..<end])
                defer { start = end + 1 }
                if line.isEmpty { continue }
                if first {
                    first = false
                    if line.elementsEqual(header) { continue }
                }
                if let reading = fastDecode(line) ?? decode(Substring(String(decoding: line, as: UTF8.self))) {
                    out.append(reading)
                    // whole but for its line end: the next reading would be written right behind it, and both be lost (#385)
                    if end == bytes.count { truncatedTail = true }
                } else if end == bytes.count {
                    truncatedTail = true
                } else {
                    bad += 1
                }
            }
            return (out, bad, truncatedTail)
        }
    }

    /// `decode` for the common line (digits, digits, empty or a short rate), without making a string; nil = let
    /// `decode` judge it.
    static func fastDecode(_ line: UnsafeRawBufferPointer) -> Reading? {
        var i = 0
        func digits(max: Int) -> Int64? {
            let from = i
            var value: Int64 = 0
            while i < line.count, i - from < max, line[i] >= 0x30, line[i] <= 0x39 {
                value = value * 10 + Int64(line[i] - 0x30)
                i += 1
            }
            return i > from && i - from < max ? value : nil
        }
        guard let millis = digits(max: 18), i < line.count, line[i] == 0x2C else { return nil }
        i += 1
        guard let mgdl = digits(max: 9), mgdl > 0, i < line.count, line[i] == 0x2C else { return nil }
        i += 1
        let rate: Double?
        if i == line.count {
            rate = nil
        } else {
            guard let value = Double(String(decoding: UnsafeRawBufferPointer(rebasing: line[i...]), as: UTF8.self)),
                value.isFinite
            else { return nil }
            rate = value
        }
        return Reading(t: Date(timeIntervalSince1970: Double(millis) / 1000), mgdl: Int(mgdl), sensorRate: rate)
    }

    /// `readings` by time, one per `t` (the first in the list kept); no copy when already so.
    static func ordered(_ readings: [Reading]) -> [Reading] {
        if inOrder(readings) { return readings }
        var seen = Set<Date>()
        return readings.enumerated()
            .sorted { ($0.element.t, $0.offset) < ($1.element.t, $1.offset) }
            .map(\.element)
            .filter { seen.insert($0.t).inserted }
    }

    /// Strictly by time: sorted, one per `t`.
    static func inOrder(_ readings: [Reading]) -> Bool {
        zip(readings, readings.dropFirst()).allSatisfy { $0.t < $1.t }
    }

    static func write(_ readings: [Reading], to file: URL) throws {
        var body = Self.header + "\n"
        body.reserveCapacity(readings.count * 24 + body.utf8.count)
        for reading in readings { body += Self.encode(reading) + "\n" }
        try StoreFiles.write(Data(body.utf8), to: file)
    }

    static func encode(_ reading: Reading) -> String {
        let millis = Int64((reading.t.timeIntervalSince1970 * 1000).rounded())
        let rate = reading.sensorRate.map { String($0) } ?? ""  // the sensor's own rate, as it came
        return "\(millis),\(reading.mgdl),\(rate)"  // card-ok: readings.csv storage format, never shown
    }

    static func decode(_ line: Substring) -> Reading? {
        let fields = line.split(separator: ",", omittingEmptySubsequences: false)
        guard fields.count == 3, let millis = Int64(fields[0]), AnswerNumber.sane(Double(millis)) != nil,
            let mgdl = Int(fields[1]), mgdl > 0
        else { return nil }
        let rate: Double?
        if fields[2].isEmpty {
            rate = nil
        } else {
            guard let value = Double(fields[2]), value.isFinite else { return nil }
            rate = value
        }
        return Reading(t: Date(timeIntervalSince1970: Double(millis) / 1000), mgdl: mgdl, sensorRate: rate)
    }

    /// A UTC calendar month: `readings-months/<year>-<month>.csv`.
    struct Month: Hashable, Comparable {
        /// Months since year 0 (`year * 12 + month - 1`).
        let index: Int

        init(index: Int) { self.index = index }

        init(_ date: Date) {
            let days = Int((date.timeIntervalSince1970 / 86_400).rounded(.down))
            let (year, month, _) = Self.civil(days)
            index = year * 12 + month - 1
        }

        init?(fileName: String) {
            guard fileName.hasSuffix(".csv") else { return nil }
            let parts = fileName.dropLast(4).split(separator: "-")
            guard parts.count == 2, parts[0].count == 4, parts[1].count == 2, let year = Int(parts[0]),
                let month = Int(parts[1]), (1...12).contains(month)
            else { return nil }
            index = year * 12 + month - 1
        }

        var year: Int { index / 12 }
        var month: Int { index % 12 + 1 }
        var fileName: String { String(format: "%04d-%02d.csv", year, month) }
        /// Its first instant.
        var start: Date { Date(timeIntervalSince1970: Double(Self.days(year, month)) * 86_400) }

        static func < (a: Month, b: Month) -> Bool { a.index < b.index }

        /// Year, month, day of the `days`-th day since 1970-01-01 (H. Hinnant's civil-from-days).
        static func civil(_ days: Int) -> (Int, Int, Int) {
            let z = days + 719_468
            let era = (z >= 0 ? z : z - 146_096) / 146_097
            let doe = z - era * 146_097
            let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365
            let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            let mp = (5 * doy + 2) / 153
            let day = doy - (153 * mp + 2) / 5 + 1
            let month = mp < 10 ? mp + 3 : mp - 9
            return (yoe + era * 400 + (month <= 2 ? 1 : 0), month, day)
        }

        /// Days since 1970-01-01 of the first of `month` in `year` (days-from-civil).
        static func days(_ year: Int, _ month: Int) -> Int {
            let y = month <= 2 ? year - 1 : year
            let era = (y >= 0 ? y : y - 399) / 400
            let yoe = y - era * 400
            let mp = month > 2 ? month - 3 : month + 9
            let doy = (153 * mp + 2) / 5
            let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era * 146_097 + doe - 719_468
        }
    }
}
