// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraCore

/// contracts/history/glucose-files.json, as Android's `GlucoseFilesTest`: what a file holds, and what of it is new.
struct GlucoseFilesTests {
    struct Contract: Decodable {
        struct File: Decodable {
            struct Expected: Decodable {
                var source: ImportSource?
                var readings: [[Double]]?
                var entries: [Entry]?
                var skipped: Int?
                var refused: String?
                var example: String?
            }
            var name: String, zone: String, now: TimeInterval, lines: [String], expect: Expected
        }
        struct Entry: Decodable {
            var id: String, k: Treatment.Kind, a: Double, t: Int64, n: String
            var o: Treatment.Origin?
            var d: String?
            var del: Bool?
            var treatment: Treatment {
                Treatment(id: id, k: k, a: a, t: t, n: n, u: t * 1000, del: del ?? false, o: o ?? .phone)
            }
        }
        struct Filling: Decodable { var name: String, stored: [Double], incoming: [Double], kept: [Double] }
        struct Adding: Decodable { var name: String, stored: [Entry], incoming: [Entry], added: [String] }
        struct Trip: Decodable {
            var name: String, stored: [[Double]], read: [[Double]], dose: Int64, moved: Int64
        }
        var files: [File], trips: [Trip], filling: [Filling], adding: [Adding]
    }

    static let contract = try! JSONDecoder().decode(
        Contract.self, from: Data(contentsOf: Contracts.url("history/glucose-files.json")))

    private func read(_ data: Data, _ file: Contract.File) throws -> HistoryFile {
        try HistoryFile.read(
            data, zone: #require(TimeZone(identifier: file.zone)), now: Date(timeIntervalSince1970: file.now))
    }

    private func readings(_ file: HistoryFile) async -> [Reading] {
        var all: [Reading] = []
        await file.eachMonth { all += $0 }
        return all
    }

    @Test(arguments: contract.files.map(\.name)) func file(_ name: String) async throws {
        let file = try #require(Self.contract.files.first { $0.name == name })
        let text = file.lines.map { $0 + "\r\n" }.joined()
        if let refused = file.expect.refused {
            let why: HistoryFile.Problem =
                refused == "notGlucoseData" ? .notGlucoseData : .unknownDates(file.expect.example ?? "")
            #expect(throws: why) { try read(Data(text.utf8), file) }
            return
        }
        // the same file as it may be saved: with a byte-order mark, in UTF-16 either way round
        let marked = Data([0xEF, 0xBB, 0xBF]) + Data(text.utf8)
        let wide = [
            Data([0xFF, 0xFE]) + text.data(using: .utf16LittleEndian)!,
            Data([0xFE, 0xFF]) + text.data(using: .utf16BigEndian)!,
        ]
        for data in [Data(text.utf8), marked] + wide {
            let got = try read(data, file)
            #expect(got.source == file.expect.source)
            #expect(got.skipped == file.expect.skipped)
            #expect(got.entries.map(\.treatment) == file.expect.entries?.map(\.treatment))
            #expect(
                await readings(got)
                    == file.expect.readings?.map {
                        Reading(
                            t: Date(timeIntervalSince1970: $0[0]), mgdl: Int($0[1]),
                            sensorRate: $0.count > 2 ? $0[2] : nil)
                    })
        }
    }

    @Test func trips() {
        func readings(_ all: [[Double]], _ moved: Double = 0) -> [Reading] {
            all.map { Reading(t: Date(timeIntervalSince1970: $0[0] + moved), mgdl: Int($0[1])) }
        }
        for one in Self.contract.trips {
            var clock = FileClock()
            let placed = clock.place(readings(one.read), beside: readings(one.stored))
            #expect(placed == readings(one.read, Double(one.moved)), "\(one.name)")
            let dose = ImportEntry(Treatment(k: .rapid, a: 2, t: one.dose, u: 1, o: .phone))
            #expect(clock.place([dose])[0].treatment.t == one.dose + one.moved, "\(one.name)")
        }
    }

