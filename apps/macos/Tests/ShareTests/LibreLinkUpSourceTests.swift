// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// The LibreLinkUp source's loop over a fake LibreLinkUp (no network, no real account): sign-in across a region, the
/// token kept, whose glucose, the graph, its health, the person's treatment log.
@Suite(.endsInTime) struct LibreLinkUpSourceTests {
    let clock = FakeClock()
    static let email = "alex@example.com"
    static let password = "synthetic-password"
    static let account = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
    static let ana = "11111111-2222-4333-8444-555555555555"
    static let leo = "66666666-7777-4888-9999-aaaaaaaaaaaa"

    /// LibreLinkUp: one account in region `eu`, whom it follows, each person's glucose.
    final class Server: Sendable {
        let now: @Sendable () -> Date
        /// The people the account follows: (patientId, first name).
        let people = Mutex<[(String, String)]>([])
        /// Overrides: the login's status / body, the graph's status (nil = answer normally).
        let login = Mutex<(Int, String)?>(nil)
        let graphStatus = Mutex<Int?>(nil)
        /// The next graph answers, in order (status, body), before the normal one.
        let graphNext = Mutex<[(Int, String)]>([])
        /// The connections' status (nil = answer normally).
        let connectionsStatus = Mutex<Int?>(nil)
        /// The connections' `data`, as it is (nil = the people).
        let connectionsData = Mutex<String?>(nil)
        /// 401 for the next graph calls (a token that stopped working early).
        let refuseGraphs = Mutex(0)
        let logins = Mutex(0)
        /// The token's lifetime from each login.
        let tokenLife = Mutex<TimeInterval>(3600)

        init(now: @escaping @Sendable () -> Date) { self.now = now }

        static func time(_ t: Date) -> String {
            let f = DateFormatter()
            f.locale = Locale(identifier: "en_US_POSIX")
            f.timeZone = TimeZone(identifier: "UTC")
            f.dateFormat = "M/d/yyyy h:mm:ss a"
            return f.string(from: t)
        }

