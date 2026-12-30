// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// iOS ended Sukrara while *Save 4u?* was up, and starts it for just the yes: what is saved goes where that log is, once, and what is said of
/// it is true. Over the real desk, whose files take a moment to be read.
@MainActor @Suite(.serialized) struct SiriStartedTests {
    /// The app from its start on, over what earlier ones left on the disk.
    @MainActor private final class App {
        let desk: SourceDesk
        let logic: LiveLogic
        let model: AppModel
        let quick: QuickLog
        let ios: MadeUpIOS

        /// `isSlow`: it takes a moment until it is known where the glucose comes from.
        init(_ servers: MadeUpServers, isSlow: Bool = false) {
            desk = servers.desk(reads: isSlow ? 0.4 : 0)
            let paths = SukraraPaths(home: servers.home)
            let files = LiveFiles(paths: paths)
            logic = LiveLogic(
                desk: desk, files: files, notifier: Rings(), outside: nil, clock: SystemClock(), wake: HandWake(),
                zone: { .gmt }, cloud: MadeUpCloud(), hold: { _ in {} }, followersWake: { HandWake() },
                pumpRules: SimplePumpRules())
            model = AppModel(logic: logic, phone: UnconnectedPhone()) { .now }
            ios = MadeUpIOS(FakeClock(.now, steady: true))
            quick = QuickLog(
                app: QuickLog.App(logic, model), system: ios, clock: SystemClock(), paths: paths, patience: 120)
        }

        /// The log that this iPhone alone has.
        var ownLog: [String] { logic.history?.files.log.own.entries.values.map(Words.treatment) ?? ["no history"] }
        /// What the source keeps, for the phone or the site it is of.
        var theirLog: [Treatment] { logic.history?.files.log.given ?? [] }
        var note: UNNotificationContent? {
            ios.delivered.first { $0.key.hasPrefix(QuickLog.id) }?.value
        }

        func until(_ what: () -> Bool) async -> Bool {
            for _ in 0..<300 where !what() { try? await Task.sleep(for: .milliseconds(50)) }
            return what()
        }
        func typed(_ text: String, at side: AlertSide) async {
            await quick.take(QuickLog.Answer(action: QuickLog.typedAction, typed: text, side: side, note: nil))
        }
        func answer(_ info: [AnyHashable: Any], _ action: String) async throws {
            await quick.take(try #require(QuickLog.answer(action: action, info: info, typed: nil)))
        }
    }

    private let servers = MadeUpServers()

    /// Ana lets this iPhone add, and her glucose is here.
    private func follows() async throws -> App {
        try await servers.start(.relay)
        try await servers.start(.wearer, ["--relay", "\(servers.port(.relay))", "--ask", "--writes"])
        let invite = try #require(try await servers.set(.wearer, "")["invite"] as? String)
        let app = App(servers)
        await app.logic.begun()
        let found = try await app.logic.lookUp(invite: invite).get()
        try await app.logic.join(found, whose: .theirs, as: "Mum").get()
        #expect(await app.until { if case .requested(.some) = app.model.link.state { true } else { false } })
        try await servers.set(.wearer, "answer=allow")
        #expect(
            await app.until { app.model.link.canWrite && app.model.glucose.history != nil && !app.theirLog.isEmpty })
        return app
    }

    private func reads() async throws -> App {
        try await servers.start(.nightscout)
        let app = App(servers)
        await app.logic.begun()
        let site = "http://127.0.0.1:\(servers.port(.nightscout))"
        #expect(
            await app.desk.signIn(.nightscout(address: site, token: "sukrara-0123456789abcdef")) == .success(.ready))
        try await app.logic.choose(.yours, .nightscout).get()
        #expect(await app.until { app.model.glucose.history != nil && app.theirLog.count == 2 })
        return app
    }

    /// Of the app that asked nothing is left but its files and the question.
    private func asked(_ app: App) async throws -> [AnyHashable: Any] {
        await app.typed("4", at: .high)
        #expect(app.note?.title == "Save 4u rapid insulin?")
        let info = try #require(app.note?.userInfo)
        await app.logic.settled()
        await app.desk.end()
        return info
    }

    @Test func aDoseForSomeoneFollowedGoesToThem() async throws {
        let question = try await asked(follows())
        let app = App(servers, isSlow: true)
        try await app.answer(question, QuickLog.saveAction)
        #expect(app.ownLog == [])
        func sent() -> [Treatment] { app.theirLog.filter { $0.k == .rapid && $0.a == 4 } }
        // what a phone took is told a moment after its answer
        #expect(await app.until { !sent().isEmpty })
        #expect(sent().count == 1)
        #expect(app.note?.title == "Sent: 4u rapid insulin")
        await app.desk.end()
    }

    @Test func aDoseGoesToTheSiteThatIsRead() async throws {
        let question = try await asked(reads())
        let app = App(servers, isSlow: true)
        try await app.answer(question, QuickLog.saveAction)
        #expect(app.ownLog == [])
        #expect(app.note?.title == "Saved: 4u rapid insulin")
        // and the site has it, once
        var there: [Double] = []
        for _ in 0..<100 where there.isEmpty {
            let log = try await servers.set(.nightscout, "")["log"] as? [[String: Any]] ?? []
            there = log.compactMap { $0["insulin"] as? Double }.filter { $0 == 4 }
            try await Task.sleep(for: .milliseconds(100))
        }
        #expect(there == [4])
        await app.desk.end()
    }

    /// Typed, or said to Siri, at such a start: whether one may add there is known before a word is said about it.
    @Test func whoMayAddIsNotToldOtherwise() async throws {
        let before = try await follows()
        await before.logic.settled()
        await before.desk.end()
        let app = App(servers, isSlow: true)
        #expect(await app.quick.refusal() == nil)
        await app.typed("4", at: .high)
        #expect(app.note?.title == "Save 4u rapid insulin?")
        await app.desk.end()
    }
}

