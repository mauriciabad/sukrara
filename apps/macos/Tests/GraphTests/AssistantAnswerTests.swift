// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraGraph

/// What an assistant is answered (contracts/assistants/answers.json), in English and Spanish.
@Suite struct AssistantAnswerTests {
    static let file = JSON(
        (try? JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("assistants/answers.json"))))
            as? [String: Any] ?? [:])
    static let cases = (file["cases"] as? [[String: Any]] ?? []).map(JSON.init)

    @Test func everyCaseIsHere() { #expect(Self.cases.count >= 45) }

    private func time(_ s: String?) -> TimeInterval? {
        s.flatMap { try? Date($0, strategy: .iso8601) }?.timeIntervalSince1970
    }

    private func facts(_ c: JSON, _ words: CardWords) throws -> AssistantFacts {
        let now = try #require(time(c.string("now") ?? Self.file.string("now")))
        var readings = (c["history"] as? [[String: Any]] ?? []).map(JSON.init).flatMap { h -> [GraphReading] in
            guard let from = time(h.string("from")), let to = time(h.string("to")), let v = h.number("sgv") else {
                return []
            }
            return stride(from: from, to: to, by: h.number("every") ?? 300).map { GraphReading(t: $0, v: v) }
        }.filter { $0.t <= now }
        let r = c.child("reading")
        if let age = r.number("age"), let sgv = r.number("sgv") {
            readings.append(GraphReading(t: now - age, v: sgv, rate: r.number("rate")))
        }
        let who = c.child("whose")
        let treatments = (c["treatments"] as? [[String: Any]] ?? []).map(JSON.init).compactMap { t -> Treatment? in
            guard let k = t.string("k").flatMap(Treatment.Kind.init(rawValue:)), let at = time(t.string("at")) else {
                return nil
            }
            return Treatment(
                k: k, a: t.number("a") ?? 0, t: Int64(at), n: t.string("n") ?? "", u: 1, del: t.bool("del") ?? false,
                o: .phone)
        }
        return AssistantFacts(
            whose: who.string("person").map { .person($0) } ?? who.string("source").map { .source($0) }
                ?? (who.bool("unnamed") == true ? .unnamed : nil),
            ready: c.bool("ready") ?? true,
            card: CardData(
                readings: readings,
                sensor: c.number("sensorEnded").map {
                    SensorInfo(
                        start: now - 15 * 86400, end: now - $0, warmupEnd: now - 15 * 86400 + 3600,
                        renew: .libreApp)
                }, alerts: CardAlerts(status: c.string("needed") == nil ? .none : .needed(.high)),
                now: now),
            readings: readings.map { Reading(t: Date(timeIntervalSince1970: $0.t), mgdl: Int($0.v)) },
            treatments: treatments, log: log(c, now), began: c.number("began").map { now - $0 },
            added: c.bool("added") ?? true, config: GraphConfig(),
            unit: c.string("unit") == "mmol" ? .mmol : .mgdl, night: (22 * 60, 7 * 60),
            automaticInsulin: c.bool("automatic") ?? false, reason: c.string("reason"),
            clockBehind: c.bool("clockBehind") ?? false, readingsUnread: c.bool("readingsUnread") ?? false,
            zone: TimeZone(identifier: Self.file.string("zone")!)!, words: words)
    }

    private func log(_ c: JSON, _ now: TimeInterval) -> AssistantFacts.Log {
        if let log = c.string("log") { return log == "own" ? .own : log == "unread" ? .unread : .here }
        guard c["log"] is [String: Any] else { return .arrives(read: true) }
        if let read = c.child("log").bool("read") { return .arrives(read: read) }
        if let from = c.child("log").number("arrives") {
            return .arrives(from: now - from, upTo: c.child("log").number("upTo").map { now - $0 }, read: true)
        }
        let read = c.child("log")["site"] as? [Double]
        return .site(read.map { (now - $0[0])...(now - $0[1]) })
    }

    /// The errors have the list's words.
    @Test func errorsAreTheLists() throws {
        let list = JSON(
            try #require(
                try JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("assistants/actions.json")))
                    as? [String: Any]))
        let errors = (list["errors"] as? [[String: Any]] ?? []).map(JSON.init)
        for (language, own) in [("en", AssistantWords.en), ("es", .es)] {
            for (id, said) in [
                "no_value": own.noValue, "no_readings": own.noReadings, "not_ready": own.notReady,
                "not_known": own.notKnown, "clock": own.clock,
            ] {
                #expect(errors.first { $0.string("id") == id }?.string(language) == said)
            }
        }
    }

    private func question(_ ask: JSON) -> AssistantQuestion? {
        AssistantQuestion(action: ask.string("action") ?? "", arguments: ask["arguments"] as? [String: Any] ?? [:])
    }

    @Test(arguments: cases) func answer(_ c: JSON) throws {
        let ask = try #require(question(c.child("ask")))
        for (language, words) in [("en", CardWords.en), ("es", .es)] {
            let reply = try Clock.$hour24Source.withValue({ true }) { AssistantAnswer.of(ask, try facts(c, words)) }
            #expect(try reply.text == expected(c, language), "\(c.string("name") ?? "") \(language)")
            #expect(reply.error == (c.bool("error") ?? false))
        }
    }

    /// Without a value *Glucose now* is the card's own sentence, whose clock is this Mac's: it needn't be in the file's zone. The other
    /// errors are the answers' own.
    private func expected(_ c: JSON, _ language: String) throws -> String? {
        let text = c.child("expect").string(language)
        guard c.bool("error") == true, c.child("ask").string("action") == "glucose_now",
            let read = try facts(c, .en).readings.last?.t
        else { return text }
        let zone = try #require(TimeZone(identifier: Self.file.string("zone") ?? ""))
        func clock(_ zone: TimeZone) -> String {
            Clock.time(read, hour24: true, locale: Locale(identifier: "en"), zone: zone)
        }
        return text?.replacingOccurrences(of: clock(zone), with: clock(.current))
    }

    /// No answer says what to do: neither the card's pill nor anything like it.
    @Test(arguments: cases) func neverAdvises(_ c: JSON) throws {
        let ask = try #require(question(c.child("ask")))
        for words in [CardWords.en, .es] {
            let said = AssistantAnswer.of(ask, try facts(c, words)).text
            for no in [words.takeInsulin, words.eatCarbs, "20 units", "replace", "cámbia", "cambiar", "example.org"] {
                #expect(!said.localizedCaseInsensitiveContains(no))
            }
        }
    }

    @Test func refused() throws {
        for ask in (Self.file.child("refused")["asks"] as? [[String: Any]] ?? []).map(JSON.init) {
            #expect(question(ask) == nil, "\(ask.string("action") ?? "")")
        }
    }
}
