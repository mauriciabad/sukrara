// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A glucose file read whole: LibreView's *Download glucose data*, or a Sukrara export (contracts/export). Android's
/// `HistoryCsv.kt`, rule for rule (contracts/history/glucose-files.json has the cases of both).
///
/// Columns by position, so LibreView's translated headers work; the unit from the glucose column's header. The time is
/// Sukrara's ISO column, else `Device Timestamp` in the person's time zone in whatever layout LibreView wrote it
/// (`FileDates`). Cells separated by commas, or by the semicolons or tabs of a spreadsheet app that saved the file
/// again; UTF-8 or UTF-16. Historic and scan glucose are readings, LO / HI as the flags; insulin, carbs in grams and
/// notes are entries, a note row on a dose's minute the note of that dose. The rest (finger-sticks, ketones, food in
/// servings) is counted in `skipped`.
///
/// A record at a time, twice: once for the order of its dates, once for what it holds. Years of it are 16 bytes a
/// reading in memory.
public struct HistoryFile: Sendable {
    /// Why a file can't be read.
    public enum Problem: Error, Equatable, Sendable {
        /// Any other CSV, a spreadsheet, a picture…
        case notGlucoseData
        /// The layout is right, but not its times: the first one that couldn't be read, as written.
        case unknownDates(String)
        /// More than anybody's history (`mostReadings`, `mostEntries`): it would need more memory than a phone gives,
        /// and iOS would end the app, its alerts too.
        case tooMuch
        case unreadable

        /// `cell` is shown to the person: not a whole file of it.
        static func noDate(_ cell: String) -> Problem { .unknownDates(Treatment.truncated(cell, bytes: 40)) }
    }

    /// Ten years of a sensor read every 2 minutes, and a hundred treatments a week for ten years twice over.
    static let mostReadings = 3_000_000, mostEntries = 100_000
    /// `mostReadings` as LibreView writes them are about 330 MB. What a file has beside readings and treatments (rows
    /// left out, devices, notes) is kept while it is read, and only this holds it.
    static let mostBytes = 400_000_000
    /// The first year of glucose from a sensor on a phone: what a file dates before it was written with a wrong clock.
    private static let oldest = 946_684_800  // 2000-01-01

    public private(set) var source: ImportSource
    /// Whether its times are a wall clock without its zone (`FileClock`).
    public private(set) var isLocal: Bool
    public private(set) var entries: [ImportEntry] = []
    public private(set) var skipped = 0
    private var rows: [Row] = []

    /// One reading, small: a file of ten years has a million.
    public struct Row: Sendable {
        var t: Int64
        var mgdl: Int32
        var rate: Float

        init(t: Int64, mgdl: Int32, rate: Float) { (self.t, self.mgdl, self.rate) = (t, mgdl, rate) }
        /// A file has whole seconds.
        public init(_ reading: Reading) {
            self.init(
                t: Int64(reading.t.timeIntervalSince1970), mgdl: Int32(reading.mgdl),
                rate: reading.sensorRate.map(Float.init) ?? .nan)
        }

        public var at: Date { Date(timeIntervalSince1970: TimeInterval(t)) }
        public var reading: Reading {
            Reading(t: at, mgdl: Int(mgdl), sensorRate: rate.isNaN ? nil : (Double(rate) * 1000).rounded() / 1000)
        }
    }

    public var count: Int { rows.count }

    /// Its readings oldest first, a UTC month at a time: `body` gets each month's.
    public func eachMonth(_ body: ([Reading]) async throws -> Void) async rethrows {
        var from = 0
        while from < rows.count {
            let month = ReadingsFileStore.Month(rows[from].at)
            var to = from + 1
            while to < rows.count, ReadingsFileStore.Month(rows[to].at) == month { to += 1 }
            try await body(rows[from..<to].map(\.reading))
            from = to
        }
    }

    /// Reads the file at `url`. `now` settles dates that fit day first and month first alike. `progress` gets 0...1 now
    /// and then. Throws `Problem`, or `CancellationError` once the task is cancelled.
    public static func read(
        _ url: URL, zone: TimeZone, now: Date, progress: (Double) -> Void = { _ in }
    ) throws -> HistoryFile {
        guard let size = try? FileManager.default.attributesOfItem(atPath: url.path)[.size] as? Int else {
            throw Problem.unreadable
        }
        guard size <= mostBytes else { throw Problem.tooMuch }
        return try read(size: max(size, 1), zone: zone, now: now, progress: progress) {
            guard let file = try? FileHandle(forReadingFrom: url) else { throw Problem.unreadable }
            return {
                // else each piece stays in memory until the whole file is read
                try autoreleasepool {
                    do { return try file.read(upToCount: 256 * 1024) ?? Data() } catch { throw Problem.unreadable }
                }
            }
        }
    }

