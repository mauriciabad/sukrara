// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if canImport(SukraraKotlin)
    import Foundation
    import SukraraCore
    import SukraraKotlin
    import SukraraTesting
    import Synchronization
    import Testing

    @testable import PhoneModel

    /// Answers in a service's place, by the address that is asked.
    nonisolated private final class MadeUpWeb: NSObject, SukraraKotlin.Web {
        let asked = Mutex<[String]>([])
        private let answers: @Sendable (String, Int) -> (Int32, String)?

        init(_ answers: @escaping @Sendable (String, Int) -> (Int32, String)?) { self.answers = answers }

        func ask(
            method: String, url: String, headers: [String: String], body: String?, answer: @escaping (Answered) -> Void
        ) {
            let count = asked.withLock {
                $0.append(url)
                return $0.count
            }
            guard let (code, text) = answers(url, count) else {
                return answer(Answered(code: 0, body: "", headers: [:], failure: .nointernet))
            }
            answer(Answered(code: code, body: text, headers: [:], failure: nil))
        }
    }

    /// CareLink's file and Tandem Source as Android reads them, into this iPhone's shelf: the cases of contracts/history.
    @Suite(.timeLimit(.minutes(15))) final class ImportSourcesTests {
        private let folder = FileManager.default.temporaryDirectory.appending(path: "imports-\(UUID().uuidString)")
        deinit { try? FileManager.default.removeItem(at: folder) }

        private struct CareLinkCases: Decodable {
            struct Case: Decodable {
                struct Expect: Decodable {
                    var readings: [[Int]]
                    var entries: [Entry]
                }
                enum Entry: Decodable {
                    case of(String, Double, Int64)
                    init(from decoder: any Decoder) throws {
                        var list = try decoder.unkeyedContainer()
                        self = .of(
                            try list.decode(String.self), try list.decode(Double.self), try list.decode(Int64.self))
                    }
                    var said: String {
                        switch self {
                        case .of(let kind, let amount, let t): "\(kind == "Carbs" ? "carbs" : "rapid") \(amount) \(t)"
                        }
                    }
                }
                var name: String
                var zone: String
                var stored: [[Int]]
                var live: [[Int]]
                var csv: String
                var expect: Expect
            }
            var cases: [Case]
        }

        private static func careLink() throws -> [CareLinkCases.Case] {
            try JSONDecoder().decode(
                CareLinkCases.self, from: Data(contentsOf: Contracts.url("history/carelink-csv.json"))
            ).cases
        }

        private func shelf(_ clock: FakeClock, _ name: String = UUID().uuidString) -> ImportShelf {
            ImportShelf(folder: folder.appending(path: name), clock: clock)
        }

        private func engine(_ clock: FakeClock, zone: String = "Europe/Madrid", _ web: MadeUpWeb? = nil)
            -> KotlinHistory
        {
            KotlinHistory(
                web == nil ? .none : .real, version: "0", clock: clock, pauseMs: 0, zone: { zone }, account: { nil },
                web: web, log: { _ in })
        }

        private static func said(_ entries: [Treatment]) -> [String] {
            entries.sorted { ($0.t, $0.k.rawValue) < ($1.t, $1.k.rawValue) }.map { "\($0.k.rawValue) \($0.a) \($0.t)" }
        }

        /// Every one of Android's cases, as Android places it. Again it adds nothing, and the pump's entries can't be changed here.
        @Test func careLinksFileComesAsOnAndroid() async throws {
            let cases = try Self.careLink().filter { $0.live.isEmpty }
            #expect(cases.count > 8)
            for one in cases {
                let last = one.expect.readings.map { $0[0] }.max() ?? 0
                let clock = FakeClock(Date(timeIntervalSince1970: Double(last + 90_000)))
                let (shelf, engine) = (shelf(clock), engine(clock, zone: one.zone))
                #expect(engine.isCareLink(String(one.csv.prefix(4096))), "\(one.name)")
                let own = ReadingsFileStore(directory: folder.appending(path: "own-\(UUID().uuidString)"), clock: clock)
                try await own.merge(
                    one.stored.map { Reading(t: Date(timeIntervalSince1970: Double($0[0])), mgdl: $0[1]) })
                let beside = ImportShelf.Own(readings: own, entries: [], reader: "carelink")
                let waiting = try await shelf.fetch(engine.careLink(one.csv), beside: beside) { _ in }
                #expect(await shelf.entries().isEmpty, "\(one.name): nothing counts before the yes")
                guard case .success = await shelf.add(waiting) else { throw ImportRefusal.notStored }
                let here = Set(one.stored.map { $0[0] })
                let new = one.expect.readings.filter { t in !here.contains { abs($0 - t[0]) <= 150 } }
                let got = await shelf.readings(from: .distantPast, to: .distantFuture)
                #expect(got.map { [Int($0.t.timeIntervalSince1970), $0.mgdl] } == new, "\(one.name)")
                let entries = await shelf.entries()
                #expect(
                    Self.said(entries).sorted() == one.expect.entries.map(\.said).sorted(), "\(one.name)")
                #expect(waiting.about.entries == entries.count && waiting.about.isPart == nil)
                // the pump's
                if let entry = entries.first {
                    guard case .failure(.notAllowed)? = await shelf.log([entry]) else {
                        Issue.record("\(one.name): a pump's entry was changed")
                        continue
                    }
                }
                let again = try await shelf.fetch(engine.careLink(one.csv), beside: beside) { _ in }
                #expect(again.about.readings == 0 && again.about.entries == 0, "\(one.name): twice")
                await shelf.drop(again)
            }
        }

        /// The pump's own history: basal stops, automatic doses, set changes and alarms, never the pump of now.
        @Test func thePumpsHistoryComesWithIt() async throws {
            let one = try #require(try Self.careLink().first { $0.name.hasPrefix("the pump's history") })
            let last = one.expect.readings.map { $0[0] }.max() ?? 0
            let clock = FakeClock(Date(timeIntervalSince1970: Double(last + 90_000)))
            let shelf = shelf(clock)
            let waiting = try await shelf.fetch(
                engine(clock, zone: one.zone).careLink(one.csv), beside: .init(entries: [])
            ) { _ in }
            #expect(waiting.about.hasPump == true)
            _ = await shelf.add(waiting)
            let pump = try #require(await shelf.pumps().first)
            #expect(pump.info.rank == .imported && pump.rows.status == nil)
            #expect(!pump.rows.doses.isEmpty && !pump.rows.parts.isEmpty && !pump.rows.alarms.isEmpty)
            // it never speaks for the pump of now
            #expect(PumpPick.pick(Int64(last), feeds: [PumpFeed(info: pump.info).merge(pump.rows)]) == nil)
            _ = await shelf.remove(waiting.about.id)
            #expect(await shelf.pumps().isEmpty)
        }

        /// Tandem's account: the page comes back, two windows of its log are asked for, and one that breaks off leaves what came.
        @Test(arguments: [false, true]) func tandemsLogComes(_ breaksOff: Bool) async throws {
            let all =
                try JSONSerialization.jsonObject(
                    with: Data(contentsOf: Contracts.url("history/tandem-source.json"))) as? [String: Any]
            let one = try #require((all?["cases"] as? [[String: Any]])?.first)
            let events = String(
                decoding: try JSONSerialization.data(withJSONObject: ["events": one["events"] ?? []]), as: UTF8.self)
            let claims = Data(#"{"pumperId":"p1"}"#.utf8).base64EncodedString().replacing("=", with: "")
            let web = MadeUpWeb { url, count in
                if url.hasSuffix("connect/token") { return (200, #"{"access_token":"a","id_token":"h.\#(claims).s"}"#) }
                if url.contains("/pumper/p1") {
                    return (
                        200,
                        #"{"pumps":[{"assignmentId":"x","modelName":"t:slim X2","availableDataRange":{"start":"2026-10-01T00:00:00","end":"2026-11-12T00:00:00"}}]}"#
                    )
                }
                guard url.contains("/pump-logs/x") else { return (404, "") }
                if url.contains("endDate=2026-11-13") { return (200, events) }
                return breaksOff ? (500, "") : (200, #"{"events":[]}"#)
            }
            let clock = FakeClock(Date(timeIntervalSince1970: 1_794_528_000))
            let (shelf, engine) = (shelf(clock), engine(clock, zone: "America/New_York", web))
            let door = try #require(engine.tandem(isUnitedStates: true))
            #expect(door.page.host()?.hasSuffix("tandemdiabetes.com") == true && !door.isBack(door.page))
            let state = URLComponents(url: door.page, resolvingAgainstBaseURL: false)?.queryItems?
                .first { $0.name == "state" }?.value
            let back = try #require(
                URL(string: "https://sso.tandemdiabetes.com/auth/callback?code=c&state=\(state ?? "")"))
            #expect(door.isBack(back))
            let waiting = try await shelf.fetch(door.fetching(back), beside: .init(entries: [])) { _ in }
            #expect(waiting.about.source == .tandem && waiting.about.readings == 5 && waiting.about.entries == 2)
            #expect(waiting.about.isPart == (breaksOff ? true : nil))
        }

        /// No answer, no sign-in: said as what it is, and nothing is left in the folder.
        @Test func whatAnAccountRefusesLeavesNothing() async throws {
            let clock = FakeClock(Date(timeIntervalSince1970: 1_794_528_000))
            for (web, why) in [
                (MadeUpWeb { _, _ in nil }, ImportRefusal.offline),
                (MadeUpWeb { _, _ in (400, "") }, .signedOut(.tandem)),
                (MadeUpWeb { _, _ in (403, "") }, .refused(.tandem)),
                (MadeUpWeb { _, _ in (500, "") }, .unavailable(.tandem)),
            ] {
                let (shelf, engine) = (shelf(clock, "refused"), engine(clock, web))
                let door = try #require(engine.tandem(isUnitedStates: true))
                let state = URLComponents(url: door.page, resolvingAgainstBaseURL: false)?.queryItems?
                    .first { $0.name == "state" }?.value
                let back = URL(string: "https://sso.tandemdiabetes.com/auth/callback?code=c&state=\(state ?? "")")!
                await #expect(throws: why) {
                    try await shelf.fetch(door.fetching(back), beside: .init(entries: [])) { _ in }
                }
                #expect(
                    (try? FileManager.default.contentsOfDirectory(atPath: folder.appending(path: "refused").path)) == []
                )
            }
        }
    }
#endif
