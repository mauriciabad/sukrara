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

    /// Ana's pump read, signed out, the app quit; the next run signs in and reads Marc's: the snapshot says another
    /// person (the app drops Ana's rows). Reading Marc again says nothing new.
    @Test func anotherPersonAfterARestartIsSaid() async throws {
        let body = try Self.monitor(1)
        let http = FakeEasyViewHTTP { r, _ in
            r.url.path() == EasyView.loginPath ? Self.ok : EasyViewAnswer(status: 200, body: body)
        }
        let url = FileManager.default.temporaryDirectory.appending(path: "easyview-\(UUID().uuidString)/state.json")
        func source() -> EasyViewPumpSource {
            EasyViewPumpSource(
                http: http, state: JSONFileStore(url: url), secrets: InMemorySecretStore(),
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        }
        let s = source()
        await s.set(on: true)
        _ = await s.connect(email: "me@example.com", password: "pw", server: "eu")
        _ = try await wait(s) { $0.health == .choose }
        await s.pick("70002")
        let ana = try await wait(s) { $0.pumpSeq > 0 }
        #expect(ana.personSeq == 0)
        await s.signOut()
        await s.set(on: false)

        let next = source()
        await next.set(on: true)
        _ = await next.connect(email: "other@example.com", password: "pw", server: "eu")
        _ = try await wait(next) { $0.health == .choose }
        await next.pick("70003")
        let marc = try await wait(next) { $0.pumpSeq > 0 }
        #expect(marc.name == "Marc")
        #expect(marc.personSeq == 1)
        await next.retry()
        let again = try await wait(next) { $0.pumpSeq > 1 }
        #expect(again.personSeq == 1)
        await next.signOut()
        #expect(try await wait(next) { $0.health == .off }.personSeq == 1)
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
}