    @Test func filling() {
        func at(_ times: [Double]) -> [Reading] { times.map { Reading(t: Date(timeIntervalSince1970: $0), mgdl: 100) } }
        for one in Self.contract.filling {
            #expect(ImportRules.filling(at(one.stored), with: at(one.incoming)) == at(one.kept), "\(one.name)")
        }
    }

    @Test func adding() {
        for one in Self.contract.adding {
            let added = ImportRules.entries(
                one.stored.map(\.treatment), adding: one.incoming.map { ImportEntry($0.treatment, device: $0.d ?? "") })
            #expect(added.map(\.id) == one.added, "\(one.name)")
        }
    }

    // MARK: files nobody could have made

    private static let now = Date(timeIntervalSince1970: 1_793_000_000)

    /// LibreView's column row and `rows`: the time, the record type and the cells after it by their column.
    private func made(_ rows: [(time: String, type: Int, cells: [Int: String])]) throws -> HistoryFile {
        let lines = rows.map { row in
            var cells = [String](repeating: "", count: 19)
            (cells[0], cells[1], cells[2], cells[3]) = ("Libre", "a", row.time, "\(row.type)")
            for (i, cell) in row.cells { cells[i] = cell }
            return cells.joined(separator: ",")
        }
        let text = ([GlucoseCsv.header(.mgdl).prefix(19).joined(separator: ",")] + lines).map { $0 + "\r\n" }.joined()
        return try HistoryFile.read(Data(text.utf8), zone: .gmt, now: Self.now)
    }

    /// Numbers and times without sense are left out, and the rest of the file is read.
    @Test func numbersWithoutSense() async throws {
        let at = "2026-10-01 10:00"
        let file = try made([
            (at, 0, [4: "110"]), (at, 0, [4: "-5"]), (at, 0, [4: "1e300"]), (at, 0, [4: "nan"]), (at, 0, [4: "inf"]),
            (at, 4, [7: "1e300"]), (at, 4, [7: "-3"]), (at, 4, [12: "99999999999999999999"]), (at, 5, [9: "1e19"]),
            ("0001-01-01 00:00", 0, [4: "110"]), ("1999-12-31 23:59", 4, [7: "4"]), ("9999-12-31 23:59", 0, [4: "110"]),
        ])
        #expect(await readings(file).map(\.mgdl) == [110, 110])
        #expect(file.entries.isEmpty)
        #expect(file.skipped == 10)
    }