    public static func read(_ data: Data, zone: TimeZone, now: Date) throws -> HistoryFile {
        try read(size: max(data.count, 1), zone: zone, now: now) {
            var isGiven = false
            return {
                defer { isGiven = true }
                return isGiven ? Data() : data
            }
        }
    }

    /// `open` starts the file from its beginning; what it gives reads on, empty at the end.
    private static func read(
        size: Int, zone: TimeZone, now: Date, progress: (Double) -> Void = { _ in },
        open: () throws -> () throws -> Data
    ) throws -> HistoryFile {
        let layout = try Layout.scan(Records(open()), zone: zone, now: now) { progress(Double($0) / Double(2 * size)) }
        var file = HistoryFile(source: layout.source, isLocal: layout.order != nil)
        var reader = Reader(layout, zone)
        try reader.read(Records(open()), into: &file) { progress(0.5 + Double($0) / Double(2 * size)) }
        file.rows.sort { $0.t < $1.t }
        file.entries = mergeNotes(file.entries)
        return file
    }

    private init(source: ImportSource, isLocal: Bool) {
        self.source = source
        self.isLocal = isLocal
    }

    // MARK: what the first pass finds

    private struct Layout {
        var separator: UInt8
        var isMmol: Bool
        var source: ImportSource
        /// The order of the file's local dates; nil when every row has its ISO time.
        var order: FileDates.Order?
        var isOldestFirst: Bool
        /// Records before the data: the lines above the column row, and that row.
        var head: Int

        static let headLines = 12

        /// The column row in the first records, the unit and whose file it is from it, and the one order all its dates
        /// fit.
        static func scan(_ records: Records, zone: TimeZone, now: Date, progress: (Int) -> Void) throws -> Layout {
            var records = records
            var before: [[UInt8]] = []
            var found: (separator: UInt8, row: Cells)?
            while found == nil {
                guard let record = try records.next() else { throw Problem.notGlucoseData }
                for separator in [UInt8(ascii: ","), UInt8(ascii: ";"), 9] {
                    let row = Cells(record, separator)
                    if row.isHeader {
                        found = (separator, row)
                        break
                    }
                }
                if found == nil {
                    before.append(record)
                    if before.count >= headLines { throw Problem.notGlucoseData }
                }
            }
            guard let (separator, header) = found else { throw Problem.notGlucoseData }
            let isOurs =
                header[19].hasPrefix("Time (ISO")
                || before.contains { line in
                    let row = Cells(line, separator)
                    return (0..<row.count).contains { row[$0] == "Sukrara" }
                }
            var vote = FileDates.Vote(now: FileDates.Zone(zone).local(now))
            var isDated = false
            var count = 0
            while let record = try records.next() {
                count += 1
                if count % 2000 == 0 {
                    try Task.checkCancellation()
                    progress(records.bytes)
                }
                let row = Cells(record, separator)
                guard row.type != nil, row.iso == nil else { continue }
                let cell = row[2]
                guard !cell.isEmpty else { continue }
                guard let parts = FileDates.split(cell) else { throw Problem.noDate(cell) }
                vote.add(parts, cell)
                isDated = true
            }
            if isDated, vote.order == nil { throw Problem.noDate(vote.misfit ?? "") }
            let order = isDated ? vote.order : nil
            return Layout(
                separator: separator, isMmol: header[4].lowercased().contains("mmol"),
                source: isOurs ? .file : .libreView,
                order: order, isOldestFirst: order.map(vote.isOldestFirst) ?? true, head: before.count + 1)
        }
    }

    // MARK: what the second one reads

    private struct Reader {
        let layout: Layout
        var zone: FileDates.Zone
        /// The last time of each device: the hour a clock change repeats goes by its direction.
        var previous: [String: Int] = [:]
        /// How often an entry's words came up: the second equal dose of one minute is a second dose.
        var times: [String: Int] = [:]

        init(_ layout: Layout, _ zone: TimeZone) {
            self.layout = layout
            self.zone = FileDates.Zone(zone)
        }

