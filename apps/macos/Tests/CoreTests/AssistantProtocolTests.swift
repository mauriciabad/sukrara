// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraCore

/// The protocol ChatGPT and Claude speak with `SukraraMCP`, old and new, and its tools against contracts/assistants.
@Suite struct AssistantProtocolTests {
    private func send(
        _ message: String, _ ask: @escaping (String, [String: Any]) -> AssistantReply = { a, _ in .init(a) }
    )
        throws -> [String: Any]?
    {
        let answer = AssistantProtocol(version: "1.2.3", language: .en, ask: ask).answer(to: Data(message.utf8))
        guard let answer else { return nil }
        #expect(!answer.contains(UInt8(ascii: "\n")))
        return try #require(JSONSerialization.jsonObject(with: answer) as? [String: Any])
    }

    @Test func handshake() throws {
        let known = try #require(
            send(#"{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}"#)?[
                "result"]
                as? [String: Any])
        #expect(known["protocolVersion"] as? String == "2025-06-18")
        #expect((known["serverInfo"] as? [String: Any])?["version"] as? String == "1.2.3")
        let unknown = try send(
            #"{"jsonrpc":"2.0","id":0,"method":"initialize","params":{"protocolVersion":"2031-01-01"}}"#)
        #expect((unknown?["result"] as? [String: Any])?["protocolVersion"] as? String == "2025-11-25")
        #expect(try send(#"{"jsonrpc":"2.0","method":"notifications/initialized"}"#) == nil)
    }

    @Test func withoutHandshake() throws {
        let meta = #""_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}"#
        let found = try send(#"{"jsonrpc":"2.0","id":"d","method":"server/discover","params":{\#(meta)}}"#)
        let result = try #require(found?["result"] as? [String: Any])
        #expect(result["resultType"] as? String == "complete")
        #expect((result["supportedVersions"] as? [String])?.first == "2026-07-28")
        #expect(result["ttlMs"] != nil && result["cacheScope"] != nil)
        let wrong = try send(
            #"{"id":1,"method":"tools/list","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"1900-01-01"}}}"#
        )
        #expect((wrong?["error"] as? [String: Any])?["code"] as? Int == -32022)
    }

    @Test func aCallIsPassedOn() throws {
        let call = #"{"id":7,"method":"tools/call","params":{"name":"glucose_period","arguments":{"period":"today"}}}"#
        let said = try send(call) { action, arguments in
            #expect(action == "glucose_period" && arguments["period"] as? String == "today")
            return AssistantReply("No value.", error: true)
        }
        let result = try #require(said?["result"] as? [String: Any])
        #expect(result["isError"] as? Bool == true)
        #expect((result["content"] as? [[String: Any]])?.first?["text"] as? String == "No value.")
        #expect(said?["id"] as? Int == 7)
    }

    /// Nothing that logs, changes or mutes can be called, and nothing unknown reaches Sukrara.
    @Test(arguments: ["log", "correct_last", "undo_last", "mute", "unmute", "", "Glucose_Now"])
    func neverPassedOn(_ name: String) throws {
        let said = try send(#"{"id":7,"method":"tools/call","params":{"name":"\#(name)","arguments":{}}}"#) { _, _ in
            Issue.record("asked")
            return .init("")
        }
        #expect((said?["error"] as? [String: Any])?["code"] as? Int == -32602)
    }

    @Test func brokenLines() throws {
        let odd = try send(#"{"id":1,"method":"tools/call","params":{"name":"glucose_now","arguments":[1]}}"#)
        #expect((odd?["error"] as? [String: Any])?["code"] as? Int == -32602)
        #expect((try send("{")?["error"] as? [String: Any])?["code"] as? Int == -32700)
        #expect((try send("[]")?["error"] as? [String: Any])?["code"] as? Int == -32600)
        #expect(
            (try send(#"{"id":1,"method":"resources/list"}"#)?["error"] as? [String: Any])?["code"] as? Int == -32601)
        #expect(try send(#"{"id":1,"result":{}}"#) == nil)
    }

    @Test(arguments: [AppLanguage.en, .es]) func toolsAreTheContracts(_ language: AppLanguage) throws {
        let list = try #require(
            JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("assistants/actions.json")))
                as? [String: Any])
        let actions = try #require(list["actions"] as? [[String: Any]])
        let reads = actions.filter { $0["does"] as? String == "read" }
        #expect(reads.compactMap { $0["id"] as? String } == AssistantTool.all.map(\.action.rawValue))
        func said(_ any: Any?) -> String? { (any as? [String: String])?[language.rawValue] }
        for (action, tool) in zip(reads, AssistantTool.all) {
            let json = tool.json(language)
            #expect(json["title"] as? String == said(action["title"]))
            #expect(json["description"] as? String == said(action["model"]))
            #expect((json["annotations"] as? [String: Any])?["readOnlyHint"] as? Bool == true)
            let properties = try #require(
                (json["inputSchema"] as? [String: Any])?["properties"] as? [String: [String: Any]])
            let parameters = try #require(action["parameters"] as? [[String: Any]])
            #expect(Set(properties.keys) == Set(parameters.compactMap { $0["name"] as? String }))
            for p in parameters {
                let name = try #require(p["name"] as? String)
                #expect(properties[name]?["description"] as? String == said(p["title"]))
                #expect(properties[name]?["default"] as? AnyHashable == p["default"] as? AnyHashable)
                #expect(
                    properties[name]?["enum"] as? [String]
                        == (p["values"] as? [[String: Any]])?.compactMap { $0["id"] as? String })
                #expect(properties[name]?["minimum"] as? Int == p["min"] as? Int)
                #expect(properties[name]?["maximum"] as? Int == p["max"] as? Int)
            }
        }
    }
}