/// Sukrara takes longer to begin than iOS waits: over the hub, whose desk is held.
@MainActor struct SiriWaitsTests {
    @MainActor private final class App {
        let world = LiveWorld()
        let ios: MadeUpIOS
        private(set) var model: AppModel
        private(set) var quick: QuickLog
        /// The desk is still at it. Each run of the app has its own: one that iOS ended never comes to its end.
        private final class Hold { var isOn = false }
        private var hold = Hold()
        var isHeld: Bool {
            get { hold.isOn }
            set {
                hold.isOn = newValue
                // only what is held runs out of time, never a step on a busy Mac
                quick.patience = newValue ? 0.2 : 60
            }
        }

        init() {
            ios = MadeUpIOS(world.clock)
            (model, quick) = Self.made(world, ios, hold)
        }

        private static func made(_ world: LiveWorld, _ ios: MadeUpIOS, _ hold: Hold) -> (
            AppModel, QuickLog
        ) {
            let model = AppModel(logic: world.logic, phone: UnconnectedPhone()) { world.clock.now }
            var app = QuickLog.App(world.logic, model)
            let ready = app.ready
            app.ready = {
                while hold.isOn { try? await Task.sleep(for: .milliseconds(10)) }
                await ready()
            }
            return (
                model,
                QuickLog(
                    app: app, system: ios, clock: world.clock, paths: SukraraPaths(home: world.home),
                    languages: { ["en"] }, patience: 60)
            )
        }

        func start() async {
            await world.logic.settled()
            await world.tell(.source(SourceFacts(person: .yours, kind: .sensor, pairing: .paired)))
            await world.tell(.history("me"))
        }
        func endAndMakeAgain() {
            hold.isOn = true
            hold = Hold()
            world.endAndMakeAgain()
            (model, quick) = Self.made(world, ios, hold)
        }

        /// The yeses that wait.
        var waiting: URL {
            SukraraPaths(home: world.home).appSupport.appending(path: "quick-yes.json", directoryHint: .notDirectory)
        }
        var log: [String] { model.treatments.map(Words.treatment) }
        var titles: [String] { ios.delivered.filter { $0.key.hasPrefix(QuickLog.id) }.values.map(\.title).sorted() }
        func answer(_ action: String) async throws {
            let note = try #require(ios.delivered.first { $0.key.hasPrefix(QuickLog.id) })
            // iOS takes it away with the answer
            ios.delivered[note.key] = nil
            await quick.take(try #require(QuickLog.answer(action: action, info: note.value.userInfo, typed: nil)))
        }
        func typed(_ text: String, at side: AlertSide) async {
            await quick.take(QuickLog.Answer(action: QuickLog.typedAction, typed: text, side: side, note: nil))
        }
        func until(_ what: () -> Bool) async -> Bool {
            for _ in 0..<300 where !what() { try? await Task.sleep(for: .milliseconds(20)) }
            return what()
        }
    }

    /// The yes is kept, that is said, and it is saved by itself, once.
    @Test func aYesThatHasToWaitIsKeptAndSavedOnce() async throws {
        let app = App()
        await app.start()
        await app.typed("4", at: .high)
        app.endAndMakeAgain()
        app.isHeld = true
        try await app.answer(QuickLog.saveAction)
        #expect(app.log.isEmpty)
        #expect(app.titles == ["Not saved yet: 4u rapid insulin"])
        app.isHeld = false
        #expect(await app.until { app.titles == ["Saved: 4u rapid insulin"] })
        #expect(app.log == ["4u rapid insulin"])
        // nothing is left to be saved at the next start
        #expect(await app.until { !FileManager.default.fileExists(atPath: app.waiting.path) })
        app.endAndMakeAgain()
        await app.quick.finish()
        await app.start()
        #expect(app.log == ["4u rapid insulin"])
    }

