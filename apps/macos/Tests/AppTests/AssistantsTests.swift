// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp
@testable import SukraraCore

/// Settings › Assistants: who may ask, the way in, and what is written into other apps' settings.
@Suite struct AssistantsTests {
    /// A folder short enough for a socket's path (104 bytes), gone after the test.
    private func folder() throws -> URL {
        let url = URL(filePath: "/tmp/suk-\(UUID().uuidString.prefix(8))")
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func model(_ folder: URL) -> AssistantsModel {
        let m = AssistantsModel(file: folder.appending(path: "assistants.json"), socket: folder.appending(path: "ask"))
        m.facts = {
            let now = Date().timeIntervalSince1970
            return AssistantFacts(
                whose: .person("Anna"),
                card: CardData(readings: [GraphReading(t: now - 60, v: 112, rate: 0)], now: now),
                readings: [], treatments: [], log: .arrives(read: true), config: GraphConfig(), unit: .mgdl,
                night: (1320, 420),
                words: .en)
        }
        return m
    }

    /// `timeout`: minutes, for with every other test at work the main thread, which answers, may be busy for two or three.
    @concurrent nonisolated private func ask(
        _ secret: String, at socket: URL, _ action: String = "glucose_now", timeout: Int = 600
    ) async
        -> AssistantReply?
    {
        AssistantLink.ask(.init(secret: secret, action: action, arguments: [:]), at: socket, timeout: timeout)
    }

    @Test func onlyASecretGivenHereIsAnswered() async throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let m = model(folder), socket = folder.appending(path: "ask")
        let secret = m.connect(.claude, name: "Claude")
        #expect(await ask(secret, at: socket) == nil, "off: nothing listens")
        m.set(on: true)
        #expect(!m.failed)
        let mode = try FileManager.default.attributesOfItem(atPath: socket.path)[.posixPermissions] as? Int
        #expect(mode == 0o600)
        let reply = await ask(secret, at: socket)
        #expect(reply?.error == false)
        #expect(reply?.text.hasPrefix("Anna's glucose: 112 milligrams per decilitre") == true)
        #expect(m.program(.claude)?.asked != nil)
        #expect(await ask("", at: socket) == .notConnected())
        #expect(await ask(secret + "x", at: socket) == .notConnected())
        #expect(await ask(secret, at: socket, "log") == .unknown())
        // connected again: the secret before no longer opens anything
        let second = m.connect(.claude, name: "Claude")
        #expect(await ask(secret, at: socket) == .notConnected())
        #expect(await ask(second, at: socket)?.error == false)
        m.remove(try #require(m.program(.claude)).id)
        #expect(await ask(second, at: socket) == .notConnected())
        m.set(on: false)
        #expect(await ask(second, at: socket) == nil)
        #expect(!FileManager.default.fileExists(atPath: socket.path))
    }

    /// The yes was for one person's glucose: with someone else's on this Mac nobody is answered until it is given again.
    @Test func anotherPersonTurnsItOff() async throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let m = model(folder), socket = folder.appending(path: "ask")
        var person: String?
        var stored = true
        m.person = { person }
        m.turnOff = { stored = false }
        let secret = m.connect(.claude, name: "Claude")
        m.set(on: true)
        #expect(await ask(secret, at: socket)?.error == false, "not known yet whose: as it was turned on")
        person = "marta"
        #expect(await ask(secret, at: socket)?.error == false)
        // the same after a restart, which has the setting and the file
        m.set(on: true)
        let again = model(folder)
        again.person = { person }
        again.turnOff = { stored = false }
        again.set(on: true)
        #expect(again.on && !again.moved)
        person = "leo"
        #expect(await ask(secret, at: socket) == .off())
        #expect(!stored && !again.on && again.moved)
        again.set(on: true)
        #expect(await ask(secret, at: socket)?.error == false, "turned on again, for Leo")
        #expect(!again.moved)
        again.set(on: false)
        m.set(on: false)
    }