        func answer(_ r: FakeLibreLinkUpHTTP.Request) -> FakeLibreLinkUpHTTP.Answer? {
            let host = r.url.host() ?? ""
            guard r.url.scheme == "https", host == "api.libreview.io" || host == "api-eu.libreview.io" else {
                return nil
            }
            if r.path == "/llu/auth/login" {
                logins.withLock { $0 += 1 }
                if let (code, body) = login.withLock({ $0 }) { return FakeLibreLinkUpHTTP.json(body, status: code) }
                if host == "api.libreview.io" {
                    return FakeLibreLinkUpHTTP.json(#"{"status":0,"data":{"redirect":true,"region":"eu"}}"#)
                }
                let sent = (try? JSONSerialization.jsonObject(with: r.body ?? Data())) as? [String: String]
                guard sent?["email"] == LibreLinkUpSourceTests.email,
                    sent?["password"] == LibreLinkUpSourceTests.password
                else { return FakeLibreLinkUpHTTP.json(#"{"status":2,"error":{"message":"notAuthenticated"}}"#) }
                let n = logins.withLock { $0 }
                let expires = Int(now().timeIntervalSince1970 + tokenLife.withLock { $0 })
                return FakeLibreLinkUpHTTP.json(
                    #"{"status":0,"data":{"user":{"id":"\#(LibreLinkUpSourceTests.account)"},"authTicket":{"token":"tok-\#(n)","expires":\#(expires),"duration":3600000}}}"#
                )
            }
            guard r.headers["Authorization"]?.hasPrefix("Bearer tok-") == true,
                r.headers["Account-Id"] == LibreLinkUp.sha256(LibreLinkUpSourceTests.account)
            else { return (401, Data(), [:]) }
            if r.path == "/llu/connections" {
                if let status = connectionsStatus.withLock({ $0 }) { return (status, Data("{}".utf8), [:]) }
                if let data = connectionsData.withLock({ $0 }) {
                    return FakeLibreLinkUpHTTP.json(#"{"status":0,"data":\#(data)}"#)
                }
                let list = people.withLock { $0 }.map {
                    #"{"patientId":"\#($0.0)","firstName":"\#($0.1)","lastName":""}"#
                }
                return FakeLibreLinkUpHTTP.json(#"{"status":0,"data":[\#(list.joined(separator: ","))]}"#)
            }
            if r.path.hasPrefix("/llu/connections/"), r.path.hasSuffix("/graph") {
                if refuseGraphs.withLock({ n in
                    defer { n = max(0, n - 1) }
                    return n > 0
                }) {
                    return (401, Data(), [:])
                }
                if let (code, body) = graphNext.withLock({ $0.isEmpty ? nil : $0.removeFirst() }) {
                    return FakeLibreLinkUpHTTP.json(body, status: code)
                }
                if let status = graphStatus.withLock({ $0 }) { return (status, Data("{}".utf8), [:]) }
                let id = r.path.split(separator: "/")[2]
                guard let who = people.withLock({ $0 }).first(where: { $0.0 == id }) else { return (403, Data(), [:]) }
                let t = now()
                // Leo's glucose runs 50 higher: whose readings these are shows in the values
                let base = who.1 == "Leo" ? 150.0 : 100
                let points = [300.0, 600, 900].map { ago in
                    #"{"FactoryTimestamp":"\#(Self.time(t - ago))","ValueInMgPerDl":\#(Int(base + ago / 60))}"#
                }
                let body = #"""
                    {"status":0,"data":{"connection":{"patientId":"\#(id)","firstName":"\#(who.1)","lastName":"Example",
                    "sensor":{"sn":"0D00ABC123","a":\#(Int(t.timeIntervalSince1970 - 86_400))},
                    "glucoseMeasurement":{"FactoryTimestamp":"\#(Self.time(t - 50))","ValueInMgPerDl":\#(Int(base) + 12),"TrendArrow":4}},
                    "graphData":[\#(points.joined(separator: ","))]}}
                    """#
                return FakeLibreLinkUpHTTP.json(body)
            }
            return (404, Data(), [:])
        }
    }

    /// Every wait the loop asked for, in order.
    final class Waits: Sendable {
        let list = Mutex<[Double]>([])
    }

    struct Rig {
        let source: LibreLinkUpSource
        let http: FakeLibreLinkUpHTTP
        let secrets: InMemorySecretStore
        let waits: Waits
        let dir: URL
        var kept: URL { dir.appending(path: "kept") }
    }

    func rig(_ server: Server, offline: Bool = false, status: FakeLibreLinkUpHTTP? = nil) -> Rig {
        let http = FakeLibreLinkUpHTTP(unanswered: offline ? URLError(.notConnectedToInternet) : URLError(.timedOut)) {
            offline ? nil : server.answer($0)
        }
        let dir = FileManager.default.temporaryDirectory.appending(path: "llu-test-\(UUID().uuidString)")
        let secrets = InMemorySecretStore()
        let waits = Waits()
        let source = LibreLinkUpSource(
            http: http, directory: dir, kept: dir.appending(path: "kept"), secrets: secrets, clock: clock,
            sleep: { s in
                waits.list.withLock { $0.append(s) }
                try await Task.sleep(for: .seconds(3600))
            }, status: status)
        return Rig(source: source, http: http, secrets: secrets, waits: waits, dir: dir)
    }

    func server() -> Server {
        let clock = self.clock
        return Server(now: { clock.now })
    }

    /// Whether `ok` holds within 5 s.
    func eventually(_ ok: () -> Bool) async -> Bool {
        for _ in 0..<500 {
            if ok() { return true }
            try? await Task.sleep(for: .milliseconds(10))
        }
        return ok()
    }

    /// The first snapshot that satisfies `ok` (nil after 5 s).
    func wait(_ source: LibreLinkUpSource, _ ok: @escaping @Sendable (LibreLinkUpSnapshot) -> Bool) async
        -> LibreLinkUpSnapshot?
    {
        await withTaskGroup(of: LibreLinkUpSnapshot?.self) { group in
            group.addTask {
                for await s in await source.snapshots() where ok(s) { return s }
                return nil
            }
            group.addTask {
                try? await Task.sleep(for: .seconds(5))
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    @Test func signsInInItsRegionAndReadsTheLiveReadingAndTheGraphsGaps() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.account, "Alex")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        // the only connection is picked, the account's own included (the Mac doesn't ask whose glucose)
        let result = await r.source.connect(email: " \(Self.email) ", password: Self.password)
        #expect(result == .connected(people: [.init(id: Self.account, name: "Alex")], picked: Self.account))
        await r.source.set(LibreLinkUpConfig(patient: Self.account))
        let snap = try #require(await wait(r.source) { $0.monitoring })
        // the live reading with its arrow; the graph's points at 5, 10 and 15 min (none within 2 min of the live one)
        #expect(snap.readings.map(\.mgdl) == [115, 110, 105, 112])
        #expect(snap.readings.last?.sensorRate == 1.5)
        #expect(snap.health(at: clock.now) == .live)
        #expect(snap.email == Self.email && !snap.signInAgain)
        #expect(snap.name == "Alex Example" && snap.firstName == "Alex")
        #expect(snap.sensor?.serial == "0D00ABC123")
        // every call: https to LibreView's hosts, the product and version, the account's id hashed
        #expect(
            r.http.requests.allSatisfy { $0.url.scheme == "https" && $0.url.host()?.hasSuffix("libreview.io") == true })
        #expect(
            r.http.requests.allSatisfy { $0.headers["product"] == "llu.android" && $0.headers["version"] == "4.17.0" })
        let graph = try #require(r.http.requests.last { $0.path.hasSuffix("/graph") })
        #expect(graph.url.host() == "api-eu.libreview.io")
        #expect(graph.headers["Account-Id"] == LibreLinkUp.sha256(Self.account))
        // the account (with its password and token) lives only in the Keychain item
        #expect(r.secrets.read(account: MacSettings.libreLinkUpSecretAccount) != nil)
        await r.source.set(nil)
    }

    /// An answer Sukrara can't read is no answer: not that no one shares, that the person stopped or that there is no glucose
    /// (#384).
    @Test func anAnswerThatCantBeReadIsNoAnswer() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        s.connectionsData.withLock { $0 = #"{"0":{"patientId":"\#(Self.ana)"}}"# }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        #expect(await r.source.connect(email: Self.email, password: Self.password) == .unreachable)
        s.connectionsData.withLock { $0 = nil }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        let read = try #require(await wait(r.source) { $0.monitoring })
        // the graph
        s.graphNext.withLock { $0 = [(200, #"{"status":0,"data":[]}"#)] }
        await r.source.retry()
        let graph = try #require(await wait(r.source) { $0.outcome != .ok })
        #expect(graph.outcome == .server && graph.health(at: clock.now) == .unreachable)
        #expect(graph.readings == read.readings)
        await r.source.retry()
        _ = try #require(await wait(r.source) { $0.outcome == .ok })
        // whom the account follows, asked again
        s.connectionsData.withLock { $0 = #"[{"id":"c-1"}]"# }
        clock.advance(by: LluPoll.connectionsEvery + 1)
        await r.source.retry()
        let people = try #require(await wait(r.source) { $0.outcome != .ok })
        #expect(people.outcome == .server && people.people.map(\.id) == [Self.ana])
        await r.source.set(nil)
    }

    @Test func theNextCallIsTimedToTheNextReading() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(r.source) { $0.monitoring })
        // the live reading is 50 s old: the next is due in 10 s, too soon (45 s at least), so 8 s after the one after
        #expect(await eventually { r.waits.list.withLock { $0.last } == 78 })
        await r.source.set(nil)
    }

    @Test func theTokenIsKeptUntilItNearsItsEndAndAnEarlyRefusalSignsInOnce() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        #expect(
            await r.source.connect(email: Self.email, password: Self.password)
                == .connected(people: [.init(id: Self.ana, name: "Ana")], picked: Self.ana))
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = await wait(r.source) { $0.monitoring }
        let first = s.logins.withLock { $0 }  // the global host, then the region's
        #expect(first == 2)
        for _ in 0..<3 {
            await r.source.retry()
            _ = await wait(r.source) { $0.monitoring }
        }
        #expect(s.logins.withLock { $0 } == first)
        // 5 min before it expires: a new sign-in, at the region's host directly
        clock.advance(by: 3600 - 299)
        await r.source.retry()
        // the whole round, not only its sign-in: a retry on top of it would drop the new token and sign in once more
        let renewed = clock.now
        #expect(await wait(r.source) { $0.lastAnswer == renewed } != nil)
        #expect(s.logins.withLock { $0 } == first + 1)
        // refused before its time: one new sign-in, then the same call again
        s.refuseGraphs.withLock { $0 = 1 }
        await r.source.retry()
        #expect(await eventually { s.logins.withLock { $0 } == first + 2 })
        #expect(await wait(r.source) { $0.outcome == .ok } != nil)
        await r.source.set(nil)
    }

    @Test func aRefusedPasswordIsNeverRetriedByItself() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        #expect(await r.source.connect(email: Self.email, password: "wrong") == .badCredentials)
        #expect(r.secrets.read(account: MacSettings.libreLinkUpSecretAccount) == nil)  // nothing saved
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = await wait(r.source) { $0.monitoring }
        // the password changed in LibreLinkUp: the token ends, the saved password is refused once and forgotten
        s.login.withLock { $0 = (200, #"{"status":2}"#) }
        clock.advance(by: 3600)
        await r.source.retry()
        let out = try #require(await wait(r.source) { $0.signInAgain })
        #expect(out.health(at: clock.now) == .signedOut)
        #expect(out.email == Self.email)  // kept for the form
        let logins = s.logins.withLock { $0 }
        try await Task.sleep(for: .milliseconds(200))
        #expect(s.logins.withLock { $0 } == logins)
        await r.source.set(nil)
    }

    @Test func termsNoOneSharedAndSeveralPeopleAreTheirOwnAnswers() async throws {
        let s = server()
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        #expect(await r.source.connect(email: Self.email, password: Self.password) == .noOne)
        s.people.withLock { $0 = [(Self.ana, "Ana"), (Self.leo, "Leo")] }
        #expect(
            await r.source.recheck(saved: nil)
                == .connected(
                    people: [.init(id: Self.ana, name: "Ana"), .init(id: Self.leo, name: "Leo")], picked: nil))
        // a pick that's still shared is kept
        #expect(
            await r.source.recheck(saved: Self.leo)
                == .connected(
                    people: [.init(id: Self.ana, name: "Ana"), .init(id: Self.leo, name: "Leo")], picked: Self.leo))
        s.login.withLock { $0 = (200, #"{"status":4,"data":{"step":{"type":"tou"}}}"#) }
        #expect(await r.source.connect(email: Self.email, password: Self.password) == .terms)
        s.login.withLock { $0 = (429, #"{"status":429,"data":{"data":{"lockout":300}}}"#) }
        #expect(await r.source.connect(email: Self.email, password: Self.password) == .rateLimited)
        s.login.withLock { $0 = (404, "{}") }
        #expect(await r.source.connect(email: Self.email, password: Self.password) == .stopped)
    }

    @Test func noNetworkIsOffline() async throws {
        let r = rig(server(), offline: true)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        #expect(await r.source.connect(email: Self.email, password: Self.password) == .offline)
    }

    @Test func aPersonWhoStoppedSharingIsNotSharedAndARateLimitWaitsTenMinutes() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.leo))
        let gone = try #require(await wait(r.source) { $0.outcome != nil })
        #expect(gone.health(at: clock.now) == .notShared)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        s.graphStatus.withLock { $0 = 429 }
        let waiting = try #require(await wait(r.source) { $0.outcome == .rateLimited })
        #expect(waiting.health(at: clock.now) == .rateLimited)
        #expect(await eventually { r.waits.list.withLock { $0.last } == 600 })
        await r.source.set(nil)
    }

    @Test func aVersionLibreLinkUpAsksForIsSentOnceAndKept() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        s.login.withLock { $0 = (403, #"{"status":920,"data":{"minimumVersion":"4.18.0"}}"#) }
        #expect(await r.source.connect(email: Self.email, password: Self.password) == .stopped)
        #expect(r.http.requests.map { $0.headers["version"] } == ["4.17.0", "4.18.0"])
    }

    static let tooOld = #"{"status":920,"data":{"minimumVersion":"4.18.0"}}"#

    func graphs(_ r: Rig) -> [FakeLibreLinkUpHTTP.Request] { r.http.requests.filter { $0.path.hasSuffix("/graph") } }

    @Test func aVersionAskedForOnACallIsSentFromThenOnThroughASignInAndARestart() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        s.graphNext.withLock { $0 = [(403, Self.tooOld)] }
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        // not "stopped": the version asked for, the same call once more, the readings in
        let snap = try #require(await wait(r.source) { $0.monitoring })
        #expect(snap.health(at: clock.now) == .live)
        #expect(graphs(r).map { $0.headers["version"] } == ["4.17.0", "4.18.0"])
        #expect(s.logins.withLock { $0 } == 2)  // the token still works: no sign-in for a version
        // kept with the account in the Keychain
        let item = try #require(r.secrets.read(account: MacSettings.libreLinkUpSecretAccount))
        let saved = try JSONSerialization.jsonObject(with: item) as? [String: Any]
        #expect(saved?["version"] as? String == "4.18.0")
        await r.source.set(nil)
        // a restart (a new source over the same Keychain) sends it from its first call
        let restarted = LibreLinkUpSource(
            http: r.http, directory: r.dir, kept: r.kept, secrets: r.secrets, clock: clock,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        let before = r.http.requests.count
        await restarted.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(restarted) { $0.monitoring })
        #expect(r.http.requests.dropFirst(before).allSatisfy { $0.headers["version"] == "4.18.0" })
        // the token ends: the new sign-in sends it, and keeps it
        clock.advance(by: 3600)
        await restarted.retry()
        #expect(await eventually { s.logins.withLock { $0 } == 3 })
        #expect(r.http.requests.last { $0.path == "/llu/auth/login" }?.headers["version"] == "4.18.0")
        #expect(await wait(restarted) { $0.lastAnswer == clock.now } != nil)
        let again = try #require(r.secrets.read(account: MacSettings.libreLinkUpSecretAccount))
        #expect((try JSONSerialization.jsonObject(with: again) as? [String: Any])?["version"] as? String == "4.18.0")
        await restarted.set(nil)
    }

    @Test func aVersionRefusedAgainStopsAndIsAskedOnlyOnce() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        s.graphNext.withLock { $0 = [(403, Self.tooOld), (403, Self.tooOld)] }
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        let stopped = try #require(await wait(r.source) { $0.outcome != nil })
        #expect(stopped.health(at: clock.now) == .stopped)
        #expect(graphs(r).count == 2)
        #expect(await eventually { r.waits.list.withLock { $0.last } == LluPoll.retired })
        await r.source.set(nil)
    }

    @Test func aMinimumThatIsntAVersionNeverReachesAHeader() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        s.graphNext.withLock { $0 = [(403, #"{"status":920,"data":{"minimumVersion":"4.18.0\r\nX-Injected: 1"}}"#)] }
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(r.source) { $0.outcome != nil })
        #expect(r.http.requests.allSatisfy { $0.headers["version"] == "4.17.0" })
        await r.source.set(nil)
    }

    @Test func thePersonPickedStopsSharingAndItSaysSoAtOnce() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana"), (Self.leo, "Leo")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(r.source) { $0.monitoring })
        // Ana's invite was removed in the Libre app: LibreLinkUp refuses her graph; Leo still shares
        s.people.withLock { $0 = [(Self.leo, "Leo")] }
        await r.source.retry()
        // whom the account follows is read at once: not "stopped" for an hour
        let gone = try #require(await wait(r.source) { $0.outcome != .ok })
        #expect(gone.health(at: clock.now) == .notShared)
        #expect(gone.people == [LluPerson(id: Self.leo, name: "Leo")])
        await r.source.set(nil)
    }

    @Test func askedToWaitNothingCallsBeforeTheTimeButASignInDoes() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(r.source) { $0.monitoring })
        s.graphStatus.withLock { $0 = 429 }
        await r.source.retry()
        _ = try #require(await wait(r.source) { $0.outcome == .rateLimited })
        let calls = r.http.requests.count
        // Try Again, the network back, Try Again on the people, the person picked again: none calls LibreLinkUp
        await r.source.retry()
        await r.source.network(online: false)
        await r.source.network(online: true)
        #expect(await r.source.recheck(saved: Self.ana) == .rateLimited)
        await r.source.set(nil)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        #expect(await wait(r.source) { $0.running }?.health(at: clock.now) == .rateLimited)
        try await Task.sleep(for: .milliseconds(200))
        #expect(r.http.requests.count == calls)
        // the time LibreLinkUp gave is up: Try Again asks
        clock.advance(by: 601)
        s.graphStatus.withLock { $0 = nil }
        await r.source.retry()
        #expect(await wait(r.source) { $0.outcome == .ok } != nil)
        // asked to wait again: a sign-in the person makes ends the wait
        s.graphStatus.withLock { $0 = 429 }
        await r.source.retry()
        _ = try #require(await wait(r.source) { $0.outcome == .rateLimited })
        s.graphStatus.withLock { $0 = nil }
        let graphsBefore = graphs(r).count
        #expect(
            await r.source.connect(email: Self.email, password: Self.password)
                == .connected(people: [.init(id: Self.ana, name: "Ana")], picked: Self.ana))
        #expect(await eventually { graphs(r).count == graphsBefore + 1 })
        await r.source.set(nil)
    }

    @Test func aSignInOrAPickAsksForTheGraphOnce() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana"), (Self.account, "Alex")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(r.source) { $0.monitoring })
        // signing in again to read the same person: one graph call, no connections call (the sign-in read them)
        var before = r.http.requests.count
        _ = await r.source.connect(email: Self.email, password: Self.password)
        #expect(await eventually { graphs(r).count == 2 })
        try await Task.sleep(for: .milliseconds(200))
        #expect(graphs(r).count == 2)
        #expect(r.http.requests.dropFirst(before).filter { $0.path == "/llu/connections" }.count == 1)
        // a sign-in, then another person picked (the account itself): the new pick's one call. The sign-in reads Ana on
        // at once (she is still the pick), so her one call goes out when its loop runs before the pick arrives: a race
        // the test can't order (this expected none, and failed now and then)
        before = graphs(r).count
        #expect(
            await r.source.connect(email: Self.email, password: Self.password)
                == .connected(
                    people: [.init(id: Self.ana, name: "Ana"), .init(id: Self.account, name: "Alex")],
                    picked: Self.ana))
        await r.source.set(LibreLinkUpConfig(patient: Self.account))
        _ = try #require(await wait(r.source) { $0.patient == Self.account && $0.monitoring })
        try await Task.sleep(for: .milliseconds(200))
        let picked = graphs(r).dropFirst(before).map(\.path)
        #expect(picked.filter { $0 == LibreLinkUp.graphPath(Self.account) }.count == 1)
        #expect(
            picked.allSatisfy { [LibreLinkUp.graphPath(Self.account), LibreLinkUp.graphPath(Self.ana)].contains($0) })
        #expect(picked.filter { $0 == LibreLinkUp.graphPath(Self.ana) }.count <= 1)
        // Try Again whose people call fails: no graph call after it
        s.connectionsStatus.withLock { $0 = 503 }
        before = graphs(r).count
        #expect(await r.source.recheck(saved: Self.account) == .unreachable)
        try await Task.sleep(for: .milliseconds(200))
        #expect(graphs(r).count == before)
        await r.source.set(nil)
    }

    /// Add Treatment while rounds read LibreLinkUp: every entry stays (a round used to save the log it had read before
    /// the write, which dropped it).
    @Test func treatmentsWrittenDuringRoundsAreKept() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = try #require(await wait(r.source) { $0.monitoring })
        let at = Int64(clock.now.timeIntervalSince1970) - 600
        let notes = (0..<30).map {
            Treatment(id: UUID().uuidString.lowercased(), k: .note, a: 0, t: at + Int64($0), n: "n\($0)", u: 1, o: .mac)
        }
        await withTaskGroup(of: Void.self) { group in
            for note in notes {
                group.addTask { _ = await r.source.write(note) }
                group.addTask { await r.source.retry() }
            }
        }
        let ids = Set(notes.map(\.id))
        #expect(await wait(r.source) { ids.isSubset(of: Set($0.treatments.map(\.id))) } != nil)
        await r.source.set(nil)
    }

    /// #315: an entry the Mac can't store (a full disk) is never shown as logged; stored once it can be.
    @Test func anEntryThatCantBeStoredIsntLogged() async throws {
        let r = rig(server())
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = await wait(r.source) { $0.monitoring }
        let change = Treatment(
            id: UUID().uuidString.lowercased(), k: .site, a: 0, t: Int64(clock.now.timeIntervalSince1970),
            u: Int64(clock.now.timeIntervalSince1970 * 1000), o: .mac, st: "extended", sd: 7)
        let file = KeptHistory.folder(KeptHistory.id(.libreLinkUp, Self.ana), in: r.kept).appending(path: "state.json")
        // a folder in the file's place: every write fails, as on a full disk
        try? FileManager.default.removeItem(at: file)
        try FileManager.default.createDirectory(
            at: file.appending(path: "in-the-way"), withIntermediateDirectories: true)
        #expect(await !r.source.write(change))
        var snapshots = await r.source.snapshots().makeAsyncIterator()
        #expect(await snapshots.next()?.treatments.isEmpty == true)
        try FileManager.default.removeItem(at: file)
        #expect(await r.source.write(change))
        #expect(await wait(r.source) { $0.treatments.map(\.id) == [change.id] } != nil)
    }

    @Test func anotherPersonIsKeptApartAndSigningOutKeepsTheReadings() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana"), (Self.leo, "Leo")] }
        let r = rig(s)
        let kept = r.kept
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        _ = await wait(r.source) { $0.monitoring }
        let carbs = Treatment(
            id: UUID().uuidString.lowercased(), k: .carbs, a: 30, t: Int64(clock.now.timeIntervalSince1970), n: "",
            u: Int64(clock.now.timeIntervalSince1970 * 1000), o: .phone)
        #expect(await r.source.write(carbs))
        let logged = try #require(await wait(r.source) { $0.treatments.count == 1 })
        #expect(logged.treatments.first?.o == .mac)
        // sign out: the account goes, Ana's readings and log stay
        await r.source.signOut()
        let out = try #require(await wait(r.source) { $0.email.isEmpty })
        #expect(!out.running && out.treatments.count == 1)
        #expect(r.secrets.read(account: MacSettings.libreLinkUpSecretAccount) == nil)
        #expect(await !r.source.readings(since: .distantPast).isEmpty)
        #expect(await !r.source.write(carbs))  // off: nothing logged
        // Leo has his own history; Ana's stays in hers (two people's data never mix, none is lost)
        let ana = await r.source.readings(since: .distantPast)
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.leo))
        let leo = try #require(await wait(r.source) { $0.patient == Self.leo && $0.monitoring })
        #expect(leo.treatments.isEmpty)
        #expect(leo.readings.allSatisfy { $0.mgdl >= 150 })
        #expect(await r.source.readings(since: .distantPast).allSatisfy { $0.mgdl >= 150 })
        let anaID = KeptHistory.id(.libreLinkUp, Self.ana)
        #expect(KeptHistory.notShown(with: KeptHistory.id(.libreLinkUp, Self.leo), in: kept).map(\.id) == [anaID])
        #expect(KeptHistory.info(anaID, in: kept)?.name?.hasPrefix("Ana") == true)
        #expect(await KeptHistory.readings(anaID, in: kept) == ana)
        #expect(await KeptHistory.treatments(try #require(KeptHistory.info(anaID, in: kept)), in: kept).count == 1)
        // Ana again: hers are there, and Leo's stay in his
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        let back = try #require(await wait(r.source) { $0.patient == Self.ana && $0.monitoring })
        #expect(back.treatments.map(\.id) == [carbs.id])
        #expect(await r.source.readings(since: .distantPast).allSatisfy { $0.mgdl < 150 })
        #expect(KeptHistory.notShown(with: anaID, in: kept).map(\.id) == [KeptHistory.id(.libreLinkUp, Self.leo)])
        await r.source.set(nil)
        // signed out while another source is read (Also saved on this Mac): it reads nobody's
        await r.source.signOut()
        #expect(Set(KeptHistory.list(in: kept).map(\.id)) == [anaID, KeptHistory.id(.libreLinkUp, Self.leo)])
        #expect(await r.source.readings(since: .distantPast).isEmpty)
    }

    /// #426: whom it read couldn't be read when Sukrara started, and was signed out later: they don't come back.
    @Test func signedOutAfterItCouldntBeReadStaysSignedOut() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.ana, "Ana"), (Self.leo, "Leo")] }
        let r = rig(s)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.ana))
        #expect(await wait(r.source) { $0.monitoring } != nil)
        await r.source.set(nil)
        func again() -> LibreLinkUpSource {
            LibreLinkUpSource(
                http: r.http, directory: r.dir, kept: r.kept, secrets: r.secrets, clock: clock,
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        }
        let file = r.dir.appending(path: "reads.json").path
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: file)
        let source = again()
        #expect(await wait(source) { $0.patient.isEmpty } != nil)
        try FileManager.default.setAttributes([.posixPermissions: 0o644], ofItemAtPath: file)
        clock.advance(by: 60)
        await source.signOut()
        #expect(await wait(again()) { _ in true }?.patient == "")
    }

    /// LibreView's maintenance (docs/45): the region answers HTTP 911; the source says `maintenance` (not an error),
    /// keeps the account, asks Abbott's status page at once for the window's end (no account sent), and the first
    /// normal answer ends it.
    @Test func libreViewMaintenanceIsAWaitWithItsEndFromTheStatusPage() async throws {
        let s = server()
        s.people.withLock { $0 = [(Self.account, "Alex")] }
        let iso = ISO8601DateFormatter()
        let end = clock.now.addingTimeInterval(1800)
        let page = #"""
            {"components":[{"id":"g1","name":"LibreLinkUp Mobile App","group":true},
            {"id":"c1","name":"Europe, Middle East, Africa","group":false,"group_id":"g1"}],
            "scheduled_maintenances":[{"name":"EMEA","status":"in_progress",
            "scheduled_for":"\#(iso.string(from: clock.now - 1800))","scheduled_until":"\#(iso.string(from: end))",
            "components":[{"id":"c1","name":"Europe, Middle East, Africa","group_id":"g1"}]},
            {"name":"EU later","status":"scheduled",
            "scheduled_for":"\#(iso.string(from: clock.now + 86_400))","scheduled_until":"\#(iso.string(from: clock.now + 90_000))",
            "components":[{"id":"c1","name":"Europe, Middle East, Africa","group_id":"g1"}]}]}
            """#
        let status = FakeLibreLinkUpHTTP(unanswered: URLError(.timedOut)) { r in
            r.url.host() == "status.freestyle.abbott" ? FakeLibreLinkUpHTTP.json(page) : nil
        }
        let r = rig(s, status: status)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        _ = await r.source.connect(email: Self.email, password: Self.password)
        await r.source.set(LibreLinkUpConfig(patient: Self.account))
        _ = try #require(await wait(r.source) { $0.monitoring })
        s.graphNext.withLock { $0 = [(911, #"{"status":911}"#)] }
        await r.source.retry()
        let snap = try #require(await wait(r.source) { $0.outcome == .maintenance && !$0.windows.isEmpty })
        #expect(snap.health(at: clock.now) == .maintenance)
        #expect(snap.maintenanceUntil(at: clock.now) == end)
        #expect(snap.upcoming(at: clock.now)?.start == clock.now + 86_400)
        // nothing about the account changes
        #expect(snap.email == Self.email && !snap.signInAgain)
        // the status page: GET over https, never the token or the account
        let asked = try #require(status.requests.first)
        #expect(asked.url.absoluteString == LibreViewStatus.url.absoluteString)
        #expect(asked.headers["Authorization"] == nil && asked.headers["Account-Id"] == nil)
        // gently: the failures' backoff (the window's end is further than a minute away)
        #expect(await eventually { r.waits.list.withLock { $0.last } == 60 })
        // the first normal answer ends it
        await r.source.retry()
        let back = try #require(await wait(r.source) { $0.outcome == .ok })
        #expect(back.health(at: clock.now) == .live)
        await r.source.set(nil)
    }
}
