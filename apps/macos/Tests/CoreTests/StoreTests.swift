// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

struct StoreTests {
    let directory = FileManager.default.temporaryDirectory.appending(path: "sukrara-stores-\(UUID().uuidString)")
    let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_000))

    func reading(_ minutesAgo: Int, _ mgdl: Int, rate: Double? = nil) -> Reading {
        Reading(t: clock.now.addingTimeInterval(Double(-minutesAgo * 60)), mgdl: mgdl, sensorRate: rate)
    }

    var csv: URL { directory.appending(path: ReadingsFileStore.fileName) }

    @Test func readingsRoundTripAppendAndFirstPerTimeKept() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.merge([reading(2, 120, rate: 0.5), reading(1, 125)])
        try await store.merge([reading(0, 130)])  // append path
        try await store.merge([reading(1, 999)])  // same t: the first stays
        let reopened = ReadingsFileStore(directory: directory, clock: clock)
        let all = try await reopened.load(since: .distantPast)
        #expect(all.map(\.mgdl) == [120, 125, 130])
        #expect(all.first?.sensorRate == 0.5 && all.last?.sensorRate == nil)
        let text = try String(contentsOf: csv, encoding: .utf8)
        #expect(text.hasPrefix("t_ms,mgdl,rate\n") && text.hasSuffix("\n"))
        #expect(await reopened.issue == nil)
    }

    /// The wearer's phone corrected its newest reading (and an older one) under its time.
    @Test func aCorrectedReadingReplacesTheOneAtItsTime() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.correct([reading(2, 120), reading(1, 72)])
        try await store.correct([reading(1, 52)])
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [120, 52])
        try await store.correct([reading(0, 50), reading(1, 53), reading(2, 120)])
        try await store.correct([])
        let reopened = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await reopened.load(since: .distantPast).map(\.mgdl) == [120, 53, 50])
    }

    @Test func olderReadingsAreInsertedInOrder() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.merge([reading(0, 130)])
        try await store.merge([reading(10, 110)])  // backfill: rewrite path
        #expect(
            try await ReadingsFileStore(directory: directory, clock: clock).load(since: .distantPast).map(\.mgdl)
                == [110, 130])
    }

    var months: URL { directory.appending(path: ReadingsFileStore.monthsFolder) }

    func month(_ name: String) -> URL { months.appending(path: "\(name).csv") }

    func exists(_ url: URL) -> Bool { FileManager.default.fileExists(atPath: url.path) }

    func lines(_ url: URL) throws -> [String] {
        try String(contentsOf: url, encoding: .utf8).split(separator: "\n").dropFirst().map(String.init)
    }

    /// Every reading stays (#302): a month that ended more than 90 days ago (now is 2027-01-15 08:00 UTC, so
    /// September 2026 and before) goes into its own file, the rest stays in `readings.csv`.
    @Test func everyReadingIsKeptAndOldMonthsAreSealed() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        let day = 60 * 24
        try await store.merge([
            reading(day * 1000, 80), reading(day * 200, 90), reading(day * 120, 100), reading(day * 100, 110),
            reading(0, 130),
        ])
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [80, 90, 100, 110, 130])
        #expect(exists(month("2024-04")) && exists(month("2026-06")) && exists(month("2026-09")))
        #expect(try lines(csv).count == 2, "October on: the open part")
        let reopened = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await reopened.load(since: .distantPast).map(\.mgdl) == [80, 90, 100, 110, 130])
        #expect(
            try await reopened.load(since: clock.now.addingTimeInterval(-130 * 86_400)).map(\.mgdl) == [100, 110, 130])
        // a backfill into a sealed month rewrites only that month; a time it holds keeps its reading
        try await reopened.merge([reading(day * 121, 95), reading(day * 120, 999)])
        #expect(try lines(month("2026-09")).count == 2)
        #expect(try await reopened.load(since: .distantPast).map(\.mgdl) == [80, 90, 95, 100, 110, 130])
        #expect(await reopened.issue == nil)
    }

    /// What a view reads (90 days at most) comes from `readings.csv` alone: a damaged month isn't even opened.
    @Test func aViewsPeriodReadsNoMonthFile() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.merge([reading(60 * 24 * 200, 90), reading(60 * 24 * 89, 110), reading(0, 130)])
        try "t_ms,mgdl,rate\ngarbage\n".write(to: month("2026-06"), atomically: true, encoding: .utf8)
        let reopened = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await reopened.load(since: clock.now.addingTimeInterval(-90 * 86_400)).map(\.mgdl) == [110, 130])
        #expect(await reopened.issue == nil)
    }

    /// Time passing seals a month that was open: the next write moves it out, nothing is lost.
    @Test func aMonthIsSealedWhenItEndsMoreThan90DaysAgo() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.merge([reading(60 * 24 * 80, 100), reading(0, 120)])  // 2026-10-27: open
        #expect(!exists(months))
        clock.advance(by: 60 * 86_400)
        try await store.merge([reading(0, 130)])
        #expect(exists(month("2026-10")))
        #expect(try lines(csv).count == 2)
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [100, 120, 130])
    }

    /// A `readings.csv` from before the months (all of it in one file) is the open part with months to seal: the first
    /// load seals them, no reading lost.
    @Test func aSingleFileHistoryIsSealedOnLoad() async throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let rows = [reading(60 * 24 * 110, 100), reading(60 * 24 * 85, 110), reading(1, 120)]
            .map { "\(Int64($0.t.timeIntervalSince1970 * 1000)),\($0.mgdl)," }
        try (["t_ms,mgdl,rate"] + rows).joined(separator: "\n").appending("\n")
            .write(to: csv, atomically: true, encoding: .utf8)
        let store = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await store.load(since: clock.now.addingTimeInterval(-7 * 86_400)).map(\.mgdl) == [120])
        #expect(try lines(month("2026-09")).count == 1)
        #expect(try lines(csv).count == 2)
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [100, 110, 120])
    }

    /// A month's file is UTC's calendar month: the last millisecond of June and the first of July go apart, 29 February
    /// into February.
    @Test func monthsAreUTCCalendarMonths() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        let july = Date(timeIntervalSince1970: 1_782_864_000)  // 2026-07-01T00:00:00Z
        let leap = Date(timeIntervalSince1970: 1_709_164_800)  // 2024-02-29T00:00:00Z
        try await store.merge([
            Reading(t: july.addingTimeInterval(-0.001), mgdl: 100), Reading(t: july, mgdl: 110),
            Reading(t: leap, mgdl: 120),
        ])
        #expect(try lines(month("2026-06")) == ["1782863999999,100,"])
        #expect(try lines(month("2026-07")) == ["1782864000000,110,"])
        #expect(try lines(month("2024-02")) == ["1709164800000,120,"])
    }

    /// A damaged month is copied aside and reported; its good lines stay.
    @Test func aDamagedMonthIsQuarantinedAndKeepsItsGoodLines() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.merge([reading(60 * 24 * 200, 90), reading(0, 130)])
        let june = month("2026-06")
        let good = try lines(june)
        try (["t_ms,mgdl,rate"] + good + ["garbage"]).joined(separator: "\n").appending("\n")
            .write(to: june, atomically: true, encoding: .utf8)
        let reopened = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await reopened.load(since: .distantPast).map(\.mgdl) == [90, 130])
        let issue = try #require(await reopened.issue)
        #expect(issue.file == "2026-06.csv")
        #expect(exists(try #require(issue.quarantined)))
        #expect(try lines(june) == good)
    }

    @Test func truncatedLastLineIsDroppedQuietly() async throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try "t_ms,mgdl,rate\n1800000000000,120,\n+1800000030000,121,1e-05\n18000000600".write(
            to: csv, atomically: true, encoding: .utf8)
        let store = ReadingsFileStore(directory: directory, clock: clock)
        let read = try await store.load(since: .distantPast)
        #expect(read.map(\.mgdl) == [120, 121] && read.last?.sensorRate == 1e-05)
        #expect(await store.issue == nil)
    }

    /// #385: a crash just before the line end: the last reading is whole, and the next one doesn't join it.
    @Test func aLastLineWithoutItsLineEndIsKeptApartFromTheNext() async throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try "t_ms,mgdl,rate\n1800000000000,120,\n1800000060000,121,0.5".write(
            to: csv, atomically: true, encoding: .utf8)
        let store = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [120, 121])
        try await store.merge([Reading(t: Date(timeIntervalSince1970: 1_800_000_120), mgdl: 122)])
        let reopened = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await reopened.load(since: .distantPast).map(\.mgdl) == [120, 121, 122])
        #expect(await reopened.issue == nil)
    }

    @Test func corruptLinesQuarantineTheFileAndKeepTheGoodOnes() async throws {
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        try "t_ms,mgdl,rate\n1799999940000,118,\ngarbage\n1800000000000,120,0.1\n".write(
            to: csv, atomically: true, encoding: .utf8)
        let store = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [118, 120])
        let issue = try #require(await store.issue)
        #expect(issue.file == "readings.csv")
        #expect(FileManager.default.fileExists(atPath: try #require(issue.quarantined).path))
        #expect(!(try String(contentsOf: csv, encoding: .utf8)).contains("garbage"))
    }

    @Test func removeAllForgetsEverything() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.merge([reading(60 * 24 * 200, 90), reading(0, 130)])
        try await store.removeAll()
        #expect(!exists(months) && !exists(csv))
        #expect(try await ReadingsFileStore(directory: directory, clock: clock).load(since: .distantPast).isEmpty)
    }

    /// *Keep it*: the store's files move aside whole, months too, and read back from there.
    @Test func keepingMovesTheMonthsToo() async throws {
        let store = ReadingsFileStore(directory: directory, clock: clock)
        try await store.merge([reading(60 * 24 * 200, 90), reading(0, 130)])
        let kept = directory.appending(path: "kept")
        let info = KeptHistory.Info(id: KeptHistory.id(.sukrara, "ana"), name: "Ana", keptAt: 1)
        try KeptHistory.keep(from: directory, files: ReadingsFileStore.files, as: info, in: kept)
        #expect(!exists(months) && !exists(csv))
        #expect(await KeptHistory.readings(info.id, in: kept).map(\.mgdl) == [90, 130])
        #expect(await KeptHistory.readings(info.id, in: kept, since: clock.now.addingTimeInterval(-86_400)).count == 1)
    }

    /// A disk that refuses writes (full): what comes in is there to read all the same, also with months to seal, and the
    /// next write that works puts it all in the file.
    @Test func aRefusedWriteKeepsTheReadingsInMemoryUntilOneWorks() async throws {
        let old = ReadingsFileStore(directory: directory, clock: clock)
        try await old.merge([reading(10, 90)])
        // months later: what is in the file belongs to a sealed month now, and nothing can be written
        clock.advance(by: 200 * 86_400)
        try DiskFull.refuse(directory)
        let store = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [90])
        await #expect(throws: (any Error).self) { try await store.merge([reading(5, 110)]) }
        await #expect(throws: (any Error).self) { try await store.merge([reading(4, 111)]) }
        #expect(try await store.load(since: .distantPast).map(\.mgdl) == [90, 110, 111])
        try DiskFull.allow(directory)
        try await store.merge([reading(3, 112)])
        let reopened = ReadingsFileStore(directory: directory, clock: clock)
        #expect(try await reopened.load(since: .distantPast).map(\.mgdl) == [90, 110, 111, 112])
    }

    @Test func treatmentsRoundTripAndCorruption() async throws {
        let store = TreatmentFileStore(directory: directory, clock: clock)
        let entry = FollowedTreatments.Entry(
            treatment: Treatment(id: "a", k: .rapid, a: 2, t: 1_800_000_000, u: 1, o: .follower),
            creator: "f", delivery: .sending, sentEventId: "e")
        try await store.save(FollowedTreatments(entries: ["a": entry]))
        let reopened = TreatmentFileStore(directory: directory, clock: clock)
        #expect(await reopened.load().entries["a"] == entry)
        #expect(await reopened.load().unsentCount == 1)

        try "{not json".write(to: await store.url, atomically: true, encoding: .utf8)
        let broken = TreatmentFileStore(directory: directory, clock: clock)
        #expect(await broken.load().entries.isEmpty)
        #expect(await broken.issue?.quarantined != nil)
    }

    @Test func jsonFileStoreRoundTripAndAbsent() async throws {
        let store = SensorStateStore(url: directory.appending(path: "sensor.json"), clock: clock)
        #expect(await store.load() == nil)
        let sensor = WearerSensor(start: 1, end: 2, warmupEnd: 3)
        try await store.save(sensor)
        #expect(await SensorStateStore(url: directory.appending(path: "sensor.json")).load() == sensor)
        try await store.save(nil)
        #expect(await store.load() == nil)
    }

    /// The runtime publishes a snapshot on every relay event: the file is read once, then the store answers from
    /// memory (it is the file's only writer); a broken file is still quarantined on that first read.
    @Test func jsonFileStoreReadsItsFileOnce() async throws {
        let url = directory.appending(path: "wearer-settings.json")
        let store = WearerSettingsStore(url: url, clock: clock)
        try await store.save(MirroredSettings(u: 1, json: "{}"))
        try FileManager.default.removeItem(at: url)
        #expect(await store.load()?.u == 1)
        try "{not json".write(to: url, atomically: true, encoding: .utf8)
        let broken = WearerSettingsStore(url: url, clock: clock)
        #expect(await broken.load() == nil)
        #expect(await broken.issue?.quarantined != nil)
        try "{not json either".write(to: url, atomically: true, encoding: .utf8)
        #expect(await broken.load() == nil)  // known absent: not read (or quarantined) again
    }
}
