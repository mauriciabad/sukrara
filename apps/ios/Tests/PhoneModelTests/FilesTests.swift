// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// The history and the settings as files, through the real hub.
@Suite(.serialized)
struct FilesTests {
    private let world = LiveWorld()
    private let folder = URL.temporaryDirectory.appending(
        path: "files-\(UUID().uuidString)", directoryHint: .isDirectory)

    init() throws { try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true) }

    private var now: Date { world.clock.now }

    private static let format = {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.dateFormat = "yyyy-MM-dd HH:mm"
        return format
    }()
    private static func cell(_ at: Date) -> String { format.string(from: at) }

    /// A row of LibreView's file at `minutesAgo` in this Mac's time zone: `kind` 0 = glucose, 4 = rapid insulin, 5 =
    /// carbs.
    private static func row(_ now: Date, _ minutesAgo: Int, _ kind: Int, _ value: String) -> String {
        let at = cell(now.addingTimeInterval(-Double(minutesAgo) * 60))
        var cells = [String](repeating: "", count: 19)
        (cells[0], cells[1], cells[2], cells[3]) = ("Libre", "a", at, "\(kind)")
        cells[[0: 4, 1: 5, 4: 7, 5: 9][kind]!] = value
        return cells.joined(separator: ",")
    }

    private static let head = [
        "Glucose Data,x", GlucoseCsv.header(.mgdl).prefix(19).joined(separator: ","),
    ]

    private func written(_ lines: [String]) throws -> URL {
        let file = folder.appending(path: "\(UUID().uuidString).csv")
        try Data(lines.map { $0 + "\r\n" }.joined().utf8).write(to: file)
        return file
    }

    /// A reading every 5 minutes from `from` to `to` minutes ago, and what `rows` adds.
    private func libreView(from: Int, to: Int, value: Int = 150, rows: [String] = []) throws -> URL {
        let now = now
        return try written(
            Self.head + stride(from: from, through: to, by: -5).map { Self.row(now, $0, 0, "\(value)") } + rows)
    }

    private func dose(minutesAgo: Int, _ units: String) -> String { Self.row(now, minutesAgo, 4, units) }

    /// The hub of somebody with a sensor of their own, and its files.
    private func start() async throws -> FileDesk {
        await world.start()
        return try #require(world.logic.fileDesk)
    }

    @Test func fillsTheGapsAndIsShown() async throws {
        let desk = try await start()
        await world.reading(100, minutesAgo: 60)
        await world.reading(110, minutesAgo: 0)
        let found = try await desk.read(try libreView(from: 180, to: 5, rows: [dose(minutesAgo: 90, "4.5")])) { _ in }
        // the last 15 minutes are the sensor's, and at 60 its own reading
        #expect(found.about.readings == 33)
        #expect(found.about.alreadyHere == 1)
        #expect(found.about.tooNew == 2)
        #expect(found.about.entries == 1)
        // nothing of it is there before the yes
        #expect(world.seen.values == [100, 110])
        try await desk.add(found).get()
        #expect(world.seen.values.count == 35)
        #expect(world.seen.values.last == 110)
        #expect(world.seen.log.entries.map(\.a) == [4.5])
        #expect(desk.imports.map(\.readings) == [33])
        // the same file again: nothing new
        let again = try await desk.read(try libreView(from: 180, to: 5, rows: [dose(minutesAgo: 90, "4.5")])) { _ in }
        #expect(again.about.isEmpty)
        await desk.drop(again)
        // and all of it goes again
        try await desk.remove(found.about.id).get()
        #expect(world.seen.values == [100, 110])
        #expect(world.seen.log.entries.isEmpty)
    }

    // MARK: alerts

    /// How glucose goes: what is told at each minute, and whether the person has already done something about it.
    enum Course: String, CaseIterable {
        case high, low, steady, silence, muted, treated
    }

    /// What somebody may choose: each of them would change an alert if a rule ever heard of it.
    enum Import: String, CaseIterable {
        /// A low of a minute ago, and all day before.
        case low
        /// Highs, up to a minute ago.
        case high
        /// Insulin and carbs of just now: a rule would quiet the high and the low by them.
        case treated
        /// Times ahead, of years too.
        case future
        case broken
        case endless
        /// All of it from an account and from a pump's report, to this minute, as no reader hands it over.
        case tidepool
        case careLink
    }

    private func read(_ what: Import, _ desk: FileDesk) async throws -> ImportShelf.Waiting {
        switch what {
        case .tidepool: try await desk.read(.madeUp(.tidepool, now: now, mgdl: 390)) { _ in }
        case .careLink: try await desk.read(.madeUp(.careLink, now: now)) { _ in }
        default: try await desk.read(try file(what), progress: { _ in })
        }
    }

    private func file(_ what: Import) throws -> URL {
        let now = now
        switch what {
        case .low: return try libreView(from: 600, to: 1, value: 45, rows: [Self.row(now, 1, 0, "45")])
        case .high: return try libreView(from: 600, to: 0, value: 390)
        case .treated:
            return try libreView(
                from: 60, to: 20,
                rows: [0, 1, 5, 20].flatMap { [Self.row(now, $0, 4, "6"), Self.row(now, $0, 5, "40")] })
        case .future:
            return try written(
                Self.head
                    + [-1, -20, -1440, -3_000_000].flatMap { [Self.row(now, $0, 0, "45"), Self.row(now, $0, 4, "9")] }
                    + [Self.row(now, 30, 0, "50")])
        case .broken:
            let file = try libreView(from: 60, to: 20, value: 40)
            try (Data(contentsOf: file).dropLast(30) + Data([0, 0xFF, 0x22, 0x0A, 0x80, 0x2C])).write(to: file)
            return file
        case .endless:
            let line = Self.row(now, 40, 0, "44")
            return try written(Self.head + [String](repeating: line, count: 4_000))
        case .tidepool, .careLink: throw ImportRefusal.unreadable
        }
    }

    /// What rang and rings, what iOS would ring by itself, and what the pages say of the alerts.
    private struct Told: Equatable {
        var rang: [String]
        var ahead: [RingAhead]
        var alerts: AlertFacts
    }

    /// An hour and a half of alerts, minute by minute, with `files` read, added and taken out again on the way; and the
    /// app ended once with them there.
    private static func play(_ course: Course, _ files: [Import] = []) async throws -> [Told] {
        let test = try FilesTests()
        let world = test.world
        await world.start()
        var told: [Told] = []
        func write() {
            var ahead = world.notifier.ahead
            for i in ahead.indices {
                // drawn anew each time
                if case .alert(var firing, let category) = ahead[i].what {
                    firing.id = ""
                    ahead[i].what = .alert(firing, category: category)
                }
            }
            told.append(Told(rang: world.notifier.lines, ahead: ahead, alerts: world.seen.alerts))
        }
        var kept: [String] = []
        for minute in 0..<90 {
            switch course {
            case .high: await world.reading(260 + minute / 10)
            case .low: await world.reading(max(62, 90 - minute))
            case .steady: await world.reading(120)
            case .silence: if minute < 10 { await world.reading(110) }
            case .muted:
                await world.reading(280)
                if minute == 2 { _ = await world.logic.mute(.high, minutes: 45) }
            case .treated:
                await world.reading(230)
                if minute == 5 {
                    var dose = world.entry(.rapid, 4)
                    // the same dose with and without the import: its id is in what the card says of the mute
                    dose.id = "dose"
                    _ = await world.logic.log([dose])
                }
            }
            if !files.isEmpty {
                let desk = try #require(world.logic.fileDesk)
                if minute == 20 || minute == 60 {
                    for what in files {
                        // whatever the file says of itself, a refusal too
                        guard let found = try? await test.read(what, desk) else {
                            continue
                        }
                        if minute == 20 { #expect(!found.about.isEmpty, "\(what)") }
                        _ = await desk.add(found)
                        kept.append(found.about.id)
                    }
                }
                if minute == 75 { for id in kept { try await desk.remove(id).get() } }
            }
            if minute == 40 {
                world.endAndMakeAgain()
                await world.start()
            }
            write()
            await world.pass(minutes: 1)
            write()
        }
        return told
    }

    /// An import never rings, mutes, puts off or ends an alert, whatever is in the file: all goes as without
    /// it, to the last word of what iOS would ring by itself.
    @Test(arguments: Course.allCases) func neverChangesAnAlert(_ course: Course) async throws {
        let without = try await Self.play(course)
        // two at a time, the smaller first: the other would fill its times. A low and a high never together, they could
        // make up for each other
        for files in [[Import.broken, .low], [.endless, .high], [.future, .treated], [.tidepool], [.careLink]] {
            let with = try await Self.play(course, files)
            let other = zip(without, with).enumerated().first { $0.element.0 != $0.element.1 }
            #expect(without.count == with.count)
            #expect(other == nil, "\(files) at step \(other?.offset ?? 0)")
        }
        // the hours have something to change in them
        #expect(without.last?.rang.isEmpty == (course == .steady))
    }

    /// While a big file is read a low rings at once: the reading waits for no import, and *Stop* ends it.
    @Test func aLowRingsWhileAFileIsRead() async throws {
        let desk = try await start()
        await world.reading(110, minutesAgo: 1)
        world.notifier.clearLines()
        let now = now
        let file = try written(
            Self.head + stride(from: 400_000, to: 300_000, by: -5).map { Self.row(now, $0, 0, "\(90 + $0 % 80)") })
        let run = ImportRun(file, desk)
        run.start()
        for _ in 0..<500 where run.stage == .reading(0) { try await Task.sleep(for: .milliseconds(5)) }
        await world.reading(50)
        #expect(world.notifier.rang == ["very_low"])
        guard case .reading = run.stage else {
            Issue.record("read too fast to show it: \(run.stage)")
            return
        }
        run.stop()
        for _ in 0..<500 where run.stage != .over { try await Task.sleep(for: .milliseconds(10)) }
        #expect(run.stage == .over)
        let left = try? FileManager.default.contentsOfDirectory(atPath: world.imports.path)
        #expect(left?.isEmpty ?? true)
    }

    // MARK: the sheet

    /// The app's pages over the same hub.
    private func pages() async -> AppModel {
        let model = AppModel(
            logic: world.logic, phone: UnconnectedPhone(), clock: { [clock = world.clock] in clock.now })
        await world.logic.settled()
        world.logic.cameToFront()
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me")])
        return model
    }

    private func read(_ run: ImportRun?) async throws {
        for _ in 0..<500 {
            guard case .reading = run?.stage else { return }
            try await Task.sleep(for: .milliseconds(10))
        }
    }

    /// An alert that rings is never covered: a file opened meanwhile waits for a tap, and one that is being looked at
    /// makes room.
    @Test func noSheetOverAnAlert() async throws {
        let model = await pages()
        await world.reading(110)
        model.open(file: try libreView(from: 60, to: 20))
        try await read(model.shownFile)
        guard case .asks = model.shownFile?.stage else {
            Issue.record("\(String(describing: model.shownFile?.stage))")
            return
        }
        await world.pass(minutes: 1)
        await world.reading(50)
        #expect(world.notifier.rang.last == "very_low")
        #expect(model.shownFile == nil)
        #expect(model.fileDesk?.isAside == true)
        // asked for, it shows, though the alert goes on; what was read is still there
        model.fileDesk?.show()
        guard case .asks(let about) = model.shownFile?.stage else {
            Issue.record("\(String(describing: model.shownFile?.stage))")
            return
        }
        // the alert's *Treatment*: the form comes, and the file makes room again
        model.answersAlert = .carbs
        #expect(model.shownFile == nil)
        model.fileDesk?.show()
        await model.shownFile?.add()
        #expect(model.shownFile?.stage == .added(about))
        // nothing is left to ask: another alert closes it for good
        await world.pass(minutes: 1)
        model.answersAlert = .carbs
        #expect(model.fileDesk?.incoming == nil)
        #expect(model.fileDesk?.imports.count == 1)
        // and one opened while it rings waits from the start, until the no
        model.open(file: try libreView(from: 600, to: 500))
        #expect(model.shownFile == nil)
        try await read(model.fileDesk?.incoming)
        model.fileDesk?.close()
        #expect(model.fileDesk?.incoming == nil)
        await model.fileDesk?.look()
        #expect(model.fileDesk?.imports.count == 1)
    }

    enum Tap: CaseIterable { case treatment, forget, sharing, invite }

    /// Outside the app something else is tapped while a file is looked at: its page or question comes, which no sheet may
    /// cover, and the file waits.
    @Test(arguments: Tap.allCases) func whatIsTappedOutsideComesFirst(_ tap: Tap) async throws {
        let model = await pages()
        await world.reading(110)
        model.open(file: try libreView(from: 60, to: 20))
        try await read(model.shownFile)
        #expect(model.shownFile != nil)
        switch tap {
        case .treatment: model.answersAlert = .carbs
        case .forget: model.asksToForgetSensor = true
        case .sharing: model.opensSharing = true
        case .invite: model.open(try #require(URL(string: "https://sukrara.mauri.app/join#abc")))
        }
        #expect(model.shownFile == nil && model.fileDesk?.isAside == true)
        // answered: that alone doesn't bring it back, nor send it away
        model.answersAlert = nil
        (model.asksToForgetSensor, model.opensSharing) = (false, false)
        await model.forgetInvite()
        #expect(model.shownFile == nil)
        model.fileDesk?.show()
        guard case .asks = model.shownFile?.stage else {
            Issue.record("\(String(describing: model.shownFile?.stage))")
            return
        }
    }

    /// The app was ended while an alert rang, and a file starts it again: the alert shows first.
    @Test func aFileStartsTheAppWhileAnAlertRings() async throws {
        _ = try await start()
        await world.reading(50)
        world.endAndMakeAgain()
        let model = AppModel(
            logic: world.logic, phone: UnconnectedPhone(), clock: { [clock = world.clock] in clock.now })
        model.open(file: try libreView(from: 60, to: 20))
        // whether one rings isn't known yet
        #expect(model.shownFile == nil)
        await world.logic.settled()
        #expect(model.isReady)
        #expect(model.alerts.active.map(\.kind) == [.veryLow])
        #expect(model.shownFile == nil)
        #expect(model.fileDesk?.isAside == true)
        try await read(model.fileDesk?.incoming)
        guard case .asks(let about) = model.fileDesk?.incoming?.stage else {
            Issue.record("\(String(describing: model.fileDesk?.incoming?.stage))")
            return
        }
        #expect(about.readings == 9)
    }

    /// Before the first setup nobody knows whose glucose it is: it says so. Settings are taken.
    @Test func openedBeforeTheFirstSetup() async throws {
        let model = AppModel(
            logic: world.logic, phone: UnconnectedPhone(), clock: { [clock = world.clock] in clock.now })
        model.open(file: try libreView(from: 60, to: 20))
        await world.logic.settled()
        await world.tell([.source(SourceFacts()), .history(nil)])
        try await read(model.shownFile)
        #expect(model.shownFile?.stage == .refused(.noSource))
        var new = OwnSettings()
        new.look.unit = .mmol
        let file = folder.appending(path: "settings.json")
        try SettingsFile.write(new, app: "x").write(to: file)
        model.open(file: file)
        try await read(model.shownFile)
        await model.shownFile?.takeSettings()
        #expect(model.look.unit == .mmol)
    }

    /// Tapped twice: added once, and what *Undo* brings back are the settings from before, not the file's.
    @Test func twoTaps() async throws {
        let desk = try await start()
        await world.reading(100)
        let run = ImportRun(try libreView(from: 120, to: 20), desk)
        run.start()
        try await read(run)
        async let first: Void = run.add()
        async let second: Void = run.add()
        _ = await (first, second)
        #expect(!run.isNotStored)
        #expect(desk.imports.count == 1)

        let old = desk.settings
        var new = old
        new.look.unit = .mmol
        let file = folder.appending(path: "settings.json")
        try SettingsFile.write(new, app: "x").write(to: file)
        let settings = ImportRun(file, desk)
        settings.start()
        try await read(settings)
        async let one: Void = settings.takeSettings()
        async let two: Void = settings.takeSettings()
        _ = await (one, two)
        #expect(desk.settings == new)
        await settings.undo()
        #expect(desk.settings == old)
    }

    // MARK: what stays

    @Test func staysAfterARestartAndWhatIsChangedToo() async throws {
        let desk = try await start()
        await world.reading(100)
        let found = try await desk.read(try libreView(from: 120, to: 20, rows: [dose(minutesAgo: 30, "6")])) { _ in }
        try await desk.add(found).get()
        var entry = try #require(world.seen.log.entries.first)
        entry.del = true
        entry.u = Int64(now.timeIntervalSince1970 * 1000) + 5
        try await world.logic.log([entry]).get()
        // read, and never said yes to
        _ = try await desk.read(try libreView(from: 600, to: 500)) { _ in }
        world.endAndMakeAgain()
        await world.start()
        await world.logic.importsShown()
        #expect(world.seen.values.count == 22)
        #expect(world.seen.log.entries.count == 1)
        #expect(world.seen.log.entries.first?.del == true)
        let anew = try #require(world.logic.fileDesk)
        await anew.look()
        #expect(anew.imports.count == 1)
        #expect(try FileManager.default.contentsOfDirectory(atPath: world.imports.path).count == 1)
        // deleted stays deleted
        let again = try await anew.read(try libreView(from: 120, to: 20, rows: [dose(minutesAgo: 30, "6")])) { _ in }
        #expect(again.about.isEmpty)
        // taken back after the app was ended
        try await anew.remove(found.about.id).get()
        #expect(world.seen.values == [100])
        #expect(anew.imports.isEmpty)
    }

    /// A copy of what was imported comes from elsewhere later: it is there once.
    @Test func neverTwice() async throws {
        let desk = try await start()
        await world.reading(100)
        try await desk.add(
            try await desk.read(try libreView(from: 120, to: 20, rows: [dose(minutesAgo: 30, "6")])) { _ in }
        )
        .get()
        await world.reading(149, minutesAgo: 60)
        try await world.logic.log([world.entry(.rapid, 6, minutesAgo: 30.5)]).get()
        await world.logic.importsShown()
        #expect(world.seen.log.entries.count == 1)
        #expect(world.seen.values.count == 22)
        let made = try await desk.export(.d7) { _ in }
        #expect(made.readings == 22)
        #expect(made.treatments == 1)
    }

    /// No room on the disk: nothing is there, it still asks, and with room it is added.
    @Test func aFullDisk() async throws {
        let desk = try await start()
        await world.reading(100)
        let run = ImportRun(try libreView(from: 120, to: 20), desk)
        run.start()
        for _ in 0..<500 { if case .reading = run.stage { try await Task.sleep(for: .milliseconds(10)) } }
        guard case .asks(let about) = run.stage else {
            Issue.record("\(run.stage)")
            return
        }
        try world.refuseWrites(in: world.imports, true)
        await run.add()
        #expect(run.isNotStored)
        #expect(run.stage == .asks(about))
        #expect(world.seen.values == [100])
        try world.refuseWrites(in: world.imports, false)
        await run.add()
        #expect(run.stage == .added(about))
        #expect(world.seen.values.count == 22)
    }

    /// The file started the app: it is read once the app knows whose glucose is here.
    @Test func aFileStartsTheApp() async throws {
        _ = try await start()
        await world.reading(100)
        world.endAndMakeAgain()
        world.logic.start { [seen = world.seen] in seen.take($0) }
        let desk = try #require(world.logic.fileDesk)
        #expect(try await desk.read(try libreView(from: 60, to: 20)) { _ in }.about.readings == 9)
    }

    @Test func onlyOnesOwn() async throws {
        await world.start(nil, nil)
        let desk = try #require(world.logic.fileDesk)
        #expect(desk.refusal == .noSource)
        await world.tell([.source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("ana")])
        #expect(desk.refusal == .theirs)
        let file = try libreView(from: 60, to: 20)
        await #expect(throws: ImportRefusal.theirs) { _ = try await desk.read(file) { _ in } }
    }

    /// What was imported is the person's own: it doesn't show while somebody else is followed, and is there again
    /// after.
    @Test func neverAmongSomeoneElses() async throws {
        let desk = try await start()
        await world.reading(100)
        try await desk.add(
            try await desk.read(try libreView(from: 120, to: 20, rows: [dose(minutesAgo: 30, "6")])) { _ in }
        )
        .get()
        await world.tell([.source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("ana")])
        await world.reading(180)
        #expect(world.seen.values == [180])
        #expect(world.seen.log.entries.isEmpty)
        #expect(try await desk.export(.all) { _ in }.readings == 1)
        await world.tell([
            .source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)), .history("me"),
        ])
        await world.logic.importsShown()
        #expect(world.seen.values.count == 22)
        #expect(world.seen.log.entries.count == 1)
    }

    /// The same account, and now it is said to be somebody else's: what was imported isn't theirs.
    @Test func goneOnceItIsSomeoneElses() async throws {
        await world.start(SourceFacts(person: .yours, kind: .libreLinkUp), "account")
        let desk = try #require(world.logic.fileDesk)
        await world.reading(100)
        try await desk.add(
            try await desk.read(try libreView(from: 120, to: 20, rows: [dose(minutesAgo: 30, "6")])) { _ in }
        )
        .get()
        #expect(world.seen.values.count == 22)
        await world.tell([.source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("account")])
        #expect(world.seen.values == [100] && world.seen.log.entries.isEmpty)
        await world.tell([.source(SourceFacts(person: .yours, kind: .libreLinkUp)), .history("account")])
        await world.logic.importsShown()
        #expect(world.seen.values.count == 22 && world.seen.log.entries.count == 1)
    }

    /// The same with the days further back that somebody had looked at in the graph: gone with the others, and there again.
    @Test func theirGraphHasNoneOfItEither() async throws {
        let mine = SourceFacts(person: .yours, kind: .libreLinkUp)
        let model = AppModel(
            logic: world.logic, phone: UnconnectedPhone(), clock: { [clock = world.clock] in clock.now })
        await world.logic.settled()
        await world.tell([.source(mine), .history("account")])
        await world.reading(100)
        let desk = try #require(model.fileDesk)
        let day = 1440
        try await desk.add(try await desk.read(try libreView(from: 60 * day, to: 60 * day - 100)) { _ in }).get()
        let now = world.clock.now.timeIntervalSince1970
        func first() async throws -> TimeInterval {
            // asked of the store beside everything else
            try await Task.sleep(for: .milliseconds(300))
            return (now - model.graph.first(now: now)) / 86_400
        }
        #expect(try await first() > 59)
        let reach = GraphReach(first: model.graph.first(now: now), now: now, usual: 3 * 3600, left: 0, width: 300)
        model.graph.show(now - 59.9 * 86_400, reach)
        for _ in 0..<200 where model.graph.older.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        #expect(!model.graph.older.isEmpty)

        await world.tell([
            .source(SourceFacts(person: .theirs, kind: .libreLinkUp)), .history("account"),
        ])
        #expect(try await first() < 1)
        #expect(model.graph.older.isEmpty)
        await world.tell([.source(mine), .history("account")])
        #expect(try await first() > 59)
    }

    /// Nothing of a file goes to a follower, neither readings nor treatments: not when it is added, not when an entry of it
    /// is changed, not when the app starts again. The format can't say that they are from a file (contracts/alerts/SPEC.md).
    @Test func followersGetNothingOfIt() async throws {
        let engines = HandEngines()
        let world = LiveWorld(shares: engines.shares)
        await world.start()
        engines.isFollowed()
        await world.reading(100, minutesAgo: 5)
        let desk = try #require(world.logic.fileDesk)
        engines.engine.clearLines()
        let file = try libreView(from: 180, to: 20, rows: [dose(minutesAgo: 90, "4.5")])
        try await desk.add(try await desk.read(file) { _ in }).get()
        var entry = try #require(world.seen.log.entries.first)
        (entry.a, entry.u) = (5, entry.u + 5_000)
        try await world.logic.log([entry]).get()
        #expect(world.seen.log.entries.map(\.a) == [5])
        await world.reading(110)
        func sent() -> [String] {
            engines.engine.lines.filter { line in ["new", "all", "entry", "gone"].contains { line.hasPrefix($0) } }
        }
        #expect(sent() == ["new me [110]"])
        #expect(await engines.engine.log.changed(in: "me", since: .distantPast).isEmpty)
        #expect(await engines.engine.log.find(entry.id, in: "me") == nil)
        world.endAndMakeAgain()
        await world.start()
        await world.logic.importsShown()
        #expect(world.seen.values.count == 35 && world.seen.log.entries.count == 1)
        #expect(sent() == ["all me [100, 110]"])
        #expect(await engines.engine.log.changed(in: "me", since: .distantPast).isEmpty)
        // this iPhone's clock is set back: the whole day goes out again, without them
        engines.engine.clearLines()
        world.clock.set(forward: -30 * 60)
        await world.reading(120)
        #expect(world.seen.values.contains(150))
        #expect(sent().first == "all me []" && sent().last == "new me [120]")
    }

    @Test func whatIsNoGlucoseFile() async throws {
        let desk = try await start()
        let file = folder.appending(path: "other.csv")
        try Data("name,amount\nrent,800\n".utf8).write(to: file)
        await #expect(throws: ImportRefusal.notGlucoseData) { _ = try await desk.read(file) { _ in } }
        let run = ImportRun(file, desk)
        run.start()
        for _ in 0..<200 where run.stage == .reading(0) { try await Task.sleep(for: .milliseconds(10)) }
        #expect(run.stage == .refused(.notGlucoseData))
    }

    /// A file nobody has is refused before it is read, and a word of it never fills the page.
    @Test func whatNobodyHas() async throws {
        let desk = try await start()
        let big = folder.appending(path: "big.csv")
        try Data(Self.head.joined(separator: "\r\n").utf8).write(to: big)
        let handle = try FileHandle(forWritingTo: big)
        // a hole: it takes no room on the disk
        try handle.truncate(atOffset: 400_000_001)
        try handle.close()
        await #expect(throws: ImportRefusal.tooMuch) { _ = try await desk.read(big) { _ in } }
        let long = String(repeating: "year ", count: 100_000)
        let file = try written(Self.head + ["Libre,a,\(long),0,110" + String(repeating: ",", count: 14)])
        await #expect(throws: ImportRefusal.unknownDates(String(long.prefix(40)))) {
            _ = try await desk.read(file) { _ in }
        }
    }

    /// What iOS copied into the app for this one file goes; a file of anywhere else stays.
    @Test func noCopyStays() throws {
        let fm = FileManager.default
        func file(_ path: String) throws -> URL {
            let url = folder.appending(path: path)
            try fm.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try Data("x".utf8).write(to: url)
            return url
        }
        for (path, goes) in [
            ("Documents/Inbox/a.csv", true), ("tmp/app.mauri.sukrara-Inbox/a.csv", true), ("Documents/a.csv", false),
            ("tmp/a.csv", false), ("tmp/example/a.csv", false), ("Elsewhere/Inbox/a.csv", false),
        ] {
            let url = try file(path)
            PickedFile.forget(
                url, documents: folder.appending(path: "Documents"), temporary: folder.appending(path: "tmp"))
            #expect(fm.fileExists(atPath: url.path) != goes, "\(path)")
        }
    }

    // MARK: where it is seen

    /// Years that an import brings are in the graph at once, and what is taken out again is gone from it: the app isn't
    /// started again for days on an iPhone that reads a sensor.
    @Test func yearsBackWithoutARestart() async throws {
        let model = await pages()
        await world.reading(110)
        let (desk, graph) = (try #require(model.fileDesk), model.graph)
        let now = now.timeIntervalSince1970
        func daysBack() async -> Int {
            await GraphLookTests.settle()
            return Int(((now - graph.first(now: now)) / 86_400).rounded())
        }
        #expect(await daysBack() == 0)
        let file = try libreView(from: 60 * 1440, to: 50 * 1440, rows: [dose(minutesAgo: 90, "4")])
        let found = try await desk.read(file) { _ in }
        try await desk.add(found).get()
        #expect(await daysBack() == 60)
        // somebody looks there
        let reach = GraphLookTests.reach(graph, now: now)
        graph.scrolled(to: reach.offset(ChartScroll(end: now - 55 * 86_400)), reach)
        for _ in 0..<200 where graph.older.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        #expect(graph.older.count > 1_000)
        // a dose of the file is changed: the window stays where it is
        let entry = try #require(model.treatments.first)
        #expect(await model.edit(entry, to: entry) == nil)
        #expect(graph.isAway && !graph.older.isEmpty)
        try await desk.remove(found.about.id).get()
        #expect(await daysBack() == 0)
        #expect(graph.older.isEmpty && !graph.isAway)
    }

    /// The widgets get 30 MB to read their file in: ten years of treatments stay out of it, and today's are in it.
    @Test func theWidgetsFileStaysSmall() async throws {
        let shown = ShownOutside()
        let world = LiveWorld(outside: shown)
        await world.start()
        let desk = try #require(world.logic.fileDesk)
        let old = stride(from: 3_600 * 1440, to: 40 * 1440, by: -170).map { dose(minutesAgo: $0, "4.5") }
        #expect(old.count > 30_000)
        let file = try libreView(from: 60, to: 30, rows: old + [dose(minutesAgo: 90, "3")])
        try await desk.add(try await desk.read(file) { _ in }).get()
        await world.reading(110)
        let card = try #require(shown.last?.card)
        #expect(card.marks.count > 30_000)
        let light = WidgetSnapshot(
            writtenAt: card.now, data: card, config: GraphConfig(), unit: .mgdl
        ).light()
        #expect(try light.encoded().count < 200_000)
        #expect(light.data.marks.map(\.a) == [3])
    }

    /// Everything goes out, the imported too, in the bytes the other apps write; and comes back as nothing new.
    @Test func exportsAll() async throws {
        let desk = try await start()
        await world.reading(100, minutesAgo: 6)
        try await desk.add(
            try await desk.read(try libreView(from: 90 * 1440, to: 89 * 1440, rows: [dose(minutesAgo: 90, "4")])) { _ in
            }
        ).get()
        let made = try await desk.export(.all) { _ in }
        #expect(made.readings == 290)
        #expect(made.treatments == 1)
        let text = try String(contentsOf: made.file, encoding: .utf8)
        #expect(text.components(separatedBy: "\r\n").count == 291 + 3)
        #expect(made.file.lastPathComponent.hasPrefix("sukrara-glucose-"))
        #expect(try await desk.read(made.file) { _ in }.about.isEmpty)
        let report = try #require(await desk.report(days: 90))
        #expect(!report.empty)
    }

    // MARK: the settings

    /// Every setting this iPhone keeps is in the file, or the contract says why not; and Android's own file comes in.
    @Test func settings() throws {
        let contract = try #require(
            try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("settings/settings-file.json")))
                as? [String: Any])
        let kept = Set(try #require(contract["kept"] as? [String]))
        let schema = try #require(
            try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("settings/settings.json")))
                as? [String: Any])
        for row in try #require(schema["settings"] as? [[String: Any]]) {
            guard let id = row["id"] as? String, row["iphone"] is [String: Any], row["type"] as? String != "secret",
                row["type"] as? String != "state", row["android"] is [String: Any],
                // the alerts' are one setting of the file
                (row["iphone"] as? [String: Any])?["store"] as? String != "alerts"
            else { continue }
            #expect(SettingsFile.ids.contains(id) != kept.contains(id), "\(id)")
        }

        // what an iPhone writes is the contract's, read by Android's test too
        let iphone = try #require(contract["iphone"] as? [String: Any])
        let mine = try SettingsFile.read(JSONSerialization.data(withJSONObject: iphone), over: OwnSettings())
        #expect(mine.count == 72)
        #expect(mine.unused == 0)
        let written = try JSONSerialization.jsonObject(with: SettingsFile.write(mine.settings, app: "0.1.0"))
        #expect(written as? NSDictionary == iphone as NSDictionary)

        let android = try JSONSerialization.data(withJSONObject: try #require(contract["android"]))
        let found = try SettingsFile.read(android, over: OwnSettings())
        #expect(found.count == 72)
        #expect(found.stays == ["update.automaticChecks"] && found.unused == 1)
        #expect(found.settings.pump.sets.map(\.id) == ["minimed-mio-advance"] && !found.settings.pump.reminders.daily)
        #expect(found.settings.pens.offer == 12 && found.settings.libreViewEvery == 15)
        #expect(found.settings.look.unit == .mmol)
        #expect(found.settings.look.config.bands.low == 75)
        #expect(found.settings.look.config.hours == 6)
        #expect(found.settings.look.config.metricsShown == 2)
        #expect(!found.settings.look.config.side)
        #expect(
            found.settings.look.config.trend == .smooth && found.settings.look.config.arrows == .stacked)
        #expect(found.settings.look.config.lastShown.rapid == 3.5 * 3600)
        #expect(
            found.settings.look.place
                == PlaceOverrides(hours: 3, slots: 1, sensor: false, set: true, battery: false))
        #expect(
            found.settings.look.config.pump.shape == .cookie && found.settings.look.config.pump.scale.tipExtra == 0.25)
        #expect(found.settings.look.config.pump.modeNames == [.less: "Gym"] && !found.settings.look.config.setTime)
        #expect(found.settings.alerts[.low].threshold == 80)
        #expect(!found.settings.alerts[.high].on)
        #expect(
            found.settings.sensorEnd.reminders == [.init(days: 2, minute: 600), .init(days: 0, minute: 0, hours: 6)])
        #expect(!found.settings.sensorEnd.evening)

        // written here and read again it is the same, and has the same places
        let ours = try SettingsFile.write(found.settings, app: "0.1.0")
        #expect(try SettingsFile.read(ours, over: OwnSettings()).settings == found.settings)
        let places = { (data: Data) throws -> Set<String> in
            let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
            let stores = try #require(root["settings"] as? [String: [String: Any]])
            return Set(stores.flatMap { store, values in values.keys.map { "\(store):\($0)" } })
        }
        #expect(try places(ours).isSubset(of: places(android)))
        #expect(throws: ImportRefusal.notSettings) {
            _ = try SettingsFile.read(Data("{\"a\":1}".utf8), over: OwnSettings())
        }
    }

    @Test func takesSettingsAndTheOldOnesBack() async throws {
        let desk = try await start()
        var new = desk.settings
        new.look.unit = .mmol
        new.alerts[.low].threshold = 80
        let file = folder.appending(path: "settings.json")
        try SettingsFile.write(new, app: "x").write(to: file)
        let old = desk.settings
        let run = ImportRun(file, desk)
        run.start()
        for _ in 0..<200 where run.stage == .reading(0) { try await Task.sleep(for: .milliseconds(10)) }
        await run.takeSettings()
        #expect(desk.settings == new)
        await run.undo()
        #expect(desk.settings == old)
        #expect(desk.before == nil)
        #expect(run.stage == .over)
    }

    /// The old ones come back after the app was ended too, and whose settings a follower alerts by is no file's to say.
    @Test func theOldSettingsBackAfterARestart() async throws {
        let desk = try await start()
        let old = desk.settings
        var new = old
        new.alerts[.high].on = false
        new.alerts.source = .own
        new.alerts.rings = [.pump]
        let file = folder.appending(path: "settings.json")
        try SettingsFile.write(new, app: "x").write(to: file)
        let found = try await desk.readSettings(file)
        #expect(found.settings.alerts.source == old.alerts.source)
        #expect(found.settings.alerts.rings == old.alerts.rings)
        try await desk.take(found).get()
        world.endAndMakeAgain()
        await world.start()
        let anew = try #require(world.logic.fileDesk)
        await anew.look()
        #expect(!anew.settings.alerts[.high].on)
        #expect(anew.before?.settings == old)
        try await anew.putBack().get()
        #expect(anew.settings == old)
        await anew.look()
        #expect(anew.before == nil)
    }

    /// What is kept of an old CareLink account is deleted while CareLink's 90 days are busy: that waits, and every reading is heard meanwhile.
    @Test(.timeLimit(.minutes(1))) func aLowRingsWhileWhatCameByItselfIsDeleted() async throws {
        let desk = try await start()
        await world.reading(120)
        let engine = BusyDays()
        desk.engine = engine
        let lender = Lender(folder)
        desk.fill(from: lender, file: folder.appending(path: "days.json"))
        let old = Reading(t: now.addingTimeInterval(-86_400 * 40), mgdl: 150)
        _ = await world.logic.changeImports {
            _ = await $0.fill("old", [old]); return .success(())
        }
        await desk.look()
        #expect(desk.imports.map(\.byItself) == ["old"])
        world.clock.advance(by: 60)
        world.desk.tell(.forgotten("old"))
        world.desk.tell(.answered(now))
        world.desk.tell(.readings([Reading(t: now, mgdl: 50)]))
        for _ in 0..<500 where world.notifier.rang.isEmpty || engine.goes == nil {
            try await Task.sleep(for: .milliseconds(10))
        }
        #expect(world.notifier.rang == ["very_low"] && desk.imports.count == 1)
        try #require(engine.goes).resume()
        for _ in 0..<500 where !desk.imports.isEmpty { try await Task.sleep(for: .milliseconds(10)) }
        #expect(desk.imports.isEmpty)
    }
}

