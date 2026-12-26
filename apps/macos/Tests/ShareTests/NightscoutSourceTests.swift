// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// The Nightscout source's loop over a fake site (no network): sign-in, glucose, health and treatments both ways.
@Suite(.endsInTime) struct NightscoutSourceTests {
    let clock = FakeClock()
    static let site = "https://ns.example.org"
    static let token = "sukrara-0123456789abcdef"

    /// A site with `entries` (newest first), `treatments` documents and what it does with writes.
    final class Site: Sendable {
        /// JSON arrays (Data: what a Mutex can hold across isolation).
        let entriesJSON = Mutex(Data("[]".utf8))
        let treatmentsJSON = Mutex(Data("[]".utf8))
        let deviceStatusJSON = Mutex(Data("[]".utf8))

        var entries: [[String: Any]] {
            get { Self.list(entriesJSON.withLock { $0 }) }
            set { let d = json(newValue); entriesJSON.withLock { $0 = d } }
        }
        var treatments: [[String: Any]] {
            get { Self.list(treatmentsJSON.withLock { $0 }) }
            set { let d = json(newValue); treatmentsJSON.withLock { $0 = d } }
        }

        static func list(_ d: Data) -> [[String: Any]] {
            (try? JSONSerialization.jsonObject(with: d)) as? [[String: Any]] ?? []
        }
        /// The site's clock, epoch s.
        let clock = Mutex<@Sendable () -> TimeInterval>({ 1_800_000_000 })
        /// The question by identifier gets a page that isn't JSON, with status 200 (a proxy's).
        let errorPage = Mutex(false)

        /// An id as MongoDB makes one: the second it is made comes first.
        func objectId(at t: TimeInterval? = nil) -> String {
            let made = Int64(t ?? clock.withLock { $0 }())
            return String(made, radix: 16) + UUID().uuidString.lowercased().replacing("-", with: "").prefix(16)
        }

        /// The status every write gets (200, or 403 for a token that can only read).
        let writes = Mutex(200)
        /// The status entries get (200, 401, 429…).
        let entriesStatus = Mutex(200)
        /// How many times a JWT was handed out.
        let jwts = Mutex(0)
        /// Entries answer every 5 minutes of the asked range (`$gte` to `$lt` or `nowMs`), newest first, `count` at most.
        let ranged = Mutex(false)
        let nowMs = Mutex(0.0)
        /// The site's first reading (ms): ranged entries stop there.
        let oldestMs = Mutex(0.0)
        /// The status a read-back page (an upper `$lt`) gets.
        let pullStatus = Mutex(200)

        func rangedEntries(_ r: FakeNightscoutHTTP.Request) -> Data {
            let count = Int(r.query("count") ?? "") ?? 10
            let gte = Double(r.query("find[date][$gte]") ?? "") ?? 0
            let lt = Double(r.query("find[date][$lt]") ?? "") ?? (nowMs.withLock { $0 } + 1)
            var t = floor((lt - 1) / 300_000) * 300_000
            var out: [[String: Any]] = []
            let first = max(gte, oldestMs.withLock { $0 })
            while t >= first && out.count < count {
                out.append(["type": "sgv", "sgv": 120, "date": t, "device": "xDrip-DexcomG7"])
                t -= 300_000
            }
            return json(out)
        }

        func json(_ any: Any) -> Data { (try? JSONSerialization.data(withJSONObject: any)) ?? Data() }

