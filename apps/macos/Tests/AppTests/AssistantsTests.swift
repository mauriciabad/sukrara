// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph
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
                readings: [], treatments: [], config: GraphConfig(), unit: .mgdl, night: (1320, 420), words: .en)
        }
        return m
    }

    @concurrent nonisolated private func ask(
        _ secret: String, at socket: URL, _ action: String = "glucose_now", timeout: Int = 5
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
        #expect(await ask(secret, at: socket, timeout: 15)?.error == false)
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