/// CareLink's 90 days in the middle of something: a deletion waits for them until `goes`.
private final class BusyDays: HistoryEngine, CareLinkDays {
    private(set) var goes: CheckedContinuation<Void, Never>?

    func isCareLink(_ head: String) -> Bool { false }
    func careLink(_ text: String) -> Fetching { Fetching(source: .careLink) { _, _ in FetchEnd() } }
    func tidepool() -> Fetching? { nil }
    func tandem(isUnitedStates: Bool) -> TandemDoor? { nil }
    func careLinkDays(_ place: FillPlace, state: @escaping @Sendable (FillState) -> Void) -> any CareLinkDays { self }

    func heard(_ account: String) {}
    func bringBack(_ account: String) {}
    func stop() {}
    func removed() async { await withCheckedContinuation { goes = $0 } }
    func network(isOnline: Bool) {}
}

private final class Lender: LendsCareLink {
    let careLinkReports: CareLinkSource
    var onCareLink: ((CareLinkSnapshot) -> Void)?

    init(_ folder: URL) {
        careLinkReports = CareLinkSource(
            http: FakeCareLinkHTTP { _ in nil },
            directory: folder.appending(path: "reads"), kept: folder.appending(path: "kept"),
            secrets: InMemorySecretStore())
    }
}