        mutating func read(_ records: Records, into file: inout HistoryFile, progress: (Int) -> Void) throws {
            var records = records
            for _ in 0..<layout.head { _ = try records.next() }
            var count = 0
            while let record = try records.next() {
                count += 1
                if count % 2000 == 0 {
                    try Task.checkCancellation()
                    progress(records.bytes)
                }
                let row = Cells(record, layout.separator)
                if let type = row.type { try add(row, type, to: &file) }
            }
        }

        private mutating func time(_ row: Cells) -> Int? {
            if let iso = row.iso { return iso }
            guard let order = layout.order, let parts = FileDates.split(row[2]),
                let local = FileDates.local(parts, order)
            else { return nil }
            let device = row[1]
            let at = zone.instant(local, previous: previous[device], isOldestFirst: layout.isOldestFirst)
            previous[device] = at
            return at
        }

        private mutating func add(_ row: Cells, _ type: Int, to file: inout HistoryFile) throws {
            guard let at = time(row), at >= HistoryFile.oldest else {
                file.skipped += 1
                return
            }
            let before = (file.entries.count, file.rows.count)
            switch type {
            case 0, 1:
                if let mgdl = glucose(row[type == 0 ? 4 : 5]) {
                    file.rows.append(
                        Row(t: Int64(at), mgdl: Int32(mgdl), rate: number(row[20]).flatMap(Reader.rate) ?? .nan))
                }
            case 4:
                let rapid = number(row[7]) ?? [16, 17, 18].compactMap { number(row[$0]) }.reduce(0, +)
                if Reader.isDose(rapid) { file.entries.append(entry(.rapid, rapid, at, row)) }
                if let long = number(row[12]), Reader.isDose(long) { file.entries.append(entry(.long, long, at, row)) }
            case 5:
                if let grams = number(row[9]), Reader.isDose(grams) {
                    file.entries.append(entry(.carbs, grams, at, row))
                }
            case 6:
                if !row.note.isEmpty { file.entries.append(entry(.note, 0, at, row)) }
            default: break
            }
            if (file.entries.count, file.rows.count) == before { file.skipped += 1 }
            guard file.rows.count <= HistoryFile.mostReadings, file.entries.count <= HistoryFile.mostEntries else {
                throw Problem.tooMuch
            }
        }

        private mutating func entry(_ kind: Treatment.Kind, _ amount: Double, _ at: Int, _ row: Cells) -> ImportEntry {
            let device = row[0] + "|" + row[1]
            let note = row.note
            let rounded = kind == .carbs ? (amount + 0.5).rounded(.down) : (amount * 1000 + 0.5).rounded(.down) / 1000
            let name =
                switch kind {
                case .rapid: "RapidInsulin"
                case .long: "LongInsulin"
                case .carbs: "Carbs"
                case .note, .site: "Note"
                }
            // the time as the file writes it: read in another time zone it is the same entry
            let words = "\(device)|\(name)|\(row.iso == nil ? row[2] : row[19])|\(rounded)|\(note)"
            times[words, default: 0] += 1
            let nth = times[words] ?? 1
            let origin: Treatment.Origin =
                switch row[21] {
                case "mac": .mac
                case "follower": .follower
                default: .phone
                }
            return ImportEntry(
                Treatment(
                    id: ImportRules.entryId(layout.source, nth == 1 ? words : "\(words)|\(nth)"), k: kind, a: rounded,
                    t: Int64(at), n: String(note.prefix(1000)), u: Int64(at) * 1000, o: origin), device: device)
        }

        /// A sensor's own trend; nil when no sensor would say it.
        private static func rate(_ value: Double) -> Float? { abs(value) < 100 ? Float(value) : nil }

        /// An amount, and none that nobody could take.
        private static func isDose(_ amount: Double) -> Bool { amount > 0 && amount < 10_000 }

        /// A number (mg/dL, or mmol/L with `.` or `,`), or LO / HI; nil when it is empty or no value.
        private func glucose(_ cell: String) -> Int? {
            guard let value = number(cell) else {
                return switch cell.uppercased() {
                case "LO": GlucoseRange.lo  // card-ok: reads a file's LO cell, never shown
                case "HI": GlucoseRange.hi  // card-ok: reads a file's HI cell, never shown
                default: nil
                }
            }
            let mgdl = ((layout.isMmol ? value * GlucoseUnit.mgdlPerMmol : value) + 0.5).rounded(.down)
            guard mgdl > 0, mgdl < 2000 else { return nil }
            return GlucoseRange.normalised(Reading(t: .now, mgdl: Int(mgdl))).mgdl
        }

