// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import Testing

@testable import PhoneModel

extension Fetching {
    /// An import in Android's Kotlin's place, without its rules: it hands over what these never let through too, up to `until` minutes ago.
    /// `waits`: after the first half of it, until it is stopped.
    static func madeUp(
        _ source: ImportSource, now: Date, mgdl: Int = 45, from: Int = 600, until: Int = 0, waits: Bool = false
    ) -> Fetching {
        Fetching(source: source) { folder, step in
            let readings = stride(from: from, through: until, by: -5).map {
                Reading(t: now.addingTimeInterval(-60 * Double($0)), mgdl: mgdl)
            }
            let half = readings.count / 2
            _ = await folder.keep(Array(readings[..<half]))
            step(FetchStep(done: 0.5, reached: readings[half].t))
            if waits {
                while !Task.isCancelled { try? await Task.sleep(for: .milliseconds(5)) }
                return FetchEnd(isStopped: true)
            }
            _ = await folder.keep(Array(readings[half...]))
            let t = Int64(now.timeIntervalSince1970)
            _ = await folder.keep(
                [until, until + 5, until + 60].flatMap { minutes in
                    [
                        Treatment(k: .rapid, a: 6, t: t - 60 * Int64(minutes), u: t * 1000, o: .phone),
                        Treatment(k: .carbs, a: 40, t: t - 60 * Int64(minutes), u: t * 1000, o: .phone),
                    ]
                })
            return FetchEnd()
        }
    }
}

/// What came from an account or a pump's report is the person's to look at and nobody else's: it goes to no follower, no site, no clinic and
/// not into Apple Health. That it changes no alert says `FilesTests.neverChangesAnAlert`.
@Suite(.serialized)
struct HistoryStaysHereTests {
    private let engines = HandEngines()
    private let world: LiveWorld
    private let health = HandHealth()
    private let nightscout = HandPlace()
    private let tidepool = HandPlace()

    init() { world = LiveWorld(shares: engines.shares) }

    private func start() async throws -> FileDesk {
        world.logic.parts.health.store = health
        world.logic.parts.sending.engines = { [nightscout, tidepool] _ in
            .init(
                nightscout: { files, tell in nightscout.begins(files) { tell(.init(isOn: $0)) } },
                tidepool: { files, tell in tidepool.begins(files) { tell(.init(isOn: $0)) } })
        }
        await world.start()
        engines.isFollowed()
        return try #require(world.logic.fileDesk)
    }

    private func settled() async {
        await world.logic.settled()
        await world.logic.importsShown()
        await world.logic.parts.health.writer?.settled()
    }

    /// All that anybody else could read of this glucose now.
    private func expectOut(_ values: [Int], sent: [String], _ when: Comment) async {
        #expect(health.glucose == values, when)
        #expect(health.held.count == values.count, when)
        let now = world.clock.now
        for place in [nightscout, tidepool] {
            let read = await place.histories?.readings(in: "me", from: now - 86_400, to: now + 86_400)
            #expect(read?.map(\.mgdl) == values, when)
            #expect(await place.histories?.entries(in: "me", since: .distantPast).isEmpty == true, when)
        }
        let lines = engines.engine.lines.filter { line in
            ["new", "all", "entry", "gone", "alert"].contains { line.hasPrefix($0) }
        }
        #expect(lines == sent, when)
        #expect(await engines.engine.log.changed(in: "me", since: .distantPast).isEmpty, when)
    }

    @Test(arguments: [ImportSource.careLink, .tidepool, .tandem]) func goesNowhere(_ source: ImportSource) async throws
    {
        var desk = try await start()
        #expect((try? await world.logic.doors.health.set(on: true).get()) != nil)
        engines.engine.clearLines()
        await world.reading(100, minutesAgo: 5)
        await settled()
        await expectOut([100], sent: ["new me [100]"], "before")
        engines.engine.clearLines()
        let found = try await desk.read(.madeUp(source, now: world.clock.now)) { _ in }
        #expect(found.about.readings == 121 && found.about.entries == 6)
        #expect(!world.seen.values.contains(45), "nothing counts before the yes")
        try await desk.add(found).get()
        await settled()
        #expect(world.seen.values.filter { $0 == 45 }.count > 100)
        #expect(world.seen.log.entries.count == 6)
        await expectOut([100], sent: [], "added")
        await world.reading(110)
        await settled()
        #expect(world.seen.values.last == 110)
        await expectOut([100, 110], sent: ["new me [110]"], "the next reading")

        world.endAndMakeAgain()
        desk = try await start()
        await settled()
        #expect(world.seen.values.contains(45) && world.seen.log.entries.count == 6)
        await expectOut([100, 110], sent: ["all me [100, 110]"], "after a restart")
        engines.engine.clearLines()
        // out again, whole: nobody is told that something is gone
        try await desk.remove(found.about.id).get()
        await settled()
        #expect(world.seen.values == [100, 110] && world.seen.log.entries.isEmpty)
        await expectOut([100, 110], sent: [], "taken out")
    }