    /// A quote that never closes would make one record of all that follows; a film has no line's end either.
    @Test func noEnd() {
        let head = GlucoseCsv.header(.mgdl).prefix(19).joined(separator: ",") + "\r\n"
        for start in [head + "\"", "\"", ""] {
            var data = Data(start.utf8)
            data.append(Data(repeating: 0x41, count: 3_000_000))
            #expect(throws: HistoryFile.Problem.notGlucoseData) {
                _ = try HistoryFile.read(data, zone: .gmt, now: Self.now)
            }
        }
        // every byte there is
        #expect(throws: HistoryFile.Problem.notGlucoseData) {
            let bytes = (0..<200_000).map { UInt8(truncatingIfNeeded: $0 &* 7919 >> 3) }
            _ = try HistoryFile.read(Data(bytes), zone: .gmt, now: Self.now)
        }
    }

    /// A note as long as a book is cut, and stays the same entry at the next import.
    @Test func aBookAsANote() throws {
        let row = ("2026-10-01 10:00", 6, [13: String(repeating: "a", count: 50_000)])
        let note = try #require(try made([row]).entries.first)
        #expect(note.treatment.n.count == 100)
        #expect(ImportRules.entries([note.treatment], adding: try made([row]).entries).isEmpty)
    }

    @Test func tooMuch() throws {
        let row = ("2026-10-01 10:00", 4, [7: "1", 12: "1"])
        #expect(throws: HistoryFile.Problem.tooMuch) {
            _ = try made([(time: String, type: Int, cells: [Int: String])](repeating: row, count: 50_001))
        }
    }

    /// Thousands of doses within minutes of each other, on two devices: told apart at once, not by a table of billions.
    @Test func aThousandDosesAMinute() {
        let doses = { (device: String) in
            (0..<20_000).map {
                ImportEntry(
                    Treatment(id: "\(device)\($0)", k: .rapid, a: 1, t: Int64($0 / 100), u: 1, o: .phone),
                    device: device)
            }
        }
        #expect(ImportRules.entries([], adding: doses("a") + doses("b")).count == 20_000)
    }

    /// Days of long ago are read without the years after them: a damaged later month isn't even opened.
    @Test func farDaysOnly() async throws {
        let folder = URL.temporaryDirectory.appending(path: "far-\(UUID().uuidString)", directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: folder) }
        let store = ReadingsFileStore(directory: folder, clock: FakeClock(Self.now))
        let months = folder.appending(path: ReadingsFileStore.monthsFolder, directoryHint: .isDirectory)
        let start = Date(timeIntervalSince1970: 1_700_000_000)
        try await store.merge((0..<300).map { Reading(t: start.addingTimeInterval(Double($0) * 86_400), mgdl: 100) })
        let last = try #require(
            try FileManager.default.contentsOfDirectory(atPath: months.path).max())
        try Data("nonsense\nmore\n".utf8).write(to: months.appending(path: last))
        #expect(try await store.load(from: start, to: start.addingTimeInterval(86_400)).count == 1)
        #expect(try await store.oldest() == start)
        #expect(await store.issue == nil)
    }

    /// What every app exports comes back as it was written, whatever zone it is read in.
    @Test func exports() async throws {
        let now = Date(timeIntervalSince1970: 1_793_000_000)
        let readings = (0..<600).map {
            Reading(t: now.addingTimeInterval(Double($0 - 600) * 300), mgdl: 60 + $0 % 200, sensorRate: 0.5)
        }
        let entries = [
            Treatment(k: .rapid, a: 4.5, t: 1_792_900_000, n: "=lunch", u: 1, o: .mac),
            Treatment(k: .note, a: 0, t: 1_792_950_000, n: "a, \"b\"", u: 1, o: .phone),
        ]
        let text = GlucoseCsv.write(
            readings: readings, treatments: entries, from: 0, to: 1_800_000_000,
            zone: TimeZone(identifier: "Europe/Madrid")!,
            generatedAt: 1_793_000_000)
        let file = try HistoryFile.read(Data(text.utf8), zone: TimeZone(identifier: "America/Lima")!, now: now)
        #expect(file.source == .file)
        #expect(await self.readings(file) == readings)
        #expect(
            file.entries.map { [$0.treatment.k.rawValue, "\($0.treatment.a)", "\($0.treatment.t)", $0.treatment.n] }
                == entries.map { [$0.k.rawValue, "\($0.a)", "\($0.t)", $0.n] })
        // and nothing of it is new where it came from
        #expect(ImportRules.filling(readings, with: await self.readings(file)).isEmpty)
        #expect(ImportRules.entries(entries, adding: file.entries).isEmpty)
    }

    /// Three days written on a trip, 7 hours off: they move onto what the sensor said, a dose with them; a day with
    /// nothing to compare stays.
    @Test func theZoneOfATrip() {
        let start = Date(timeIntervalSince1970: 1_792_972_800)
        let kept = (0..<576).map {
            Reading(t: start.addingTimeInterval(Double($0) * 300 + 20), mgdl: 80 + ($0 * 37) % 170)
        }
        let off = kept.map { Reading(t: $0.t.addingTimeInterval(-7 * 3600 - 20), mgdl: $0.mgdl) }
        var clock = FileClock()
        let placed = clock.place(off, beside: kept)
        #expect(zip(placed, kept).allSatisfy { abs($0.t.timeIntervalSince($1.t)) <= 20 })
        let dose = ImportEntry(Treatment(k: .rapid, a: 2, t: Int64(off[300].t.timeIntervalSince1970), u: 1, o: .phone))
        #expect(clock.place([dose])[0].treatment.t == dose.treatment.t + 7 * 3600)
        var other = FileClock()
        #expect(other.place(off, beside: []) == off)
    }
}