    /// iOS ends Sukrara before it could: the next start does it, whatever started it.
    @Test func theNextStartSavesWhatWaited() async throws {
        let app = App()
        await app.start()
        await app.typed("4", at: .high)
        app.endAndMakeAgain()
        app.isHeld = true
        try await app.answer(QuickLog.saveAction)
        let kept = try Data(contentsOf: app.waiting)
        app.endAndMakeAgain()
        app.isHeld = false
        await app.quick.finish()
        #expect(app.log == ["4u rapid insulin"])
        #expect(app.titles == ["Saved: 4u rapid insulin"])
        // ended right after it was saved, before that was noted: it is still one
        try kept.write(to: app.waiting)
        app.endAndMakeAgain()
        await app.quick.finish()
        #expect(app.log == ["4u rapid insulin"])
    }

    /// iOS ends Sukrara while the *Save* still waits for it to begin, and nothing was said yet: the next start saves it all the same.
    @Test func aYesIsKeptFromThePressOn() async throws {
        let app = App()
        await app.start()
        await app.typed("4", at: .high)
        app.endAndMakeAgain()
        app.isHeld = true
        // it is ended long before
        app.quick.patience = 600
        Task { try await app.answer(QuickLog.saveAction) }
        #expect(await app.until { FileManager.default.fileExists(atPath: app.waiting.path) })
        #expect(app.titles.isEmpty && app.log.isEmpty)
        app.endAndMakeAgain()
        app.isHeld = false
        await app.quick.finish()
        #expect(app.log == ["4u rapid insulin"])
        #expect(app.titles == ["Saved: 4u rapid insulin"])
        #expect(!FileManager.default.fileExists(atPath: app.waiting.path))
    }

    /// What waited can't be saved after all, or a pen's dose came that it could be: only the question is there, and nothing that says it is
    /// saved by itself.
    @Test(arguments: [true, false]) func aQuestionThatIsBackIsThereAlone(_ isPen: Bool) async throws {
        let app = App()
        let world = app.world
        await app.start()
        await app.typed("4", at: .high)
        app.endAndMakeAgain()
        await world.logic.settled()
        app.isHeld = true
        try await app.answer(QuickLog.saveAction)
        #expect(app.titles == ["Not saved yet: 4u rapid insulin"])
        if isPen {
            var entry = world.entry(.rapid, 4, minutesAgo: 5)
            entry.pen = "ABC123"
            entry.pd = [Treatment.PenDose(t: entry.t, a: 4)]
            _ = await world.logic.log([entry])
        } else {
            try world.refuseWrites(in: world.readingsFolder, true)
        }
        defer { if !isPen { try? world.refuseWrites(in: world.readingsFolder, false) } }
        app.isHeld = false
        let question = isPen ? "Save 4u rapid insulin?" : "Not Saved: 4u rapid insulin"
        #expect(await app.until { app.titles == [question] }, "\(app.titles)")
    }

    /// The yeses that wait can't be read for a while (#426): nothing is written over them, what is saved meanwhile is in the log, one that
    /// would have to wait too is said not to be saved, and the first is saved once it can be read.
    @Test func yesesThatCannotBeReadAreStillThereAfterwards() async throws {
        let app = App()
        func lock(_ on: Bool) throws {
            try FileManager.default.setAttributes([.posixPermissions: on ? 0 : 0o644], ofItemAtPath: app.waiting.path)
        }
        await app.start()
        await app.typed("4", at: .high)
        app.endAndMakeAgain()
        app.isHeld = true
        try await app.answer(QuickLog.saveAction)
        let kept = try Data(contentsOf: app.waiting)
        try lock(true)
        app.endAndMakeAgain()
        app.isHeld = false
        app.ios.delivered = [:]
        await app.quick.finish()
        await app.start()
        #expect(app.log.isEmpty)
        await app.typed("15", at: .low)
        #expect(app.log == ["15g carbs"])
        app.ios.delivered = [:]
        await app.typed("3", at: .high)
        app.isHeld = true
        try await app.answer(QuickLog.saveAction)
        #expect(app.titles == ["Not Saved: 3u rapid insulin"])
        try lock(false)
        #expect(try Data(contentsOf: app.waiting) == kept)
        app.endAndMakeAgain()
        app.isHeld = false
        await app.quick.finish()
        #expect(app.log.sorted() == ["15g carbs", "4u rapid insulin"])
        #expect(!FileManager.default.fileExists(atPath: app.waiting.path))
    }

    /// What is typed meanwhile isn't lost without a word, and nothing is said that nobody knows yet.
    @Test func whatIsTypedMeanwhileIsAskedForAgain() async throws {
        let app = App()
        await app.start()
        app.endAndMakeAgain()
        app.isHeld = true
        await app.typed("15", at: .low)
        #expect(app.titles == ["Not Saved"])
        #expect(app.ios.delivered.values.contains { $0.body == QuickWords.stillStarting })
        app.isHeld = false
        await app.typed("15", at: .low)
        #expect(app.log == ["15g carbs"])
    }
}