        func answer(_ r: FakeNightscoutHTTP.Request) -> FakeNightscoutHTTP.Answer? {
            guard r.url.host() == "ns.example.org" else { return nil }
            // two more sites of the same server, each under its own path
            let path =
                ["/leo", "/new"].first { r.path.hasPrefix($0 + "/") }.map { String(r.path.dropFirst($0.count)) }
                ?? r.path
            if path.hasPrefix("/api/v2/authorization/request/") {
                guard path.hasSuffix(NightscoutSourceTests.token) else { return (401, Data(), [:]) }
                let n = jwts.withLock {
                    $0 += 1; return $0
                }
                return (200, json(["token": "jwt-\(n)", "exp": 1_900_000_000]), [:])
            }
            let signed =
                r.headers["Authorization"]?.hasPrefix("Bearer jwt-") == true
                || r.headers["api-secret"] == NightscoutApi.secretHeaders("long-api-secret")["api-secret"]
            guard signed else { return (401, Data(), [:]) }
            switch (r.method, path) {
            case ("GET", "/api/v1/entries/sgv.json") where r.query("find[date][$lt]") != nil:
                let status = pullStatus.withLock { $0 }
                guard status == 200 else { return (status, Data(), [:]) }
                return (200, ranged.withLock { $0 } ? rangedEntries(r) : entriesJSON.withLock { $0 }, [:])
            case ("GET", "/api/v1/entries/sgv.json") where ranged.withLock({ $0 }):
                return (200, rangedEntries(r), [:])
            case ("GET", "/api/v1/entries/sgv.json"):
                let status = entriesStatus.withLock { $0 }
                guard status == 200 else { return (status, Data(), status == 429 ? ["Retry-After": "600"] : [:]) }
                return (200, entriesJSON.withLock { $0 }, [:])
            case ("GET", "/api/v1/devicestatus.json"):
                return (200, deviceStatusJSON.withLock { $0 }, [:])
            case ("GET", "/api/v1/treatments.json"):
                if let event = r.query("find[eventType]") {
                    let newest = treatments.filter { $0["eventType"] as? String == event }.suffix(1)
                    return (200, json(Array(newest)), [:])
                }
                if errorPage.withLock({ $0 }), r.query("find[identifier]") != nil {
                    return (200, Data("<html>Application error</html>".utf8), [:])
                }
                // as the real one: from the time asked for (four days without one), the newest first, no more than `count`
                let since =
                    r.query("find[created_at][$gte]") ?? NightscoutTime.iso(clock.withLock { $0 }() - 4 * 86_400)
                func at(_ d: [String: Any]) -> String { d["created_at"] as? String ?? "~" }
                var found = treatments.filter { at($0) >= since }.sorted { at($0) > at($1) }
                if let id = r.query("find[identifier]") { found.removeAll { $0["identifier"] as? String != id } }
                return (200, json(Array(found.prefix(r.query("count").flatMap(Int.init) ?? 1000))), [:])
            case ("POST", "/api/v1/treatments"):
                let status = writes.withLock { $0 }
                guard status == 200 else { return (status, Data(), [:]) }
                let docs = (try? JSONSerialization.jsonObject(with: r.body ?? Data())) as? [[String: Any]] ?? []
                var list = treatments
                for var d in docs {
                    // the real one replaces the document with the same identifier (from 15.0.7)
                    let had = list.firstIndex { $0["identifier"] as? String == d["identifier"] as? String }
                    d["_id"] = had.flatMap { list[$0]["_id"] } ?? objectId()
                    if let had { list[had] = d } else { list.append(d) }
                }
                treatments = list
                return (200, Data("[]".utf8), [:])
            case ("DELETE", _) where path.hasPrefix("/api/v1/treatments/"):
                let status = writes.withLock { $0 }
                guard status == 200 else { return (status, Data(), [:]) }
                let id = String(path.dropFirst("/api/v1/treatments/".count))
                treatments = treatments.filter { $0["_id"] as? String != id }
                return (200, Data(), [:])
            default: return (404, Data(), [:])
            }
        }
    }

    func entry(_ ago: TimeInterval, _ sgv: Int, device: String = "xDrip-DexcomG7") -> [String: Any] {
        ["type": "sgv", "sgv": sgv, "date": (clock.now.timeIntervalSince1970 - ago) * 1000, "device": device]
    }

    struct Rig {
        let source: NightscoutSource
        let http: FakeNightscoutHTTP
        let dir: URL
        /// Each pause between two read-back pages (s), taken at once.
        let pauses: Pauses
        var kept: URL { dir.appending(path: "kept") }

        /// The site's own log, as on the disk.
        func state(_ site: String) throws -> NightscoutState {
            let folder = KeptHistory.folder(KeptHistory.id(.nightscout, site), in: kept)
            return try JSONDecoder().decode(
                NightscoutState.self, from: Data(contentsOf: folder.appending(path: "state.json")))
        }
    }

    final class Pauses: Sendable {
        let taken = Mutex<[Double]>([])
        /// The pause (counted in `taken`) the read-back waits at until `go()`: a test acts between two pages whatever
        /// the machine's speed (a slow page or a delay let a busy CI runner read on past the point a test stopped at).
        let holdAt = Mutex(0)
        private let gate = AsyncStream<Void>.makeStream()

        func take(_ s: Double) async {
            let n = taken.withLock {
                $0.append(s)
                return $0.count
            }
            guard n == holdAt.withLock({ $0 }) else { return }
            for await _ in gate.stream { break }
        }

        func go() { gate.continuation.yield() }
    }

