// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraCore

/// A saved file that is there and can't be read for a while (#426): never written over, and nothing of either time is lost.
@Suite struct UnreadFileTests {
    /// 2026-06-15.
    static let start = Date(timeIntervalSince1970: 1_781_500_000)
    private let folder = FileManager.default.temporaryDirectory.appending(
        path: "unread-\(UUID().uuidString)", directoryHint: .isDirectory)
    private let clock = FakeClock(start)

    init() throws { try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true) }

    private func file(_ name: String) -> URL { folder.appending(path: name, directoryHint: .notDirectory) }

    /// No permission to read it: as a disk that refuses, or no free file handle.
    private func lock(_ url: URL, _ on: Bool = true) throws {
        try FileManager.default.setAttributes([.posixPermissions: on ? 0 : 0o644], ofItemAtPath: url.path)
    }

    /// The bytes of a locked file.
    private func bytes(_ url: URL) throws -> Data {
        try lock(url, false)
        defer { try? lock(url) }
        return try Data(contentsOf: url)
    }

    private func standIns() throws -> [String] {
        try FileManager.default.subpathsOfDirectory(atPath: folder.path).filter { $0.contains(".meanwhile-") }
    }

    private func reading(_ minutesAgo: Double, _ mgdl: Int) -> Reading {
        Reading(t: Self.start.addingTimeInterval(-minutesAgo * 60), mgdl: mgdl)
    }

    /// The old readings on the disk, and their file.
    private func oldReadings() async throws -> URL {
        try await ReadingsFileStore(directory: folder, clock: clock).merge([reading(30, 101), reading(20, 102)])
        return file("readings.csv")
    }

    private func values(_ store: ReadingsFileStore) async throws -> [Int] {
        try await store.load(since: .distantPast).map(\.mgdl)
    }

    // MARK: readings

    @Test func readingsAtTheStartAndBackInTheSameRun() async throws {
        let url = try await oldReadings()
        try lock(url)
        let before = try bytes(url)
        let store = ReadingsFileStore(directory: folder, clock: clock)
        try await store.merge([reading(10, 103)])
        try await store.merge([reading(9, 104)])
        #expect(try await values(store) == [103, 104])
        #expect(try bytes(url) == before, "written over")
        await #expect(throws: (any Error).self) { try await store.all() }
        #expect(await !store.cameBack())

        try lock(url, false)
        clock.advance(by: 11)
        try await store.merge([reading(8, 105)])
        #expect(try await values(store) == [101, 102, 103, 104, 105])
        #expect(await store.cameBack())
        #expect(await !store.cameBack())
        #expect(try standIns() == [])
        #expect(try await values(ReadingsFileStore(directory: folder, clock: clock)) == [101, 102, 103, 104, 105])
    }

    @Test func readingsWithTheAppEndedMeanwhile() async throws {
        let url = try await oldReadings()
        try lock(url)
        let before = try bytes(url)
        try await ReadingsFileStore(directory: folder, clock: clock).merge([reading(10, 103)])
        // the next start can't read it either
        clock.advance(by: 60)
        let second = ReadingsFileStore(directory: folder, clock: clock)
        #expect(try await values(second) == [103])
        #expect(
            UnreadFiles.shared.lasting(in: folder, now: clock.now).map(\.file) == ["readings.csv"],
            "since the start before")
        try await second.merge([reading(9, 104)])
        #expect(try standIns().count == 1)
        #expect(try bytes(url) == before)
        // the one after that can
        try lock(url, false)
        clock.advance(by: 60)
        let third = ReadingsFileStore(directory: folder, clock: clock)
        #expect(try await values(third) == [101, 102, 103, 104])
        #expect(try standIns() == [])
        #expect(try await third.all().count == 4)
        #expect(UnreadFiles.shared.lasting(in: folder, now: clock.now) == [])
    }

    /// What stands in for the file can't be read either: it stays too.
    @Test func readingsWithNothingReadable() async throws {
        let url = try await oldReadings()
        try lock(url)
        try await ReadingsFileStore(directory: folder, clock: clock).merge([reading(10, 103)])
        let first = file(try #require(try standIns().first))
        try lock(first)
        clock.advance(by: 60)
        try await ReadingsFileStore(directory: folder, clock: clock).merge([reading(9, 104)])
        for one in [url, first] { try lock(one, false) }
        clock.advance(by: 60)
        #expect(try await values(ReadingsFileStore(directory: folder, clock: clock)) == [101, 102, 103, 104])
        #expect(try standIns() == [])
    }

    @Test func aReadingCorrectedMeanwhileCounts() async throws {
        let url = try await oldReadings()
        try lock(url)
        let store = ReadingsFileStore(directory: folder, clock: clock)
        try await store.correct([reading(20, 99), reading(10, 103)])
        try await store.correct([reading(10, 104)])
        try lock(url, false)
        #expect(try await values(ReadingsFileStore(directory: folder, clock: clock)) == [101, 99, 104])
    }

    /// The app ended after the file was written and before what stood in for it went: what came later counts.
    @Test func anOldStandInNeverCountsAgain() async throws {
        let url = try await oldReadings()
        try ReadingsFileStore.write([reading(20, 55), reading(15, 103)], to: file("readings.csv.meanwhile-1"))
        try FileManager.default.setAttributes(
            [.modificationDate: Date(timeIntervalSinceNow: -3600)], ofItemAtPath: file("readings.csv.meanwhile-1").path)
        #expect(try await values(ReadingsFileStore(directory: folder, clock: clock)) == [101, 102, 103])
        #expect(try standIns() == [])
        #expect(FileManager.default.fileExists(atPath: url.path))
    }

    @Test func readingsInTheMiddle() async throws {
        let store = ReadingsFileStore(directory: folder, clock: clock)
        try await store.merge([reading(30, 101)])
        try lock(file("readings.csv"))
        try await store.merge([reading(10, 103)])
        // the new file has the old one's permissions
        try lock(file("readings.csv"), false)
        #expect(try await values(ReadingsFileStore(directory: folder, clock: clock)) == [101, 103])
    }

    @Test func aSealedMonth() async throws {
        let old = Self.start.addingTimeInterval(-300 * 86_400)
        func of(_ minute: Double, _ mgdl: Int) -> Reading {
            Reading(t: old.addingTimeInterval(minute * 60), mgdl: mgdl)
        }
        let store = ReadingsFileStore(directory: folder, clock: clock)
        try await store.merge([of(0, 201), of(1, 202), reading(5, 100)])
        let months = folder.appending(path: ReadingsFileStore.monthsFolder, directoryHint: .isDirectory)
        let name = try #require(try FileManager.default.contentsOfDirectory(atPath: months.path).first)
        let month = months.appending(path: name, directoryHint: .notDirectory)
        try lock(month)
        let before = try bytes(month)
        try await store.merge([of(2, 203)])
        try await store.merge([of(3, 204)])
        #expect(try bytes(month) == before, "written over")
        #expect(try await values(store) == [203, 204, 100])
        await #expect(throws: (any Error).self) { try await store.all() }
        #expect(try standIns().count == 1)
        // nobody asks for that month: it is put right all the same
        try lock(month, false)
        clock.advance(by: 11)
        try await store.merge([reading(4, 101)])
        #expect(try standIns() == [])
        #expect(
            try await ReadingsFileStore(directory: folder, clock: clock).all().map(\.mgdl) == [
                201, 202, 203, 204, 100, 101,
            ])
    }

    @Test func damagedReadingsThatCantBeCopied() async throws {
        let url = try await oldReadings()
        try Data("t_ms,mgdl,rate\nrubbish\n\(ReadingsFileStore.encode(reading(20, 102)))\n".utf8).write(to: url)
        let before = try Data(contentsOf: url)
        try await StoreFiles.$copy.withValue({ _, _ in throw CocoaError(.fileWriteOutOfSpace) }) {
            let store = ReadingsFileStore(directory: folder, clock: clock)
            try await store.merge([reading(10, 103)])
            #expect(try await values(store) == [102, 103])
            #expect(await store.issue?.quarantined == nil)
        }
        #expect(try Data(contentsOf: url) == before, "the only copy")
        clock.advance(by: 60)
        let next = ReadingsFileStore(directory: folder, clock: clock)
        #expect(try await values(next) == [102, 103])
        #expect(try Data(contentsOf: #require(await next.issue?.quarantined)) == before)
        #expect(try standIns() == [])
    }

    @Test func aDeletedHistoryIsGoneThoughItCantBeRead() async throws {
        let url = try await oldReadings()
        try lock(url)
        let store = ReadingsFileStore(directory: folder, clock: clock)
        try await store.merge([reading(10, 103)])
        try await store.removeAll()
        #expect(try FileManager.default.contentsOfDirectory(atPath: folder.path) == [])
        #expect(UnreadFiles.shared.lasting(in: folder, now: .distantFuture) == [])
    }

    // MARK: one value a file

    private func entry(_ id: String, u: Int64, del: Bool = false) -> Treatment {
        Treatment(id: id, k: .carbs, a: 10, t: Int64(Self.start.timeIntervalSince1970), u: u, del: del, o: .mac)
    }

    private typealias LogStore = JSONFileStore<TreatmentLog>

    private func oldLog() async throws -> URL {
        let url = file("log.json")
        try await LogStore(url: url, clock: clock).save(
            TreatmentLog(entries: [entry("a", u: 1), entry("gone", u: 9, del: true), entry("edited", u: 2)]))
        return url
    }

    @Test func aLogAtTheStartAndBackInTheSameRun() async throws {
        let url = try await oldLog()
        try lock(url)
        let before = try bytes(url)
        let store = LogStore(url: url, clock: clock)
        #expect(await store.load() == nil)
        #expect(await store.isUnread)
        // whoever keeps their own goes on without the old one
        var mine = TreatmentLog(entries: [entry("new", u: 3), entry("gone", u: 5), entry("edited", u: 4, del: true)])
        try await store.save(mine)
        #expect(try bytes(url) == before, "written over")
        #expect(await store.back() == nil)

        try lock(url, false)
        clock.advance(by: 11)
        mine.merge([entry("later", u: 6)])
        try await store.save(mine)
        let all = try #require(await LogStore(url: url, clock: clock).load())
        #expect(all.live.map(\.id) == ["a", "later", "new"], "deleted stays deleted, whichever log says so")
        #expect(try standIns() == [])
        // still without it: a save of theirs loses nothing
        try await store.save(mine)
        #expect(await LogStore(url: url, clock: clock).load() == all)
        let was = try #require(await store.back())
        mine = .joined(was, mine)
        await store.taken()
        #expect(await store.back() == nil)
        #expect(mine == all)
    }

    @Test func aLogWithTheAppEndedMeanwhile() async throws {
        let url = try await oldLog()
        try lock(url)
        for id in ["one", "two"] {
            clock.advance(by: 60)
            let store = LogStore(url: url, clock: clock)
            var mine = await store.load() ?? TreatmentLog()
            mine.merge([entry(id, u: 3)])
            try await store.save(mine)
        }
        #expect(try standIns().count == 1)
        try lock(url, false)
        clock.advance(by: 60)
        #expect(await LogStore(url: url, clock: clock).load()?.live.map(\.id) == ["a", "edited", "one", "two"])
        #expect(try standIns() == [])
    }

    /// A save the disk refused makes it read again, and just then it can't be.
    @Test func aLogInTheMiddle() async throws {
        let url = try await oldLog()
        let store = LogStore(url: url, clock: clock)
        var mine = try #require(await store.load())
        mine.merge([entry("new", u: 3)])
        try FileManager.default.setAttributes([.posixPermissions: 0o555], ofItemAtPath: folder.path)
        await #expect(throws: (any Error).self) { try await store.save(mine) }
        try FileManager.default.setAttributes([.posixPermissions: 0o755], ofItemAtPath: folder.path)
        try lock(url)
        let before = try bytes(url)
        #expect(await store.load() == nil)
        try await store.save(TreatmentLog(entries: [entry("new", u: 3)]))
        #expect(try bytes(url) == before, "written over")
        try lock(url, false)
        clock.advance(by: 11)
        #expect(await store.load()?.live.map(\.id) == ["a", "edited", "new"])
    }

    @Test func aDamagedLogThatCantBeCopied() async throws {
        let url = file("log.json")
        try Data("{broken".utf8).write(to: url)
        try await StoreFiles.$copy.withValue({ _, _ in throw CocoaError(.fileWriteOutOfSpace) }) {
            let store = LogStore(url: url, clock: clock)
            #expect(await store.load() == nil)
            try await store.save(TreatmentLog(entries: [entry("new", u: 3)]))
            #expect(await store.issue?.quarantined == nil)
        }
        #expect(try Data(contentsOf: url) == Data("{broken".utf8), "the only copy")
        clock.advance(by: 60)
        let next = LogStore(url: url, clock: clock)
        #expect(await next.load()?.live.map(\.id) == ["new"])
        #expect(try Data(contentsOf: #require(await next.issue?.quarantined)) == Data("{broken".utf8))
    }

    /// "Nothing to keep any more" isn't said of what nobody could read; a person's *Delete* is.
    @Test func nothingToKeepLeavesTheFile() async throws {
        let url = try await oldLog()
        try lock(url)
        let store = LogStore(url: url, clock: clock)
        try await store.save(TreatmentLog(entries: [entry("new", u: 3)]))
        try await store.save(nil)
        #expect(try FileManager.default.contentsOfDirectory(atPath: folder.path) == ["log.json"])
        await store.remove()
        #expect(try FileManager.default.contentsOfDirectory(atPath: folder.path) == [])
    }

    @Test func theFollowersTreatments() async throws {
        func log(_ ids: [String]) -> FollowedTreatments {
            FollowedTreatments(
                entries: Dictionary(
                    uniqueKeysWithValues: ids.map { ($0, .init(treatment: entry($0, u: 1), creator: "k")) }))
        }
        try await TreatmentFileStore(directory: folder, clock: clock).save(log(["a", "b"]))
        let url = file(TreatmentFileStore.fileName)
        try lock(url)
        let before = try bytes(url)
        let store = TreatmentFileStore(directory: folder, clock: clock)
        #expect(await store.load() == FollowedTreatments())
        try await store.save(log(["c"]))
        #expect(try bytes(url) == before, "written over")
        await #expect(throws: (any Error).self) { try await store.all() }
        try lock(url, false)
        clock.advance(by: 11)
        #expect(await store.load().entries.keys.sorted() == ["a", "b", "c"])
        // one that began before the file could be read
        try await store.save(log(["c", "d"]))
        #expect(
            await TreatmentFileStore(directory: folder, clock: clock).load().entries.keys.sorted() == [
                "a", "b", "c", "d",
            ])
        #expect(try standIns() == [])
    }

    // MARK: the pump

    private static let pump = PumpSourceInfo(
        id: "a", model: nil, algorithm: .pump,
        caps: PumpCaps(
            liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: true, sendsMax: true,
            liveBolus: true),
        rank: .online, everyS: 300, delayS: 60)
    private func insulin(_ daysAgo: Double, _ units: Double) -> PumpUpdate {
        let t = Int64(Self.start.timeIntervalSince1970 - daysAgo * 86_400)
        return PumpUpdate(iob: [IobPoint(t: t, units: units)])
    }

    private func units(_ store: PumpFileStore) async throws -> [Double] {
        try await store.rows("a")?.iob.sorted { $0.t < $1.t }.map(\.units) ?? []
    }

    /// Each of its files, one at a time: the old rows, those of two runs without it, then everything.
    @Test(arguments: ["pump.json", "pump-log.jsonl", "pump-months"]) func thePump(_ name: String) async throws {
        let first = PumpFileStore(directory: folder, clock: clock)
        try await first.attach(Self.pump)
        try await first.store(Self.pump, insulin(90, 1))
        // folded: the old row goes to its month
        _ = try await PumpFileStore(directory: folder, clock: clock).attached()
        try await PumpFileStore(directory: folder, clock: clock).store(Self.pump, insulin(0.3, 2))
        var url = file(name)
        if name == "pump-months" {
            url = url.appending(path: try #require(try FileManager.default.contentsOfDirectory(atPath: url.path).first))
        }
        try lock(url)
        let before = try bytes(url)
        for (days, units) in [(0.2, 3.0), (89.99, 1.5)] {
            clock.advance(by: 60)
            let store = PumpFileStore(directory: folder, clock: clock)
            try await store.store(Self.pump, insulin(days, units))
            #expect(try await self.units(store).contains(units))
            await #expect(throws: (any Error).self) { try await store.take("a") }
        }
        #expect(try bytes(url) == before, "written over")
        let last = PumpFileStore(directory: folder, clock: clock)
        try await last.store(Self.pump, insulin(0.1, 4))
        try lock(url, false)
        clock.advance(by: 11)
        #expect(try await units(last) == [1, 1.5, 2, 3, 4], "in the same run")
        #expect(try await last.attached().map(\.id) == ["a"])
        #expect(try await units(PumpFileStore(directory: folder, clock: clock)) == [1, 1.5, 2, 3, 4])
        #expect(try standIns() == [])
    }

    /// The log had the changes since the last fold, and no new one takes its place when it can't be opened for the next.
    @Test func aPumpsLogThatCantBeOpenedInTheMiddle() async throws {
        let store = PumpFileStore(directory: folder, clock: clock)
        try await store.attach(Self.pump)
        try await store.store(Self.pump, insulin(0.3, 1))
        try await store.store(Self.pump, insulin(0.2, 2))
        try lock(file("pump-log.jsonl"))
        try await store.store(Self.pump, insulin(0.1, 3))
        #expect(try await units(PumpFileStore(directory: folder, clock: clock)) == [1, 2, 3])
        try await store.store(Self.pump, insulin(0.05, 4))
        #expect(try await units(PumpFileStore(directory: folder, clock: clock)) == [1, 2, 3, 4])
    }

    /// A followed person's rows go when they are followed no more, whichever file can't be read then: the next one has the same id.
    @Test(arguments: ["pump.json", "pump-log.jsonl", "a month", "pump-months"], [false, true])
    func aForgottenPumpIsGone(_ name: String, _ endsMeanwhile: Bool) async throws {
        let first = PumpFileStore(directory: folder, clock: clock)
        try await first.attach(Self.pump)
        try await first.store(Self.pump, insulin(90, 1))
        _ = try await PumpFileStore(directory: folder, clock: clock).attached()
        let theirs = PumpFileStore(directory: folder, clock: clock)
        try await theirs.store(Self.pump, insulin(0.3, 2))
        var url = file(name)
        if name == "a month" {
            let months = file("pump-months")
            url = months.appending(
                path: try #require(try FileManager.default.contentsOfDirectory(atPath: months.path).first))
        }
        func lock(_ on: Bool) throws {
            let mode = on ? 0 : name == "pump-months" ? 0o755 : 0o644
            try FileManager.default.setAttributes([.posixPermissions: mode], ofItemAtPath: url.path)
        }
        try lock(true)
        var store = PumpFileStore(directory: folder, clock: clock)
        try await store.forget("a")
        #expect(try await units(store) == [])
        #expect(try await store.attached().isEmpty)
        clock.advance(by: 60)
        try await store.store(Self.pump, insulin(0.1, 3))
        try await store.store(Self.pump, insulin(80, 4))
        if endsMeanwhile { store = PumpFileStore(directory: folder, clock: clock) }
        #expect(try await store.replay("a", now: Int64(clock.now.timeIntervalSince1970))?.iob.map(\.units) == [3])
        try lock(false)
        clock.advance(by: 11)
        #expect(try await units(store) == [4, 3], "in the same run")
        #expect(try await units(PumpFileStore(directory: folder, clock: clock)) == [4, 3])
        #expect(try standIns() == [])
    }

    /// An answer that lists an old day in full, while that day's month can't be read: its rows still go, later.
    @Test func aPumpsOldDayReplacedMeanwhile() async throws {
        let first = PumpFileStore(directory: folder, clock: clock)
        let t = Int64(Self.start.timeIntervalSince1970 - 90 * 86_400)
        try await first.store(Self.pump, PumpUpdate(doses: [AutoDose(t: t, units: 1, bolus: true)]))
        _ = try await PumpFileStore(directory: folder, clock: clock).attached()
        let months = file("pump-months")
        let url = months.appending(
            path: try #require(try FileManager.default.contentsOfDirectory(atPath: months.path).first))
        try lock(url)
        try await PumpFileStore(directory: folder, clock: clock).store(
            Self.pump,
            PumpUpdate(
                doses: [AutoDose(t: t + 60, units: 2, bolus: true)], covers: PumpSpan(from: t - 3600, to: t + 3600)))
        try lock(url, false)
        let rows = try await PumpFileStore(directory: folder, clock: clock).rows("a")
        #expect(rows?.doses.map(\.units) == [2])
    }

    @Test func aDamagedPumpThatCantBeCopied() async throws {
        try Data("{broken".utf8).write(to: file("pump.json"))
        try Data("rubbish\n".utf8).write(to: file("pump-log.jsonl"))
        try await StoreFiles.$copy.withValue({ _, _ in throw CocoaError(.fileWriteOutOfSpace) }) {
            let store = PumpFileStore(directory: folder, clock: clock)
            try await store.store(Self.pump, insulin(0.1, 4))
            #expect(try await units(store) == [4])
        }
        #expect(try Data(contentsOf: file("pump.json")) == Data("{broken".utf8), "the only copy")
        #expect(try Data(contentsOf: file("pump-log.jsonl")) == Data("rubbish\n".utf8), "the only copy")
        clock.advance(by: 60)
        #expect(try await units(PumpFileStore(directory: folder, clock: clock)) == [4])
        let copies = try FileManager.default.contentsOfDirectory(atPath: folder.path).filter {
            $0.contains(".corrupt-")
        }
        #expect(copies.count == 2)
        #expect(try standIns() == [])
    }

    // MARK: when the person hears of it

    @Test func onlyWhatLastsIsTold() async throws {
        let url = try await oldLog()
        try lock(url)
        _ = await LogStore(url: url, clock: clock).load()
        #expect(UnreadFiles.shared.lasting(in: folder, now: clock.now.addingTimeInterval(299)) == [])
        #expect(
            UnreadFiles.shared.lasting(in: folder, now: clock.now.addingTimeInterval(301))
                == [StoreIssue(file: "log.json", quarantined: nil, isUnread: true)])
        #expect(UnreadFiles.shared.lasting(in: file("elsewhere"), now: .distantFuture) == [])
    }

    @Test func noFileIsNoError() throws {
        guard case .none = StoreFiles.look(file("nowhere/at/all")) else { return #expect(Bool(false)) }
        try Data("x".utf8).write(to: file("x"))
        try lock(file("x"))
        guard case .unread(let error) = StoreFiles.look(file("x")) else { return #expect(Bool(false)) }
        #expect(!StoreFiles.isLocked(error), "no permission isn't an iPhone before its first unlock")
        #expect(
            StoreFiles.isLocked(CocoaError(.fileReadNoPermission, userInfo: [NSUnderlyingErrorKey: POSIXError(.EPERM)]))
        )
    }

    // MARK: kept histories

    @Test func aKeptHistoryThatCantBeReadStays() async throws {
        let kept = folder.appending(path: "kept", directoryHint: .isDirectory)
        let info = KeptHistory.Info(id: "sukrara-ana", name: "Ana")
        let theirs = try await oldReadings()
        KeptHistory.keep(from: folder, files: ReadingsFileStore.files, as: info, in: kept)
        let moved = KeptHistory.folder(info.id, in: kept).appending(path: "readings.csv")
        try lock(moved)
        // followed again: they don't come back now, and nothing says they did
        let store = ReadingsFileStore(directory: folder, clock: clock)
        await #expect(throws: (any Error).self) { try await KeptHistory.restore(info.id, into: store, in: kept) }
        // and left again with *Keep it*: both stay
        try await store.merge([reading(5, 110)])
        KeptHistory.keep(from: folder, files: ReadingsFileStore.files, as: info, in: kept)
        #expect(!FileManager.default.fileExists(atPath: theirs.path))
        for name in try FileManager.default.contentsOfDirectory(atPath: kept.path) {
            try? lock(kept.appending(path: "\(name)/readings.csv"), false)
        }
        #expect(KeptHistory.list(in: kept).count == 2)
        #expect(await KeptHistory.readings("sukrara-ana", in: kept).map(\.mgdl) == [110])
        #expect(await KeptHistory.readings("sukrara-ana-2", in: kept).map(\.mgdl) == [101, 102])
    }

    /// *Keep it* on a disk that refuses: all of it stays where it was, and whoever asked hears it.
    @Test func whatCantBeKeptStaysWhereItIs() async throws {
        let kept = folder.appending(path: "kept", directoryHint: .isDirectory)
        let info = KeptHistory.Info(id: "sukrara-ana", name: "Ana")
        let store = ReadingsFileStore(directory: folder, clock: clock)
        try await store.merge([reading(200 * 1440, 100), reading(30, 101)])
        // the second of its files can't be moved: a folder that may not be written to
        let months = file(ReadingsFileStore.monthsFolder)
        let moves = FileManager.default
        try moves.setAttributes([.posixPermissions: 0o555], ofItemAtPath: months.path)
        #expect(!KeptHistory.keep(from: folder, files: ReadingsFileStore.files, as: info, in: kept))
        try moves.setAttributes([.posixPermissions: 0o755], ofItemAtPath: months.path)
        #expect(try await values(ReadingsFileStore(directory: folder, clock: clock)) == [100, 101])
        #expect(KeptHistory.list(in: kept).isEmpty)
        #expect(KeptHistory.keep(from: folder, files: ReadingsFileStore.files, as: info, in: kept))
        #expect(await KeptHistory.readings(info.id, in: kept).map(\.mgdl) == [100, 101])
    }

    @Test func aLogNobodyCouldReadIsntTakenForEmpty() throws {
        let kept = folder.appending(path: "kept", directoryHint: .isDirectory)
        let info = KeptHistory.Info(id: "libreLinkUp-ana", name: "Ana")
        let state = KeptHistory.folder(info.id, in: kept).appending(path: KeptHistory.stateFile)
        try StoreFiles.write(Data("{}".utf8), to: state)
        try lock(state)
        KeptHistory.left(info, logged: false, in: kept)
        #expect(FileManager.default.fileExists(atPath: state.path))
    }
}