        private func number(_ cell: String) -> Double? {
            guard !cell.isEmpty else { return nil }
            let value = Double(cell) ?? (cell.utf8.contains(0x2C) ? Double(cell.replacing(",", with: ".")) : nil)
            return value.flatMap { $0.isFinite ? $0 : nil }
        }
    }

    /// A note row on the minute of a dose of the same device becomes that dose's note (#228): the Libre app and
    /// Sukrara's own upload send it as a row of its own. Insulin first, then carbs, one note a dose; a row repeating a
    /// dose's note goes.
    private static func mergeNotes(_ entries: [ImportEntry]) -> [ImportEntry] {
        struct Place: Hashable { let device: String, minute: Int64 }
        func place(_ e: ImportEntry) -> Place { Place(device: e.device, minute: e.treatment.t / 60) }
        var out = entries
        var gone = Set<Int>()
        var doses: [Place: [Int]] = [:]
        let indices = entries.indices.filter { entries[$0].treatment.k != .note }
        for i in indices.filter({ entries[$0].treatment.k != .carbs })
            + indices.filter({ entries[$0].treatment.k == .carbs })
        {
            doses[place(entries[i]), default: []].append(i)
        }
        for i in entries.indices where entries[i].treatment.k == .note {
            let note = entries[i].treatment.n
            guard let dose = doses[place(entries[i])]?.first(where: { ["", note].contains(out[$0].treatment.n) }) else {
                continue
            }
            out[dose].treatment.n = note
            gone.insert(i)
        }
        return out.indices.filter { !gone.contains($0) }.map { out[$0] }
    }
}

/// A file's CSV records one at a time (RFC 4180: one ends at a line break outside quotes), as UTF-8 whatever the file
/// is in.
private struct Records {
    private let more: () throws -> Data
    private var buffer: [UInt8] = []
    private var at = 0
    private var isStarted = false
    private var isOver = false
    /// UTF-16 with its bytes swapped (true) or not; nil = UTF-8.
    private var isSwapped: Bool?
    /// The start of a character cut off at the end of what was read.
    private var cut: [UInt8] = []
    /// Bytes read so far.
    private(set) var bytes = 0
    /// A longer record is none: a quote that never closes, a picture, a film. It isn't read to its end.
    private static let longest = 1_000_000

    init(_ more: @escaping () throws -> Data) { self.more = more }

    /// The next record without its line break; nil at the end.
    mutating func next() throws -> [UInt8]? {
        var record: [UInt8] = []
        var isQuoted = false
        while true {
            if at == buffer.count {
                guard try fill() else { return record.isEmpty ? nil : record }
            }
            let start = at
            while at < buffer.count {
                let c = buffer[at]
                if c == UInt8(ascii: "\"") { isQuoted.toggle() } else if c == 0x0A, !isQuoted { break }
                at += 1
            }
            record += buffer[start..<at]
            guard record.count <= Self.longest else { throw HistoryFile.Problem.notGlucoseData }
            if at < buffer.count {
                at += 1
                if record.last == 0x0D { record.removeLast() }
                return record
            }
        }
    }

    private mutating func fill() throws -> Bool {
        while !isOver {
            let data = try more()
            bytes += data.count
            isOver = data.isEmpty
            var raw = cut + data
            cut = []
            if !isStarted {
                isStarted = true
                if raw.starts(with: [0xFF, 0xFE]) {
                    isSwapped = false
                } else if raw.starts(with: [0xFE, 0xFF]) {
                    isSwapped = true
                }
                if isSwapped != nil {
                    raw.removeFirst(2)
                } else if raw.starts(with: [0xEF, 0xBB, 0xBF]) {
                    raw.removeFirst(3)
                }
            }
            (buffer, at) = (isSwapped.map { decoded(raw, $0) } ?? raw, 0)
            if !buffer.isEmpty { return true }
        }
        return false
    }

    private mutating func decoded(_ raw: [UInt8], _ isSwapped: Bool) -> [UInt8] {
        var units: [UInt16] = []
        units.reserveCapacity(raw.count / 2)
        for i in stride(from: 0, to: raw.count - 1, by: 2) {
            let (low, high) = isSwapped ? (raw[i + 1], raw[i]) : (raw[i], raw[i + 1])
            units.append(UInt16(high) << 8 | UInt16(low))
        }
        var kept = units.count * 2
        if let last = units.last, UTF16.isLeadSurrogate(last) {
            units.removeLast()
            kept -= 2
        }
        cut = Array(raw[kept...])
        return Array(String(decoding: units, as: UTF16.self).utf8)
    }
}