    /// The same person's Nightscout site at another address: the yes goes along.
    @Test func theSamePersonsNewAddressKeepsIt() throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let m = model(folder)
        var person = "nightscout:old"
        m.person = { person }
        m.set(on: true)
        m.siteMoved(from: "nightscout:other", to: "nightscout:third")
        m.siteMoved(from: "nightscout:old", to: "nightscout:new")
        person = "nightscout:new"
        m.checkPerson()
        #expect(m.on && !m.moved)
        person = "nightscout:third"
        m.checkPerson()
        #expect(!m.on && m.moved)
    }

    /// A reading that comes while the stored history is read makes the model drop what it read. Until it has it all, a period
    /// isn't answered: *Last 90 days* would be the last day alone.
    @Test func aPeriodWaitsForTheWholeHistory() async throws {
        let clock = FakeClock()
        let follower = MonthFollower(now: clock.now)
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, follower: follower)
        model.apply(follower.snapshot)
        var early = 0
        // a month takes the better part of a second to read, so some of these fall into it
        for _ in 0..<15 {
            model.apply(readings: follower.snapshot.readings)
            try await Task.sleep(for: .milliseconds(40))
            if model.assistantFacts.ready, model.assistantFacts.readings.count < 40_000 { early += 1 }
        }
        #expect(early == 0)
        for _ in 0..<1000 where !model.assistantFacts.ready { try await Task.sleep(for: .milliseconds(20)) }
        #expect(model.assistantFacts.ready && model.assistantFacts.readings.count > 40_000)
    }

    /// The days this Mac was off come from the phone onto the disk without a word: a period reads the history again first.
    @Test func aPeriodHasTheDaysThatCameSince() async throws {
        let clock = FakeClock()
        let follower = MonthFollower(now: clock.now, stored: 1)
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, follower: follower)
        model.apply(follower.snapshot)
        for _ in 0..<1000 where !model.assistantFacts.ready { try await Task.sleep(for: .milliseconds(10)) }
        #expect(model.assistantFacts.readings.count < 2000)
        await follower.store(days: 31)
        await model.refreshHistory()
        #expect(model.assistantFacts.readings.count < 2000, "just read")
        clock.advance(by: 61)
        await model.refreshHistory()
        #expect(model.assistantFacts.readings.count > 40_000)
    }

    /// Spotlight opened Sukrara: what comes in the next seconds is waited for, what never comes isn't.
    @Test(.timeLimit(.minutes(20))) func anActionWaitsOnlyForWhatCanCome() async throws {
        let m = AssistantsModel()
        let ask = AssistantQuestion.treatments(hours: 24, kind: nil)
        // as long as it takes: the other tests share the main thread
        let started = ContinuousClock.now + .seconds(600)
        var looks = 0
        func facts(_ log: AssistantFacts.Log, reading: Bool) -> AssistantFacts {
            let now = Date().timeIntervalSince1970
            return AssistantFacts(
                whose: .person("Anna"),
                card: CardData(readings: reading ? [GraphReading(t: now - 60, v: 112)] : [], now: now),
                readings: [], treatments: [], log: log, config: GraphConfig(), unit: .mgdl, night: (1320, 420),
                words: .en)
        }
        m.facts = {
            looks += 1
            return facts(.arrives(read: true), reading: looks > 2)
        }
        #expect(await m.answerSoon(ask, started: started).error == false)
        #expect(looks > 2)
        // the glucose is here, their log isn't yet
        looks = 0
        m.facts = {
            looks += 1
            return facts(.arrives(read: looks > 2), reading: true)
        }
        #expect(await m.answerSoon(ask, started: started).error == false)
        #expect(looks > 2)
        looks = 0
        m.facts = {
            looks += 1
            return facts(.here, reading: true)
        }
        #expect(await m.answerSoon(ask, started: started).error)
        #expect(looks == 1)
    }

    /// The history was read again for a period, and meanwhile this Mac began to show someone else.
    @Test func thePersonIsLookedAtAfterTheWait() async throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let m = model(folder), socket = folder.appending(path: "ask")
        var person = "marta"
        m.person = { person }
        m.refresh = { person = "leo" }
        let secret = m.connect(.claude, name: "Claude")
        m.set(on: true)
        #expect(await ask(secret, at: socket)?.error == false)
        #expect(await ask(secret, at: socket, "glucose_period") == .off())
        #expect(!m.on && m.moved)
    }

    /// Following counts as read from the first second. With nothing from the phone, what was logged isn't known.
    @Test func nothingFromThePhoneIsntNothingLogged() async throws {
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: FakeClock())
        model.sourceKind = .sukrara
        var following = FollowerSnapshot.empty
        following.link = .following(wearer: "Ana", canWrite: false)
        model.apply(following)
        for _ in 0..<500 where !model.assistantFacts.ready { try await Task.sleep(for: .milliseconds(10)) }
        var facts = model.assistantFacts
        facts.words = .en
        let reply = AssistantAnswer.of(.treatments(hours: 24, kind: nil), facts)
        #expect(facts.ready && facts.log == .arrives(read: false))
        #expect(reply.error)
        #expect(
            reply.text
                == "Ana's logged treatments: There is no reading from Ana. What was logged may not all have arrived yet, so the newest may be missing. Ask again in a moment."
        )
    }

    /// Their glucose is here seconds before their log, and a log that can't be read now isn't an empty one.
    @Test func noneIsOnlySaidOfALogThatIsHere() async throws {
        let home = try folder()
        defer { try? FileManager.default.removeItem(at: home) }
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: home))
        let clock = FakeClock()
        let model = AppModel(plan: plan, clock: clock)
        model.sourceKind = .sukrara
        var following = FollowerSnapshot.empty
        following.link = .following(wearer: "Ana", canWrite: true)
        following.readings = [Reading(t: clock.now.addingTimeInterval(-60), mgdl: 112)]
        model.apply(following)
        for _ in 0..<500 where !model.assistantFacts.ready { try await Task.sleep(for: .milliseconds(10)) }
        func said() -> AssistantReply {
            var facts = model.assistantFacts
            facts.words = .en
            return AssistantAnswer.of(.treatments(hours: 24, kind: nil), facts)
        }
        #expect(said().error)
        following.treatmentsRead = true
        model.apply(following)
        #expect(!said().error && said().text.contains(": none"))
        // the file with what this Mac logged is there and can't be read
        let log = plan.data.paths.appSupport.appending(path: TreatmentFileStore.fileName)
        try FileManager.default.createDirectory(at: log, withIntermediateDirectories: true)
        let store = TreatmentFileStore(directory: plan.data.paths.appSupport, clock: clock)
        _ = await store.load()
        #expect(model.assistantFacts.log == .unread && said().error)
        // it can be again
        try FileManager.default.removeItem(at: log)
        await store.removeAll()
        #expect(!said().error)
        // it was damaged: the copy aside is of today
        let aside = log.path + ".corrupt-1"
        #expect(FileManager.default.createFile(atPath: aside, contents: Data()))
        try FileManager.default.setAttributes([.modificationDate: clock.now], ofItemAtPath: aside)
        #expect(said().error)
        try FileManager.default.setAttributes(
            [.modificationDate: clock.now.addingTimeInterval(-73 * 3600)], ofItemAtPath: aside)
        #expect(!said().error)
    }

    /// The history that this one goes on from (*Keep it* at a change of source) has what was logged this morning; a file of readings
    /// that can't be read has the lows.
    @Test func aHistoryItGoesOnFromCounts() async throws {
        let home = try folder()
        defer { try? FileManager.default.removeItem(at: home) }
        let plan = LaunchPlan(mode: .normal, services: .none, data: .user(home: home))
        let clock = FakeClock()
        let kept = plan.data.paths.kept
        let model = AppModel(plan: plan, clock: clock, kept: kept)
        model.sourceKind = .sukrara
        var following = FollowerSnapshot.empty
        following.link = .following(wearer: "Ana", canWrite: true)
        following.identity = "abc"
        following.readings = [Reading(t: clock.now.addingTimeInterval(-60), mgdl: 112)]
        following.treatmentsRead = true
        let before = KeptHistory.id(.libreLinkUp, "p1")
        let state = KeptHistory.folder(before, in: kept).appending(path: KeptHistory.stateFile)
        try FileManager.default.createDirectory(at: state, withIntermediateDirectories: true)
        var info = KeptHistory.Info(id: before, name: "Ana", keptAt: Int(clock.now.timeIntervalSince1970))
        info.continuedBy = KeptHistory.id(.sukrara, "abc")
        KeptHistory.write(info, in: kept)
        model.apply(following)
        for _ in 0..<500 where !model.assistantFacts.ready { try await Task.sleep(for: .milliseconds(10)) }
        #expect(model.assistantFacts.log == .unread && !model.assistantFacts.readingsUnread)
        try FileManager.default.removeItem(at: state)
        await model.refreshHistory()
        clock.advance(by: 61)
        await model.refreshHistory()
        #expect(model.assistantFacts.log == .arrives(read: true))
        // it can't be read which it goes on from
        let said = KeptHistory.folder(before, in: kept).appending(path: KeptHistory.infoFile)
        for (mode, isKnown) in [(0, false), (0o644, true)] {
            try FileManager.default.setAttributes([.posixPermissions: mode], ofItemAtPath: said.path)
            clock.advance(by: 61)
            await model.refreshHistory()
            #expect(model.assistantFacts.log == (isKnown ? .arrives(read: true) : .unread))
            #expect(model.assistantFacts.readingsUnread == !isKnown)
        }
        // it waits to be gone on from, and the disk refuses to note by whom
        info.awaitingNext = true
        info.continuedBy = nil
        KeptHistory.write(info, in: kept)
        for (mode, isKnown) in [(0o555, false), (0o755, true)] {
            try FileManager.default.setAttributes(
                [.posixPermissions: mode], ofItemAtPath: KeptHistory.folder(before, in: kept).path)
            clock.advance(by: 61)
            await model.refreshHistory()
            #expect(model.assistantFacts.log == (isKnown ? .arrives(read: true) : .unread))
        }
        // somebody else's file says nothing of this one
        let other = KeptHistory.folder(KeptHistory.id(.libreLinkUp, "p2"), in: kept).appending(
            path: KeptHistory.stateFile)
        UnreadFiles.shared.add(other, now: clock.now)
        let readings = plan.data.paths.appSupport.appending(path: ReadingsFileStore.fileName)
        for file in [other, readings] {
            try FileManager.default.createDirectory(at: file, withIntermediateDirectories: true)
        }
        #expect(model.assistantFacts.log == .arrives(read: true) && !model.assistantFacts.readingsUnread)
        UnreadFiles.shared.add(readings, now: clock.now)
        #expect(model.assistantFacts.readingsUnread)
        for file in [other, readings] { UnreadFiles.shared.remove(file) }
    }

    @Test func undoAfterDisconnect() async throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let m = model(folder), socket = folder.appending(path: "ask")
        m.set(on: true)
        let secret = m.connect(.other, name: "Claude Code")
        let program = try #require(m.programs.first)
        m.remove(program.id)
        #expect(await ask(secret, at: socket) == .notConnected())
        m.restore(program)
        #expect(await ask(secret, at: socket)?.error == false)
        // the same name again is the same app, set up anew
        _ = m.connect(.other, name: "Claude Code")
        #expect(m.programs.count == 1)
        #expect(await ask(secret, at: socket) == .notConnected())
        m.set(on: false)
    }

    /// Programs that connect and say nothing cost others a second each, and Sukrara nothing.
    @Test func silentProgramsDontStopIt() async throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let m = model(folder), socket = folder.appending(path: "ask")
        let secret = m.connect(.other, name: "x")
        m.set(on: true)
        let silent = (0..<4).compactMap { _ in AssistantLink.open(socket, bind: false) }
        #expect(silent.count == 4)
        #expect(await ask(secret, at: socket)?.error == false)
        silent.forEach { close($0) }
        m.set(on: false)
    }

    /// A removal that can't be written (a full disk) isn't undone by a restart.
    @Test func aRemovedProgramStaysRemoved() throws {
        let folder = try folder()
        let inside = folder.appending(path: "in"), file = inside.appending(path: "assistants.json")
        defer {
            try? DiskFull.allow(inside)
            try? FileManager.default.removeItem(at: folder)
        }
        let m = AssistantsModel(file: file)
        _ = m.connect(.claude, name: "Claude")
        // not writable at all, so the file can't be deleted either: emptied in place, which a full disk allows too
        try DiskFull.refuse(inside)
        m.remove(try #require(m.program(.claude)).id)
        try DiskFull.allow(inside)
        #expect(AssistantsModel(file: file).programs.isEmpty)
    }

    /// The same full disk when nobody was removed (*Last asked*, another app connected) ends nobody.
    @Test func aFullDiskEndsOnlyWhoWasRemoved() throws {
        let folder = try folder()
        let inside = folder.appending(path: "in"), file = inside.appending(path: "assistants.json")
        defer {
            try? DiskFull.allow(inside)
            try? FileManager.default.removeItem(at: folder)
        }
        let m = AssistantsModel(file: file)
        _ = m.connect(.claude, name: "Claude")
        try DiskFull.refuse(inside)
        _ = m.connect(.other, name: "Claude Code")
        try DiskFull.allow(inside)
        #expect(AssistantsModel(file: file).programs.map(\.name) == ["Claude"])
        // connected again, the secret before is one that must end
        try DiskFull.refuse(inside)
        _ = m.connect(.claude, name: "Claude")
        try DiskFull.allow(inside)
        #expect(AssistantsModel(file: file).programs.isEmpty)
    }

    /// The secret itself isn't on this Mac outside the program it was given to.
    @Test func onlyTheHashIsKept() throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let m = model(folder)
        let secret = m.connect(.other, name: "Claude Code")
        #expect(secret.count == 43)
        let file = folder.appending(path: "assistants.json")
        #expect(try !String(contentsOf: file, encoding: .utf8).contains(secret))
        #expect(try FileManager.default.attributesOfItem(atPath: file.path)[.posixPermissions] as? Int == 0o600)
        #expect(model(folder).programs == m.programs)
    }

    @Test func offUntilTurnedOn() {
        #expect(!MacSettings.assistantsAsk.defaultValue)
    }

    @Test func chatGPTsSettingsKeepEverythingElse() {
        let before = "model = \"x\"\n\n[mcp_servers.other]\ncommand = \"a\"\n"
        let once = AssistantSetup.chatGPTSettings(before, helper: "/A \"b\"/SukraraMCP", secret: "s1")
        #expect(once.hasPrefix(before))
        #expect(once.contains("[mcp_servers.sukrara]\ncommand = \"/A \\\"b\\\"/SukraraMCP\"\n"))
        #expect(once.contains("[mcp_servers.sukrara.env]\nSUKRARA_SECRET = \"s1\"\n"))
        let twice = AssistantSetup.chatGPTSettings(once + "[after]\nkey = 1\n", helper: "/h", secret: "s2")
        #expect(twice.contains("[after]\nkey = 1\n") && twice.hasPrefix(before) && !twice.contains("s1"))
        #expect(twice.components(separatedBy: "[mcp_servers.sukrara]").count == 2)
        #expect(AssistantSetup.chatGPTSettings("", helper: "/h", secret: "s").hasPrefix("[mcp_servers.sukrara]"))
        #expect(AssistantSetup.canAdd(to: once))
        #expect(!AssistantSetup.canAdd(to: "mcp_servers = { a = { command = \"b\" } }"))
        #expect(!AssistantSetup.canAdd(to: "[mcp_servers]\nsukrara = { command = \"b\" }"))
    }

    @Test func claudesFileOpens() throws {
        let folder = try folder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = folder.appending(path: "Sukrara.mcpb")
        try AssistantSetup.claudeExtension(helper: "/Applications/Sukrara.app/x", secret: "s", version: "1.2.3").write(
            to: file)
        let unzip = Process()
        unzip.executableURL = URL(filePath: "/usr/bin/unzip")
        unzip.arguments = ["-q", file.path, "-d", folder.path]
        try unzip.run()
        unzip.waitUntilExit()
        #expect(unzip.terminationStatus == 0)
        let json = try JSONSerialization.jsonObject(with: Data(contentsOf: folder.appending(path: "manifest.json")))
        let server = try #require((json as? [String: Any])?["server"] as? [String: Any])
        let start = try #require(server["mcp_config"] as? [String: Any])
        #expect(start["command"] as? String == "/Applications/Sukrara.app/x")
        #expect(start["env"] as? [String: String] == ["SUKRARA_SECRET": "s"])
    }

    @Test func theCommandSurvivesTheShell() {
        // Claude Code keeps the old entry when one with this name is there
        #expect(
            AssistantSetup.claudeCode(helper: "/h", secret: "s").hasPrefix("claude mcp remove --scope user sukrara"))
        #expect(
            AssistantSetup.claudeCode(helper: "/Users/o'b/Sukrara.app/h", secret: "s").hasSuffix(
                "sukrara -- '/Users/o'\\''b/Sukrara.app/h'"))
    }
}