    func rig(_ site: Site, offline: Bool = false) -> Rig {
        let http = FakeNightscoutHTTP(unanswered: offline ? URLError(.notConnectedToInternet) : URLError(.timedOut)) {
            offline ? nil : site.answer($0)
        }
        let dir = FileManager.default.temporaryDirectory.appending(path: "ns-test-\(UUID().uuidString)")
        let pauses = Pauses()
        let source = NightscoutSource(
            http: http, kept: dir.appending(path: "kept"), clock: clock,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) },
            pause: { s in await pauses.take(s) })
        return Rig(source: source, http: http, dir: dir, pauses: pauses)
    }

    /// The first snapshot that satisfies `ok` (nil after 15 s: a busy CI runner).
    func wait(_ source: NightscoutSource, _ ok: @escaping @Sendable (NightscoutSnapshot) -> Bool) async
        -> NightscoutSnapshot?
    {
        await withTaskGroup(of: NightscoutSnapshot?.self) { group in
            group.addTask {
                for await s in await source.snapshots() where ok(s) { return s }
                return nil
            }
            group.addTask {
                try? await Task.sleep(for: .seconds(15))
                return nil
            }
            let first = await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    /// A read-back's end: the source's snapshot as it is once `started` (a page of it was asked), when it no longer
    /// says the read-back runs and satisfies `ok` (nil after 15 s). From its first page to its last snapshot, published
    /// after its readings and log are saved, every snapshot says `.running`; so a snapshot read after one of its pages
    /// was asked and not running is its end. A subscriber's snapshot can be stale on a busy runner: the one published
    /// just before the read-back starts (`.fills` too) arrived after its first page, and its `.running` ones can all
    /// pass before a late subscriber looks.
    func waitReadBack(
        _ source: NightscoutSource, started: @escaping @Sendable () -> Bool,
        _ ok: @escaping @Sendable (NightscoutSnapshot) -> Bool
    ) async -> NightscoutSnapshot? {
        // real time: on GitHub all suites share the machine, and tests that do nothing took 16 s there (run 51874283656)
        let deadline = ContinuousClock.now + .seconds(90)
        while ContinuousClock.now < deadline {
            if started() {
                // a new subscription's first value is the snapshot now
                var now = await source.snapshots().makeAsyncIterator()
                if let s = await now.next(), s.fill != .running, s.bringingBackTo == nil, ok(s) { return s }
            }
            try? await Task.sleep(for: .milliseconds(10))
        }
        return nil
    }

    @Test func aTokenSignsInAndTheLastDayArrives() async throws {
        let site = Site()
        site.entries = [entry(60, 120), entry(360, 118), entry(660, 115)]
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let s = try #require(await wait(r.source) { $0.readings.count == 3 })
        #expect(s.outcome == .ok && s.monitoring && s.host == "ns.example.org")
        #expect(s.readings.map(\.mgdl) == [115, 118, 120])
        #expect(s.health(at: clock.now) == .live)
        let entries = try #require(r.http.requests.first { $0.path == "/api/v1/entries/sgv.json" })
        #expect(entries.headers["Authorization"] == "Bearer jwt-1")
        // the first read goes back a day
        let since = try #require(entries.query("find[date][$gte]").flatMap(Double.init))
        #expect(abs(since / 1000 - (clock.now.timeIntervalSince1970 - 86_400)) < 1)
        // the token never travels anywhere but the exchange
        #expect(r.http.requests.allSatisfy { $0.url.host() == "ns.example.org" })
        await r.source.set(nil)
    }

    @Test func anApiSecretTravelsHashedAndOwnUploadsAreNeverReadBack() async throws {
        let site = Site()
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        // learn this install's device name from the log it made
        await r.source.set(NightscoutConfig(site: Self.site, secret: "long-api-secret", treatments: false))
        _ = await wait(r.source) { $0.outcome == .ok }
        // (it is saved with the round, a moment after its outcome)
        for _ in 0..<500 where (try? r.state(Self.site)) == nil { try await Task.sleep(for: .milliseconds(10)) }
        let device = try r.state(Self.site).device
        site.entries = [entry(60, 150, device: device), entry(120, 149, device: "Sukrara-9f8e7d")]
        await r.source.retry()
        let s = try #require(await wait(r.source) { !$0.readings.isEmpty })
        #expect(s.readings.map(\.mgdl) == [149])
        #expect(
            r.http.requests.last?.headers["api-secret"] == NightscoutApi.secretHeaders("long-api-secret")["api-secret"])
        await r.source.set(nil)
    }

    @Test func aRefusedTokenSignsOutAndARateLimitWaits() async throws {
        let site = Site()
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: "wrong-0123456789abcdee", treatments: false))
        let refused = try #require(await wait(r.source) { $0.outcome != nil })
        #expect(refused.health(at: clock.now) == .signedOut)
        site.entriesStatus.withLock { $0 = 429 }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let waiting = try #require(await wait(r.source) { $0.outcome == .rateLimited })
        #expect(waiting.health(at: clock.now) == .rateLimited)
        await r.source.set(nil)
    }

    @Test func noNetworkIsOfflineAndANewTokenAsksAgain() async throws {
        let r = rig(Site(), offline: true)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let s = try #require(await wait(r.source) { $0.outcome != nil })
        #expect(s.health(at: clock.now) == .offline)
        await r.source.set(nil)
    }

    @Test func aRedirectIsNeverFollowed() async throws {
        let http = FakeNightscoutHTTP { _ in (302, Data(), ["Location": "https://elsewhere.example.com/"]) }
        let dir = FileManager.default.temporaryDirectory.appending(path: "ns-test-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let source = NightscoutSource(
            http: http, kept: dir, clock: clock, sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        await source.set(NightscoutConfig(site: Self.site, secret: "long-api-secret", treatments: false))
        let s = try #require(await wait(source) { $0.outcome != nil })
        #expect(s.health(at: clock.now) == .unreachable)
        #expect(http.requests.allSatisfy { $0.url.host() == "ns.example.org" })
        await source.set(nil)
    }

    @Test func treatmentsGoBothWaysAndAReadOnlyTokenKeepsThemHere() async throws {
        let site = Site()
        let at = Int(clock.now.timeIntervalSince1970) - 600
        site.entries = [entry(60, 120)]
        site.treatments = [
            [
                "_id": "a1", "eventType": "Meal Bolus", "insulin": 4.5, "carbs": 40, "enteredBy": "AndroidAPS",
                "created_at": NightscoutTime.iso(TimeInterval(at)),
            ]
        ]
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token))
        let pulled = try #require(await wait(r.source) { $0.treatments.count == 2 })
        #expect(pulled.pulled == Set(pulled.treatments.map(\.id)))
        #expect(Set(pulled.treatments.map(\.k)) == [.rapid, .carbs])
        // a site entry can't be changed here
        var site1 = pulled.treatments[0]
        site1.a = 1
        site1.u += 1
        #expect(await r.source.write(site1) == false)
        // this Mac's own goes up with its id, this install's device and Sukrara's words
        let own = Treatment(k: .long, a: 12, t: Int64(at + 60), n: "morning", u: 1, o: .follower)
        #expect(await r.source.write(own))
        _ = await wait(r.source) { $0.unsent == 0 && $0.treatments.count == 3 }
        let doc = try #require(site.treatments.first { $0["identifier"] as? String == own.id })
        #expect(doc["eventType"] as? String == "Note")
        #expect(doc["insulinType"] as? String == "long-acting")
        #expect(doc["notes"] as? String == "Long-acting insulin 12 U · morning")
        #expect((doc["device"] as? String)?.hasPrefix("Sukrara-") == true)
        // read back: recognised, not copied
        await r.source.retry()
        let again = try #require(await wait(r.source) { $0.outcome == .ok })
        #expect(again.treatments.count == 3)
        // a token that can only read: kept here, said so; glucose goes on
        site.writes.withLock { $0 = 403 }
        let note = Treatment(k: .note, a: 0, t: Int64(at + 120), n: "run", u: 1, o: .mac)
        #expect(await r.source.write(note))
        let readOnly = try #require(await wait(r.source) { $0.readOnly })
        #expect(readOnly.unsent == 1 && readOnly.treatments.contains { $0.id == note.id })
        #expect(readOnly.health(at: clock.now) == .live)
        await r.source.set(nil)
    }

    /// From when the site's treatments are known: from the first read while the next ones reach back to it, anew after a hole.
    @Test func howFarBackTheTreatmentsWereRead() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token))
        let first = try #require(await wait(r.source) { $0.treatmentsRead != nil }?.treatmentsRead)
        #expect(abs(first.lowerBound.timeIntervalSince(clock.now) + 86_400) < 2)
        clock.advance(by: 3600)
        await r.source.retry()
        let next = try #require(
            await wait(r.source) { $0.treatmentsRead.map { $0.upperBound > first.upperBound } ?? false }?.treatmentsRead
        )
        #expect(next.lowerBound == first.lowerBound)
        clock.advance(by: 2 * 86_400)
        await r.source.retry()
        let later = try #require(
            await wait(r.source) { $0.treatmentsRead.map { $0.upperBound > next.upperBound } ?? false }?.treatmentsRead)
        #expect(abs(later.lowerBound.timeIntervalSince(clock.now) + 86_400) < 2)
        await r.source.set(nil)
    }

    /// Add Treatment while rounds talk to the site: every entry stays (a round used to save the log it had read before
    /// the write, which dropped it: the flaky read-only wait above, CI 2026-11-23).
    @Test func treatmentsWrittenDuringRoundsAreKept() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token))
        _ = try #require(await wait(r.source) { $0.outcome == .ok })
        let at = Int64(clock.now.timeIntervalSince1970) - 600
        let notes = (0..<30).map { Treatment(k: .note, a: 0, t: at + Int64($0), n: "n\($0)", u: 1, o: .mac) }
        await withTaskGroup(of: Void.self) { group in
            for note in notes {
                group.addTask { _ = await r.source.write(note) }
                group.addTask { await r.source.retry() }
            }
        }
        let ids = Set(notes.map(\.id))
        let s = await wait(r.source) { ids.isSubset(of: Set($0.treatments.map(\.id))) }
        #expect(s != nil)
        await r.source.set(nil)
    }

    /// Another site starts a new log and history; the earlier site's are kept apart and come back with it; *Forget*
    /// keeps the forgotten site's apart too.
    @Test func anotherSiteIsKeptApartAndComesBack() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let r = rig(site)
        let kept = r.dir.appending(path: "kept")
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = await wait(r.source) { $0.readings.count == 1 }
        let carbs = Treatment(k: .carbs, a: 20, t: 1, u: 1, o: .mac)
        #expect(await r.source.write(carbs))
        site.entries = []
        await r.source.set(NightscoutConfig(site: "https://other.example.org", secret: Self.token, treatments: false))
        let other = try #require(await wait(r.source) { $0.host == "other.example.org" })
        #expect(other.readings.isEmpty && other.treatments.isEmpty)
        #expect(await r.source.readings(since: .distantPast).isEmpty)
        let first = KeptHistory.id(.nightscout, "https://ns.example.org")
        #expect(KeptHistory.list(in: kept).map(\.id) == [first])
        #expect(KeptHistory.info(first, in: kept)?.name == "ns.example.org")
        // forgetting is for a site not in use
        await r.source.forget()
        #expect(KeptHistory.list(in: kept).count == 1)
        // the first site again: its readings and log come back
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let back = try #require(await wait(r.source) { $0.host == "ns.example.org" })
        #expect(back.treatments.map(\.id) == [carbs.id] && back.readings.map(\.mgdl) == [120])
        #expect(KeptHistory.notShown(with: first, in: kept).isEmpty)  // the other site held nothing
        // Forget with another source: kept apart, listed
        await r.source.set(nil)
        await r.source.forget()
        #expect(KeptHistory.list(in: kept).map(\.id) == [first])
        #expect(await r.source.readings(since: .distantPast).isEmpty)
    }

    /// The same person's site at another address: the readings and the log go on there, nothing is kept aside, and an entry
    /// the new one never had stays.
    @Test func aSiteThatMovedKeepsItsHistory() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        site.treatments = [
            [
                "_id": "c1", "eventType": "Carb Correction", "carbs": 15,
                "created_at": NightscoutTime.iso(clock.now.timeIntervalSince1970 - 600),
            ]
        ]
        let r = rig(site)
        let kept = r.dir.appending(path: "kept")
        defer { try? FileManager.default.removeItem(at: r.dir) }
        // the old address is another host of the same fake: only ns.example.org answers
        let moved = "https://ns.example.org/moved"
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: true))
        _ = await wait(r.source) { $0.readings.count == 1 && $0.treatments.count == 1 }
        let carbs = Treatment(k: .carbs, a: 20, t: Int64(clock.now.timeIntervalSince1970) - 60, u: 1, o: .mac)
        #expect(await r.source.write(carbs))
        await r.source.move(from: Self.site, to: moved)
        site.entries = []
        site.treatments = []
        await r.source.set(NightscoutConfig(site: moved, secret: Self.token, treatments: true))
        try await Task.sleep(for: .milliseconds(300))
        let now = try #require(await wait(r.source) { $0.readings.count == 1 })
        #expect(now.treatments.map(\.a).sorted() == [15, 20])
        #expect(KeptHistory.list(in: kept).map(\.id) == [KeptHistory.id(.nightscout, moved)])
        let saved = try r.state(moved)
        #expect(saved.site == moved)
        await r.source.set(nil)
    }

    /// Holds whoever waits until it opens, cancelled or not (a site that answers late answers all the same).
    final class Gate: Sendable {
        private let state = Mutex<(open: Bool, waiting: [CheckedContinuation<Void, Never>])>((false, []))

        func wait() async {
            await withCheckedContinuation { c in
                let now = state.withLock { s in
                    if !s.open { s.waiting.append(c) }
                    return s.open
                }
                if now { c.resume() }
            }
        }

        func open() {
            let all = state.withLock { s in
                defer { s = (true, []) }
                return s.waiting
            }
            for c in all { c.resume() }
        }
    }

    /// The site changes while the earlier one still answers: neither its readings nor its log come into the new one's (two
    /// people's glucose never mix), whichever of its calls was under way. It failed now and then on CI in the test above.
    @Test(arguments: ["/api/v1/entries/sgv.json", "Sensor Start"])
    func aSiteStillAnsweringNeverComesIntoTheNextOne(_ late: String) async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let r = rig(site)
        let kept = r.dir.appending(path: "kept")
        defer { try? FileManager.default.removeItem(at: r.dir) }
        let gate = Gate()
        let asked = AsyncStream<Void>.makeStream()
        let carbs = Treatment(k: .carbs, a: 20, t: 1, u: 1, o: .mac)
        let first = KeptHistory.id(.nightscout, Self.site)
        // the earlier site: read once, with an entry of this Mac's, then asked again
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = await wait(r.source) { $0.readings.count == 1 }
        #expect(await r.source.write(carbs))
        await r.source.set(nil)
        site.entries = [entry(60, 120), entry(0, 130)]
        r.http.hold { q in
            guard q.url.host() == "ns.example.org", q.path == late || q.query("find[eventType]") == late else { return }
            asked.continuation.yield()
            await gate.wait()
        }
        let again = NightscoutSource(
            http: r.http, kept: kept, clock: clock, sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        await again.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        for await _ in asked.stream { break }
        // the next one, read while the earlier one still thinks
        await again.set(NightscoutConfig(site: "https://other.example.org", secret: Self.token, treatments: false))
        _ = await wait(again) { $0.host == "other.example.org" }
        gate.open()
        try await Task.sleep(for: .milliseconds(200))
        let other = try #require(await wait(again) { $0.host == "other.example.org" })
        #expect(other.readings.isEmpty && other.treatments.isEmpty && other.sensor == nil)
        #expect(await again.readings(since: .distantPast).isEmpty)
        // what came late for it is the earlier site's, or nobody's
        #expect(
            KeptHistory.notShown(with: KeptHistory.id(.nightscout, "https://other.example.org"), in: kept).map(\.id)
                == [first])
        await again.set(nil)
    }

    /// The sensor's life comes from the newest Sensor Start / Sensor Change, also with treatments one way only, and is
    /// kept in state.json.
    @Test func theSiteSensorStartGivesTheSensorsLife() async throws {
        let site = Site()
        let start = Int(clock.now.timeIntervalSince1970) - 3 * 86_400
        site.entries = [entry(60, 120)]
        site.treatments = [
            [
                "_id": "s1", "eventType": "Sensor Start", "identifier": "sensor-1",
                "created_at": NightscoutTime.iso(TimeInterval(start)),
            ]
        ]
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let s = try #require(await wait(r.source) { $0.sensor != nil })
        #expect(s.sensor == WearerSensor(start: start, end: start + 15 * 86_400, warmupEnd: start + 3600))
        #expect(r.http.requests.contains { $0.query("find[eventType]") == "Sensor Start" })
        #expect(r.http.requests.contains { $0.query("find[eventType]") == "Sensor Change" })
        let saved = try r.state(Self.site)
        #expect(saved.sensor?.id == "sensor-1")
        await r.source.set(nil)
    }

    @Test func aLoopOnTheSiteIsAPumpSourceOneIdPerSite() async throws {
        let site = Site()
        site.entries = [entry(60, 120)]
        let at = NightscoutTime.iso(clock.now.timeIntervalSince1970 - 60)
        site.deviceStatusJSON.withLock {
            $0 = site.json([
                [
                    "device": "loop://iPhone", "created_at": at,
                    "pump": ["clock": at, "manufacturer": "Insulet", "model": "Dash"] as [String: Any],
                    "uploader": ["battery": 74], "loop": ["iob": ["timestamp": at, "iob": 1.21]],
                ] as [String: Any]
            ])
        }
        site.treatments = [
            [
                "_id": "b1", "eventType": "Correction Bolus", "enteredBy": "loop://iPhone", "insulin": 0.3,
                "automatic": true, "created_at": NightscoutTime.iso(clock.now.timeIntervalSince1970 - 600),
            ]
        ]
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let s = try #require(await wait(r.source) { $0.pump != nil })
        #expect(s.pump?.id == NightscoutPump.sourceId(root: NightscoutSite.parse(Self.site).root))
        #expect(s.pump?.algorithm == .phone)
        var first: PumpUpdate?
        for await u in await r.source.pumpUpdates() {
            first = u
            break
        }
        let u = try #require(first)
        #expect(u.status?.iob?.units == 1.21)
        #expect(u.status?.insulin?.atLeast == 50)
        #expect(u.doses == [AutoDose(t: Int64(clock.now.timeIntervalSince1970) - 600, units: 0.3, bolus: true)])
        await r.source.set(nil)
    }

    @Test func aTokenIsToldFromAnApiSecretByItsShape() {
        #expect(NightscoutAuth.of("sukrara-0123456789abcdef") == .token("sukrara-0123456789abcdef"))
        #expect(NightscoutAuth.of(" reader-a1b2c3d4e5f60718 ") == .token("reader-a1b2c3d4e5f60718"))
        #expect(NightscoutAuth.of("my-long-api-secret") == .secret("my-long-api-secret"))
        #expect(NightscoutApi.outcome(status: 200) == nil)
        #expect(NightscoutApi.outcome(status: 302) == .server)
        #expect(NightscoutApi.outcome(status: 403) == .refused)
        #expect(NightscoutApi.retryAfter(["retry-after": "120"], now: .now) == 120)
    }

    // MARK: the automatic history fill (#299)

    /// A site with a reading every 5 minutes from `days` ago to now.
    func ranged(_ site: Site, days: Double = 120) -> Site {
        site.ranged.withLock { $0 = true }
        site.nowMs.withLock { $0 = clock.now.timeIntervalSince1970 * 1000 }
        site.oldestMs.withLock { $0 = (clock.now.timeIntervalSince1970 - days * 86_400) * 1000 }
        return site
    }

    func pulls(_ r: Rig) -> [FakeNightscoutHTTP.Request] {
        r.http.requests.filter { $0.path == "/api/v1/entries/sgv.json" && $0.query("find[date][$lt]") != nil }
    }

    /// A fresh Mac brings back everything the site has by itself, once (newest page first, a pause between pages, from
    /// where the live day starts to the site's first reading), then only missing days; only the 90 days settle.
    @Test func aFreshMacBringsBackEverythingByItselfOnceThenAsksNothing() async throws {
        let site = ranged(Site(), days: 120)
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let s = try #require(await waitReadBack(r.source, started: { !pulls(r).isEmpty }) { $0.fill == .fills })
        #expect(s.bringingBackTo == nil)
        let asked = pulls(r)
        #expect(asked.allSatisfy { $0.query("find[date][$gte]") == "0" })
        #expect(
            asked.first?.query("find[date][$lt]") == String(Int64((clock.now.timeIntervalSince1970 - 86_400) * 1000)))
        #expect(asked.count == Int((119.0 * 288 / 1000).rounded(.up)))
        #expect(r.pauses.taken.withLock { $0 } == Array(repeating: NightscoutSource.pagePause, count: asked.count - 1))
        let all = await r.source.readings(since: .distantPast)
        #expect(try #require(all.first).t < clock.now.addingTimeInterval(-119 * 86_400))
        #expect(all.count >= 119 * 288)
        let state = try r.state(Self.site)
        #expect(state.fill?.whole == true && state.fill?.wholeTo == 0)
        #expect((state.fill?.settled.count ?? 0) >= 88)
        let oldest = HistoryFill.shift(
            HistoryFill.day(of: clock.now, .current), by: -(NightscoutSource.fillDays - 1), .current)
        #expect(state.fill?.settled.keys.allSatisfy { $0 >= oldest } == true)
        // later reads: nothing missing, nothing asked
        clock.advance(by: 3_600)
        site.nowMs.withLock { $0 = clock.now.timeIntervalSince1970 * 1000 }
        await r.source.retry()
        _ = await wait(r.source) { $0.lastAnswer == clock.now }
        try await Task.sleep(for: .milliseconds(300))
        #expect(pulls(r).count == asked.count)
        await r.source.set(nil)
    }

    /// The app ends in the middle of the read-back of everything: the next start goes on where what was stored reaches
    /// (30 minutes after the first start: never a restart loop), and it ends at the site's first reading.
    @Test func aReadBackCutShortGoesOnWhereItGotToAfterTheAppEnds() async throws {
        let site = ranged(Site(), days: 120)
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        // the app "ends" while it waits before page 26: 20 pages are stored, the 25 read are where the row got to
        r.pauses.holdAt.withLock { $0 = 25 }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let deadline = ContinuousClock.now + .seconds(15)
        while r.pauses.taken.withLock({ $0.count }) < 25 && ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(10))
        }
        try #require(r.pauses.taken.withLock { $0.count } == 25)
        let cut = try r.state(Self.site).fill
        let to = try #require(cut?.wholeTo)
        #expect(to > 0 && cut?.whole == false && cut?.off == false)
        let read = pulls(r).count
        // the same files, a new process
        let pauses = Pauses()
        let again = NightscoutSource(
            http: r.http, kept: r.kept, clock: clock, sleep: { _ in try await Task.sleep(for: .seconds(3600)) },
            pause: { s in await pauses.take(s) })
        clock.advance(by: 10 * 60)
        site.nowMs.withLock { $0 = clock.now.timeIntervalSince1970 * 1000 }
        await again.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = await wait(again) { $0.lastAnswer == clock.now }
        try await Task.sleep(for: .milliseconds(300))
        #expect(pulls(r).count == read)
        clock.advance(by: 21 * 60)
        site.nowMs.withLock { $0 = clock.now.timeIntervalSince1970 * 1000 }
        await again.retry()
        _ = try #require(await waitReadBack(again, started: { pulls(r).count > read }) { $0.fill == .fills })
        #expect(pulls(r)[read].query("find[date][$lt]") == String(Int64(to * 1000)))
        let all = await again.readings(since: .distantPast)
        #expect(try #require(all.first).t < clock.now.addingTimeInterval(-119 * 86_400))
        await again.set(nil)
        await r.source.set(nil)
        r.pauses.go()
    }

    @Test func aStopSticksUntilThePersonBringsTheHistoryBack() async throws {
        let site = ranged(Site())
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        // *Stop* while its first page is in
        r.pauses.holdAt.withLock { $0 = 1 }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = try #require(await wait(r.source) { $0.fill == .running })
        await r.source.stopBringingBack()
        r.pauses.go()
        let stopped = try #require(await wait(r.source) { $0.fill == .stopped })
        #expect(stopped.bringingBackTo == nil)
        let asked = pulls(r).count
        #expect(asked == 1)
        let first = Int64(pulls(r)[0].query("find[date][$lt]") ?? "") ?? 0
        // a day later: the reads go on, nothing comes back by itself
        clock.advance(by: 86_400)
        site.nowMs.withLock { $0 = clock.now.timeIntervalSince1970 * 1000 }
        await r.source.retry()
        _ = await wait(r.source) { $0.lastAnswer == clock.now }
        try await Task.sleep(for: .milliseconds(300))
        #expect(pulls(r).count == asked)
        // *Bring Back Your History*: it goes on where the stop left it, and fills by itself again after
        await r.source.bringBack()
        _ = try #require(await waitReadBack(r.source, started: { pulls(r).count > asked }) { $0.fill == .fills })
        #expect((Int64(pulls(r)[asked].query("find[date][$lt]") ?? "") ?? .max) < first)
        await r.source.set(nil)
    }

    @Test func aFailedReadBackBacksOffAndLeavesTheGlucoseAlone() async throws {
        let site = ranged(Site())
        site.pullStatus.withLock { $0 = 500 }
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let s = try #require(await wait(r.source) { $0.fill == .retrying })
        #expect(s.outcome == .ok && s.health(at: clock.now) == .live)
        // within the hour: not again
        let asked = pulls(r).count
        clock.advance(by: 40 * 60)
        site.nowMs.withLock { $0 = clock.now.timeIntervalSince1970 * 1000 }
        await r.source.retry()
        _ = await wait(r.source) { $0.lastAnswer == clock.now }
        try await Task.sleep(for: .milliseconds(300))
        #expect(pulls(r).count == asked)
        await r.source.set(nil)
    }

    /// #302: once everything came back, the person's ask reads everything the site has again (from where the live day
    /// starts to the site's first reading); only the 90 days settle.
    @Test func bringingBackYourHistoryAgainReadsEverythingTheSiteHas() async throws {
        let site = ranged(Site(), days: 120)
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        _ = try #require(await waitReadBack(r.source, started: { !pulls(r).isEmpty }) { $0.fill == .fills })
        let filled = pulls(r).count
        r.pauses.taken.withLock { $0 = [] }
        clock.advance(by: 60)
        await r.source.bringBack()
        _ = try #require(await waitReadBack(r.source, started: { pulls(r).count > filled }) { $0.fill == .fills })
        let asked = Array(pulls(r).dropFirst(filled))
        #expect(asked.allSatisfy { $0.query("find[date][$gte]") == "0" })
        #expect(asked.count == filled)
        #expect(r.pauses.taken.withLock { $0 } == Array(repeating: NightscoutSource.pagePause, count: asked.count - 1))
        let state = try r.state(Self.site)
        #expect(state.fill?.whole == true && state.fill?.wholeTo == 0)
        #expect((state.fill?.settled.count ?? 0) <= NightscoutSource.fillDays)
        await r.source.set(nil)
    }

    /// *Stop* in the middle of a long read-back: what came stays, the row said how far back it had got, and it sticks.
    @Test func aStoppedReadBackKeepsWhatCame() async throws {
        let site = ranged(Site(), days: 400)
        let r = rig(site)
        defer { try? FileManager.default.removeItem(at: r.dir) }
        // *Stop* once 50 pages are in (a page is 1,000 readings, 3.5 days: back to about 175 days ago)
        r.pauses.holdAt.withLock { $0 = 50 }
        await r.source.set(NightscoutConfig(site: Self.site, secret: Self.token, treatments: false))
        let far = clock.now.addingTimeInterval(-150 * 86_400)
        let going = try #require(await wait(r.source) { ($0.bringingBackTo ?? .distantFuture) < far })
        #expect(going.fill == .running)
        await r.source.stopBringingBack()
        r.pauses.go()
        let stopped = try #require(await wait(r.source) { $0.fill == .stopped })
        #expect(stopped.bringingBackTo == nil)
        let kept = await r.source.readings(since: .distantPast)
        #expect(try #require(kept.first).t < far)
        #expect(try #require(kept.first).t > clock.now.addingTimeInterval(-399 * 86_400))
        await r.source.set(nil)
    }
}