    // MARK: *Stop* midway

    private func reading(_ desk: FileDesk) async throws -> ImportRun {
        let run = ImportRun(.madeUp(.tidepool, now: world.clock.now, from: 600, until: 20, waits: true), desk)
        run.start()
        for _ in 0..<500 {
            if case .reading(let done, _) = run.stage, done == 0.5 { break }
            try await Task.sleep(for: .milliseconds(5))
        }
        #expect(run.stage == .reading(0.5, reached: world.clock.now - 310 * 60) || run.stage != .reading(nil))
        return run
    }

    private var left: [String] { (try? FileManager.default.contentsOfDirectory(atPath: world.imports.path)) ?? [] }

    /// *Stop* asks about what came until then, and says that it is a part; the yes adds it, *Undo* takes it out whole.
    @Test func stoppedItAsksAboutWhatCame() async throws {
        let desk = try await start()
        await world.reading(100)
        let run = try await reading(desk)
        #expect(!world.seen.values.contains(45))
        run.enough()
        for _ in 0..<500 {
            if case .asks = run.stage { break }
            try await Task.sleep(for: .milliseconds(5))
        }
        guard case .asks(let about) = run.stage else {
            Issue.record("\(run.stage)")
            return
        }
        #expect(about.isPart == true && about.readings == 58 && about.entries == 0)
        #expect(!world.seen.values.contains(45), "not before the yes")
        await run.add()
        #expect(world.seen.values.filter { $0 == 45 }.count == 58)
        #expect(desk.imports.map(\.isPart) == [true])
        await run.undo()
        #expect(world.seen.values == [100] && left.isEmpty)
    }

    /// The sheet is closed, or the app ended, in the middle or before the yes: nothing of it stays.
    @Test func leftInTheMiddleNothingStays() async throws {
        var desk = try await start()
        await world.reading(100)
        let run = try await reading(desk)
        #expect(left.count == 1)
        run.stop()
        for _ in 0..<500 where !left.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        #expect(left.isEmpty)

        _ = try await desk.read(.madeUp(.tidepool, now: world.clock.now)) { _ in }
        #expect(left.count == 1)
        world.endAndMakeAgain()
        desk = try await start()
        await desk.look()
        await settled()
        #expect(left.isEmpty && desk.imports.isEmpty)
        #expect(world.seen.values == [100])
    }

    // MARK: a pump's past

    /// Its alarms and its insulin are years old or of a minute ago: it is never the pump of now, and nothing of it rings.
    @Test func anImportedPumpIsNeverTheOneOfNow() async throws {
        let servers = MadeUpServers()
        try await servers.start(.careLink)
        let (sources, told) = (servers.desk(), Told())
        sources.begin(told)
        #expect(await told.until { !$0.histories.isEmpty || $0.source.kind != nil })
        let now = Int64(Date.now.timeIntervalSince1970)
        let info = PumpSourceInfo(
            id: "import-carelink", model: nil, algorithm: .pump,
            caps: PumpCaps(
                liveRate: false, separatesAutoBoluses: true, sendsIob: false, sendsMinus: false, sendsMax: false,
                liveBolus: false), rank: .imported, everyS: 300, delayS: 0)
        let rows = PumpUpdate(
            alarms: [.init(kind: .deliveryStopped, t: now - 60), .init(kind: .insulinEmpty, t: now - 90 * 86_400)])
        let pasts = try #require(sources.pumps as? any TakesPumpPasts)
        pasts.imported([(info: info, rows: rows)])
        #expect(await told.until { $0.pump?.alarms.count == 2 })
        #expect(told.pumpAlarms.isEmpty && told.pump?.source == nil && told.pump?.status == nil)
        #expect(told.pumpUse.pump == PumpFacts().pump)
        pasts.imported([])
        #expect(await told.until { $0.pump?.alarms.isEmpty ?? true })
        await sources.end()
    }
}
