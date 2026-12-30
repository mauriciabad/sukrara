// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// EasyView in memory: `answer` gives each request's answer (nil = no answer: thrown). Every request is logged. Never
/// touches the network.
final class FakeEasyViewHTTP: EasyViewHTTP {
    struct Request: Sendable {
        var method: String
        var url: URL
        var headers: [String: String]
        var body: String
    }

    private let answer: @Sendable (Request, Int) -> EasyViewAnswer?
    private let log = Mutex<[Request]>([])

    init(answer: @escaping @Sendable (Request, Int) -> EasyViewAnswer?) { self.answer = answer }

    var requests: [Request] { log.withLock { $0 } }

    func send(_ request: URLRequest) async throws -> EasyViewAnswer {
        let r = Request(
            method: request.httpMethod ?? "GET", url: request.url!, headers: request.allHTTPHeaderFields ?? [:],
            body: request.httpBody.map { String(decoding: $0, as: UTF8.self) } ?? "")
        let n = log.withLock {
            $0.append(r)
            return $0.filter { $0.url.path() == r.url.path() }.count
        }
        guard let a = answer(r, n) else { throw URLError(.cannotConnectToHost) }
        return a
    }
}

/// The Medtrum pump source over a fake EasyView (docs/54 I5): sign-in, the status into a pump update, a refused
/// cookie signing in once more, a refused password forgotten, whose pump. Never the real host.
@Suite(.endsInTime) struct EasyViewSourceTests {
    static func monitor(_ index: Int) throws -> Data {
        let data = try Data(contentsOf: Contracts.url("sources/medtrum/monitor.json"))
        let doc = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let c = try #require((doc["cases"] as? [[String: Any]])?[index])
        return try JSONSerialization.data(withJSONObject: try #require(c["body"]))
    }

    static let ok = EasyViewAnswer(
        status: 200, body: Data(#"{"res":"OK","uid":80001,"usertype":"M"}"#.utf8), cookies: ["session=abc"])
    static let refused = EasyViewAnswer(status: 200, body: Data(#"{"res":"ERR","msg":"x"}"#.utf8))

    func source(_ http: FakeEasyViewHTTP, secrets: InMemorySecretStore = InMemorySecretStore()) -> EasyViewPumpSource {
        let dir = FileManager.default.temporaryDirectory.appending(path: "easyview-\(UUID().uuidString)")
        return EasyViewPumpSource(
            http: http, state: JSONFileStore(url: dir.appending(path: "state.json")), secrets: secrets,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
    }

    /// The first snapshot that `until` accepts (within a few seconds).
    func wait(_ s: EasyViewPumpSource, until: @escaping @Sendable (EasyViewSnapshot) -> Bool) async throws
        -> EasyViewSnapshot
    {
        let stream = await s.snapshots()
        return try await withThrowingTaskGroup(of: EasyViewSnapshot?.self) { group in
            group.addTask {
                for await snap in stream where until(snap) { return snap }
                return nil
            }
            group.addTask {
                try await Task.sleep(for: .seconds(5))
                return nil
            }
            let first = try await group.next() ?? nil
            group.cancelAll()
            return try #require(first)
        }
    }

    @Test func signsInAndReadsThePump() async throws {
        let body = try Self.monitor(0)
        let http = FakeEasyViewHTTP { r, _ in
            r.url.path() == EasyView.loginPath ? Self.ok : EasyViewAnswer(status: 200, body: body)
        }
        let s = source(http)
        await s.set(on: true)
        let result = await s.connect(email: "me@example.com", password: "p w", server: "fr")
        #expect(result == .connected)
        let snap = try await wait(s) { $0.pumpSeq > 0 }
        #expect(snap.health == .live)
        #expect(snap.picked == "70002")
        #expect(snap.name == "Lucía")
        #expect(snap.pump?.status?.iob?.units == 0.5)
        #expect(snap.pump?.parts.first?.kind == .site)
        let reqs = http.requests
        #expect(reqs.allSatisfy { $0.url.host() == "easyview.medtrum.fr" && $0.url.scheme == "https" })
        #expect(reqs.allSatisfy { $0.headers["AppTag"] == EasyView.appTag })
        #expect(reqs.first?.body == EasyView.form(user: "me@example.com", password: "p w"))
        #expect(reqs.last?.headers["Cookie"] == "session=abc")
        #expect(reqs.last?.url.query() == EasyView.statusQuery)
        await s.signOut()
    }

    @Test func aRefusedCookieSignsInOnceMore() async throws {
        let body = try Self.monitor(0)
        let http = FakeEasyViewHTTP { r, n in
            if r.url.path() == EasyView.loginPath { return Self.ok }
            return n == 1 ? EasyViewAnswer(status: 401, body: Data()) : EasyViewAnswer(status: 200, body: body)
        }
        let s = source(http)
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        let snap = try await wait(s) { $0.pumpSeq > 0 }
        #expect(snap.health == .live)
        #expect(http.requests.filter { $0.url.path() == EasyView.loginPath }.count == 2)
    }

    @Test func aPasswordRefusedLaterIsForgotten() async throws {
        let http = FakeEasyViewHTTP { r, n in
            if r.url.path() == EasyView.loginPath { return n == 1 ? Self.ok : Self.refused }
            return EasyViewAnswer(status: 403, body: Data())
        }
        let secrets = InMemorySecretStore()
        let s = source(http, secrets: secrets)
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        let snap = try await wait(s) { $0.health == .signedOut }
        #expect(snap.signInAgain)
        #expect(!snap.signedIn)
        let saved = try #require(try secrets.read(account: MacSettings.easyViewSecretAccount))
        let json = try #require(try JSONSerialization.jsonObject(with: saved) as? [String: Any])
        #expect(json["password"] == nil)
        // nothing asks again by itself
        let count = http.requests.count
        try await Task.sleep(for: .milliseconds(200))
        #expect(http.requests.count == count)
    }

    @Test func aWrongPasswordSavesNothing() async throws {
        let http = FakeEasyViewHTTP { _, _ in Self.refused }
        let secrets = InMemorySecretStore()
        let s = source(http, secrets: secrets)
        await s.set(on: true)
        #expect(await s.connect(email: "me@example.com", password: "no", server: "eu") == .badCredentials)
        #expect(try secrets.read(account: MacSettings.easyViewSecretAccount) == nil)
    }

    @Test func severalPumpsAskWhoseThenReadThePick() async throws {
        let body = try Self.monitor(1)
        let http = FakeEasyViewHTTP { r, _ in
            r.url.path() == EasyView.loginPath ? Self.ok : EasyViewAnswer(status: 200, body: body)
        }
        let s = source(http)
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        let choose = try await wait(s) { $0.health == .choose }
        #expect(choose.people.filter(\.pump).count == 2)
        await s.pick("70003")
        let snap = try await wait(s) { $0.pumpSeq > 0 }
        #expect(snap.name == "Marc")
        #expect(snap.pump?.status?.iob?.units == 1.25)
    }

    /// The account's page listens anew after a sign-in, while no pump of it is read yet: what is missing is still said.
    @Test func whoListensLaterStillHearsThatOneHasToBeChosen() async throws {
        let body = try Self.monitor(1)
        let s = source(
            FakeEasyViewHTTP { r, _ in
                r.url.path() == EasyView.loginPath ? Self.ok : EasyViewAnswer(status: 200, body: body)
            })
        #expect(await s.connect(email: "me@example.com", password: "pw", server: "eu") == .connected)
        for _ in 0..<2 {
            for await now in await s.snapshots() {
                #expect(now.health == .choose && now.people.filter(\.pump).count == 2)
                break
            }
        }
        // chosen: nothing is missing, and nothing is read before somebody says whose it is
        await s.pick("70003")
        for await now in await s.snapshots() {
            #expect(now.health == .off && now.name == "Marc")
            break
        }
    }

    @Test func signingInAgainEndsAPauseOpenAtSignOut() async throws {
        let trace = try Self.monitor(0)
        var doc = try #require(try JSONSerialization.jsonObject(with: trace) as? [String: Any])
        var list = try #require(doc["monitorlist"] as? [[String: Any]])
        var ps = try #require(list[1]["pump_status"] as? [String: Any])
        ps["status"] = 69
        list[1]["pump_status"] = ps
        doc["monitorlist"] = list
        let paused = try JSONSerialization.data(withJSONObject: doc)
        let answer = Mutex(paused)
        let http = FakeEasyViewHTTP { r, _ in
            r.url.path() == EasyView.loginPath ? Self.ok : EasyViewAnswer(status: 200, body: answer.withLock { $0 })
        }
        let s = source(http)
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        let first = try await wait(s) { $0.pumpSeq > 0 }
        #expect(first.pump?.modes.map(\.kind) == [.pause])
        #expect(first.pump?.modes.first?.end == nil)
        await s.signOut()
        // the pause is gone when she signs in again: the first answer ends it
        answer.withLock { $0 = trace }
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        let again = try await wait(s) { $0.pumpSeq > 0 }
        let pause = try #require(again.pump?.modes.first)
        #expect(pause.kind == .pause)
        #expect(pause.end == again.pump?.status?.t)
        await s.signOut()
    }

    /// Two pumps of one account (monitor.json's), Lucía's as `code` says, `later` seconds after the trace.
    static func pumps(lucia code: Int, later: Int = 0) throws -> Data {
        var doc = try #require(try JSONSerialization.jsonObject(with: try monitor(1)) as? [String: Any])
        var list = try #require(doc["monitorlist"] as? [[String: Any]])
        let i = try #require(list.firstIndex { $0["uid"] as? Int == 70002 })
        var ps = try #require(list[i]["pump_status"] as? [String: Any])
        ps["status"] = code
        ps["updateTime"] = try #require(ps["updateTime"] as? Int) + later
        list[i]["pump_status"] = ps
        doc["monitorlist"] = list
        return try JSONSerialization.data(withJSONObject: doc)
    }

    /// Lucía's pump is on a pause when Marc's is picked. His has none, also after a restart; hers ends at her own next answer,
    /// from when it began.
    @Test func aPauseWaitsForItsOwnPumpsNextAnswer() async throws {
        let answer = Mutex(try Self.pumps(lucia: 69))
        let http = FakeEasyViewHTTP { r, _ in
            r.url.path() == EasyView.loginPath ? Self.ok : EasyViewAnswer(status: 200, body: answer.withLock { $0 })
        }
        let url = FileManager.default.temporaryDirectory.appending(path: "easyview-\(UUID().uuidString)/state.json")
        let secrets = InMemorySecretStore()
        func source() -> EasyViewPumpSource {
            EasyViewPumpSource(
                http: http, state: JSONFileStore(url: url), secrets: secrets,
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        }
        let s = source()
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        _ = try await wait(s) { $0.health == .choose }
        await s.pick("70002")
        let lucia = try await wait(s) { $0.picked == "70002" && $0.pump != nil }
        let open = try #require(lucia.pump?.modes.first)
        #expect(open.kind == .pause)
        #expect(open.end == nil)
        await s.pick("70003")
        let marc = try await wait(s) { $0.picked == "70003" && $0.pump != nil }
        #expect(marc.pump?.modes.isEmpty == true)
        // both are on the disk before the app quits
        let his = EasyViewPumpMap.id(email: "me@example.com", uid: "70003")
        for _ in 0..<500 where (try? String(contentsOf: url, encoding: .utf8))?.contains(his) != true {
            try? await Task.sleep(for: .milliseconds(10))
        }
        await s.set(on: false)

        let ended = try Self.pumps(lucia: 32, later: 900)
        answer.withLock { $0 = ended }
        let next = source()
        await next.set(on: true)
        let still = try await wait(next) { $0.picked == "70003" && $0.pump != nil }
        #expect(still.pump?.modes.isEmpty == true)
        await next.pick("70002")
        let again = try await wait(next) { $0.picked == "70002" && $0.pump != nil }
        let pause = try #require(again.pump?.modes.first)
        #expect(again.pump?.modes.count == 1)
        #expect(pause.id == open.id)
        #expect(pause.start == open.start)
        #expect(pause.end == open.start + 900)
        await next.signOut()
    }

    /// 0.23.0 kept one pump's memory alone, by the person's uid. Updated during Lucía's pause, with Marc's pump read first:
    /// the pause isn't his, and it ends at her first answer, from when it began. The old memory is read once: it is gone from
    /// the file at once, and the start after says nothing of that pause.
    @Test func aPauseOpenAtTheUpdateEndsOnce() async throws {
        let body = try Self.pumps(lucia: 32)
        let http = FakeEasyViewHTTP { r, _ in
            r.url.path() == EasyView.loginPath ? Self.ok : EasyViewAnswer(status: 200, body: body)
        }
        let began: Int64 = 1_752_560_000
        let url = FileManager.default.temporaryDirectory.appending(path: "easyview-\(UUID().uuidString)/state.json")
        try FileManager.default.createDirectory(
            at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let old = #"{"memory":{"alarms":{},"modes":{"pause":{"by":"person","since":1752560000}}},"whose":"70002"}"#
        try Data(old.utf8).write(to: url)
        let secrets = InMemorySecretStore()
        func source() -> EasyViewPumpSource {
            EasyViewPumpSource(
                http: http, state: JSONFileStore(url: url), secrets: secrets,
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        }
        func file() -> String { (try? String(contentsOf: url, encoding: .utf8)) ?? "" }
        let hers = EasyViewPumpMap.id(email: "me@example.com", uid: "70002")

        let s = source()
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        _ = try await wait(s) { $0.health == .choose }
        await s.pick("70003")
        let marc = try await wait(s) { $0.picked == "70003" && $0.pump != nil }
        #expect(marc.pump?.modes.isEmpty == true)
        // carried over before anything of his was handed on
        #expect(file().contains(hers))
        #expect(!file().contains("whose"))

        await s.pick("70002")
        let lucia = try await wait(s) { $0.picked == "70002" && $0.pump != nil }
        let pause = try #require(lucia.pump?.modes.first)
        #expect(lucia.pump?.modes.count == 1)
        #expect(pause.kind == .pause)
        #expect(pause.start == began)
        #expect(pause.end == lucia.pump?.status?.t)
        for _ in 0..<500 where file().contains("\(began)") { try? await Task.sleep(for: .milliseconds(10)) }
        #expect(!file().contains("\(began)"))
        await s.set(on: false)

        let next = source()
        await next.set(on: true)
        let again = try await wait(next) { $0.picked == "70002" && $0.pump != nil }
        #expect(again.pump?.modes.isEmpty == true)
        await next.signOut()
    }

    @Test func noAnswerIsUnreachable() async throws {
        let http = FakeEasyViewHTTP { r, _ in r.url.path() == EasyView.loginPath ? Self.ok : nil }
        let s = source(http)
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        _ = try await wait(s) { $0.health == .unreachable }
        await s.network(online: false)
        await s.retry()
        _ = try await wait(s) { $0.health == .offline }
    }

    /// EasyView can ask to wait (429) for longer than a Mac can count: the app goes on, and asks again after the least wait.
    @Test(arguments: [1e19, 1e300, .infinity, .nan, -1e300]) func anAbsurdWaitNeverEndsTheApp(seconds: Double)
        async throws
    {
        let http = FakeEasyViewHTTP { r, _ in
            r.url.path() == EasyView.loginPath
                ? Self.ok : EasyViewAnswer(status: 429, body: Data(), retryAfter: seconds)
        }
        let dir = FileManager.default.temporaryDirectory.appending(path: "easyview-\(UUID().uuidString)")
        let clock = FakeClock()
        // with the sleep it has in the app
        let s = EasyViewPumpSource(
            http: http, state: JSONFileStore(url: dir.appending(path: "state.json")), secrets: InMemorySecretStore(),
            clock: clock)
        OddNumbers.running("EasyView asks to wait \(seconds) s")
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        _ = try await wait(s) { $0.health == .rateLimited }
        try await Task.sleep(for: .milliseconds(100))
        #expect(
            EasyViewPoll.wait(
                outcome: "rateLimited", failures: 1,
                retryAfter: EasyViewAnswer(status: 429, body: Data(), retryAfter: seconds).retryAfter)
                == EasyViewPoll.rateLimitedMin)
        await s.signOut()
    }
}
