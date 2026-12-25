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
        var files: [File], filling: [Filling], adding: [Adding]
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