/// A record's cells, trimmed; one it doesn't have is empty.
private struct Cells {
    private var cells: [ArraySlice<UInt8>] = []

    init(_ record: [UInt8], _ separator: UInt8) {
        cells.reserveCapacity(24)
        guard record.contains(UInt8(ascii: "\"")) else {
            var from = 0
            for i in record.indices where record[i] == separator {
                cells.append(record[from..<i])
                from = i + 1
            }
            cells.append(record[from...])
            return
        }
        // quoted cells may hold the separator, quotes (doubled) and line breaks
        var cell: [UInt8] = []
        var isQuoted = false
        var i = 0
        while i < record.count {
            let c = record[i]
            if c == UInt8(ascii: "\"") {
                if isQuoted, i + 1 < record.count, record[i + 1] == c {
                    cell.append(c)
                    i += 1
                } else {
                    isQuoted.toggle()
                }
            } else if c == separator, !isQuoted {
                cells.append(cell[...])
                cell = []
            } else {
                cell.append(c)
            }
            i += 1
        }
        cells.append(cell[...])
    }

    var count: Int { cells.count }

    subscript(_ i: Int) -> String {
        guard i < cells.count else { return "" }
        var cell = cells[i]
        while let c = cell.first, c == 0x20 || (0x09...0x0D).contains(c) { cell.removeFirst() }
        while let c = cell.last, c == 0x20 || (0x09...0x0D).contains(c) { cell.removeLast() }
        guard let first = cell.first, let last = cell.last else { return "" }
        let text = String(decoding: cell, as: UTF8.self)
        // another kind of space may stand at its ends
        return first < 0x80 && last < 0x80 ? text : text.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// A data row: enough cells, and its record type.
    var type: Int? { cells.count >= 14 ? Int(self[3]) : nil }

    /// The column-name row in any language, by its shape.
    var isHeader: Bool {
        guard cells.count >= 19 else { return false }
        let type = self[3], glucose = self[4].lowercased()
        return !type.isEmpty && Int(type) == nil && (glucose.contains("mg/dl") || glucose.contains("mmol"))
    }

    /// The Notes column without the export's formula guard (a `'` before = + - @).
    var note: String {
        guard cells.count > 13 else { return "" }
        let n = Array(String(decoding: cells[13], as: UTF8.self))
        let isGuarded = n.count > 1 && n[0] == "'" && "=+-@\t\r".contains(n[1])
        return String(isGuarded ? n[1...] : n[...]).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Sukrara's own time column, `2026-10-05T10:20:30+02:00`, as epoch seconds.
    var iso: Int? {
        guard cells.count > 19, !cells[19].isEmpty else { return nil }
        let s = Array(self[19].utf8)
        func digits(_ from: Int, _ count: Int) -> Int? {
            guard from + count <= s.count else { return nil }
            var value = 0
            for c in s[from..<from + count] {
                guard c >= 0x30, c <= 0x39 else { return nil }
                value = value * 10 + Int(c - 0x30)
            }
            return value
        }
        func has(_ c: Character, at i: Int) -> Bool { i < s.count && s[i] == c.asciiValue }
        guard let year = digits(0, 4), has("-", at: 4), let month = digits(5, 2), has("-", at: 7),
            let day = digits(8, 2),
            has("T", at: 10), let hour = digits(11, 2), has(":", at: 13), let minute = digits(14, 2), hour < 24,
            minute < 60,
            let start = FileDates.seconds(year, month, day)
        else { return nil }
        var i = 16
        var second = 0
        if has(":", at: i) {
            guard let said = digits(i + 1, 2), said < 60 else { return nil }
            second = said
            i += 3
            if has(".", at: i) {
                i += 1
                while i < s.count, s[i] >= 0x30, s[i] <= 0x39 { i += 1 }
            }
        }
        let local = start + hour * 3600 + minute * 60 + second
        if has("Z", at: i), i + 1 == s.count { return local }
        guard has("+", at: i) || has("-", at: i), let hours = digits(i + 1, 2), has(":", at: i + 3),
            let minutes = digits(i + 4, 2), i + 6 == s.count
        else { return nil }
        let offset = hours * 3600 + minutes * 60
        return has("+", at: i) ? local - offset : local + offset
    }
}
