// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Network
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// Juggluco on the home network, without a network: the answers are Juggluco's documented formats.
@Suite(.endsInTime) struct JugglucoApiTests {
    let now = Date(timeIntervalSince1970: 1_800_000_000)

    @Test func entriesTakeTheRateFromDeltaAndDropWhatIsNoMeasurement() throws {
        let ms = 1_800_000_000_000.0
        let json = """
            [{"date": \(ms - 60_000), "sgv": 120, "delta": 10, "direction": "FortyFiveUp"},
             {"date": \(ms - 120_000), "sgv": 118, "delta": 0, "direction": ""},
             {"date": \(ms - 180_000), "sgv": 0, "delta": 0, "direction": "Flat"},
             {"date": \(ms - 240_000), "sgv": 450, "delta": 5, "direction": "Flat"},
             {"date": \(ms - 300_000), "sgv": 35, "direction": "Flat"},
             {"date": \(ms + 3_600_000), "sgv": 100, "direction": "Flat"}]
            """
        let r = try JugglucoApi.entries(Data(json.utf8), now: now)
        // oldest first, 0 and the future dropped
        #expect(r.map(\.mgdl) == [GlucoseRange.lo, GlucoseRange.hi, 118, 120])
        #expect(r.last?.sensorRate == 2)  // delta is the rate × 5
        #expect(r[2].sensorRate == nil)  // direction "" = no rate
        #expect(r[1].sensorRate == nil)  // HI has no rate
    }

    @Test func entriesWrittenBySukraraAreRefused() {
        let json = #"[{"date": 1800000000000, "sgv": 120, "device": "Sukrara"}]"#
        #expect(throws: JugglucoError.notJuggluco) { try JugglucoApi.entries(Data(json.utf8), now: now) }
        #expect(throws: JugglucoError.badAnswer) { try JugglucoApi.entries(Data("{}".utf8), now: now) }
    }

    @Test func liveEventsAreReadOnlyFromGlucoseEvents() {
        var parser = SseParser()
        let lines = [
            "event: ping", "data: {\"timestamp\": 1799999990, \"glucoseMgDl\": 99}", "",
            "event: glucose", "data: {\"timestamp\": 1799999990, \"glucoseMgDl\": 101, \"rateMgDlPerMinute\": -1.5}",
            "data: {\"timestamp\": 1799999999, \"glucoseMgDl\": 77}",
        ]
        let data = lines.compactMap { parser.feed($0) }
        #expect(data.count == 1)
        let r = JugglucoApi.live(data[0], now: now)
        #expect(r == Reading(t: Date(timeIntervalSince1970: 1_799_999_990), mgdl: 101, sensorRate: -1.5))
    }

    /// #136: `sgv.json?sensor=Y`'s `sensor_status` gives the sensor's start (the phone's local time) and, with the
    /// Libre 3 lengths, its end and warm-up, as Android's Juggluco source reads it.
    @Test func sensorStatusGivesTheSensorsLife() throws {
        let zone = try #require(TimeZone(identifier: "Europe/Madrid"))
        let json = #"[{"_id":"3MH00ABCDE#1234","sgv":120,"sensor_status":"09-10-26 08:05 (9d 3h)"}]"#
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let start = Int(
            try #require(cal.date(from: DateComponents(year: 2026, month: 10, day: 9, hour: 8, minute: 5)))
                .timeIntervalSince1970)
        let s = JugglucoApi.sensor(Data(json.utf8), zone: zone)
        #expect(s == WearerSensor(start: start, end: start + 15 * 86_400, warmupEnd: start + 3600))
        #expect(JugglucoApi.sensor(Data(#"[{"_id":"x#1","sgv":120}]"#.utf8), zone: zone) == nil)
        #expect(JugglucoApi.sensor(Data(#"[{"sensor_status":"yesterday-ish"}]"#.utf8), zone: zone) == nil)
        #expect(JugglucoApi.sensor(Data("[]".utf8), zone: zone) == nil)
        #expect(
            JugglucoApi.sensorURL(URL(string: "http://192.168.1.7:17580")!).absoluteString
                == "http://192.168.1.7:17580/sgv.json?count=1&sensor=Y")
        #expect(JugglucoApi.liveSensorId(Data(#"{"timestamp":1,"glucoseMgDl":99,"sensorId":7}"#.utf8)) == 7)
        #expect(JugglucoApi.liveSensorId(Data(#"{"timestamp":1,"glucoseMgDl":99}"#.utf8)) == nil)
    }

    @Test func onlyMacOSsRefusalIsALocalNetworkDenial() {
        #expect(JugglucoApi.isLocalNetworkDenied(JugglucoError.localNetworkDenied))
        #expect(!JugglucoApi.isLocalNetworkDenied(JugglucoError.unauthorized))
        #expect(!JugglucoApi.isLocalNetworkDenied(URLError(.cannotConnectToHost)))
        #expect(!JugglucoApi.isLocalNetworkDenied(URLError(.timedOut)))
    }

    @Test func secretTravelsHashed() {
        #expect(JugglucoApi.headers(secret: "") == [:])
        #expect(JugglucoApi.headers(secret: "abc") == ["api-secret": "a9993e364706816aba3e25717850c26c9cd0d89d"])
    }

    @Test func onlyHomeNetworkAddressesAreContacted() {
        #expect(LanAddress("192.168.1.23")?.isPrivate == true)
        #expect(LanAddress("10.0.0.2")?.isPrivate == true)
        #expect(LanAddress("172.20.1.1")?.isPrivate == true)
        #expect(LanAddress("172.32.1.1")?.isPrivate == false)
        #expect(LanAddress("8.8.8.8")?.isPrivate == false)
        #expect(LanAddress("169.254.1.1")?.isPrivate == false)
        #expect(LanAddress("phone.local") == nil)
        #expect(LanAddress("192.168.1.256") == nil)
        #expect(JugglucoApi.base(LanAddress("8.8.8.8")!) == nil)
        #expect(JugglucoApi.base(LanAddress("192.168.1.23")!)?.absoluteString == "http://192.168.1.23:17580")
    }

    @Test func theSweepCoversTheMacsSmallPrivateNetworksOnly() {
        func i(_ a: String, _ m: String, loopback: Bool = false, up: Bool = true) -> LanInterface {
            LanInterface(address: LanAddress(a)!, netmask: LanAddress(m)!, up: up, loopback: loopback)
        }
        let hosts = LanInterface.hosts([
            i("192.168.1.10", "255.255.255.0"),
            i("127.0.0.1", "255.0.0.0", loopback: true),
            i("169.254.3.4", "255.255.0.0"),
            i("81.2.3.4", "255.255.255.0"),
            i("10.1.0.5", "255.255.0.0"),  // a /16: too big to sweep
            i("172.16.0.9", "255.255.255.252", up: false),
            i("10.9.9.9", "255.255.252.0"),  // a /22: 1022 hosts
        ])
        #expect(hosts.count == 253 + 1021)
        #expect(!hosts.contains(LanAddress("192.168.1.10")!))  // never the Mac itself
        #expect(hosts.contains(LanAddress("192.168.1.1")!) && hosts.contains(LanAddress("192.168.1.254")!))
        #expect(!hosts.contains(LanAddress("192.168.1.255")!))
        #expect(hosts.allSatisfy { $0.isPrivate })
    }
}

/// The source's loop over a fake home network.
@Suite(.endsInTime) struct JugglucoLanSourceTests {
    static let phone = "192.168.1.7"
    static let mac = [LanInterface(address: LanAddress("192.168.1.10")!, netmask: LanAddress("255.255.255.0")!)]
    let clock = FakeClock()

    static func entries(_ now: Date) -> Data {
        let ms = now.timeIntervalSince1970 * 1000
        return Data(
            """
            [{"date": \(ms - 60_000), "sgv": 120, "delta": 5, "direction": "Flat"},
             {"date": \(ms - 120_000), "sgv": 119, "delta": 5, "direction": "Flat"}]
            """.utf8)
    }

    /// Juggluco at `phone`, asking for `secret` (nil = none).
    static func network(_ now: Date, secret: String? = nil) -> FakeLanHTTP {
        FakeLanHTTP(
            answer: { url, headers in
                guard url.host() == phone else { return nil }
                if let secret, headers["api-secret"] != JugglucoApi.sha1hex(secret) { return (401, Data()) }
                if url.path().hasSuffix("status.json") { return (200, Data(#"{"name": "Juggluco"}"#.utf8)) }
                if url.path().hasSuffix("entries.json") { return (200, entries(now)) }
                return (404, Data())
            },
            live: { url in
                guard url.host() == phone else { return nil }
                let t = Int(now.timeIntervalSince1970)
                return (200, ["event: glucose", "data: {\"timestamp\": \(t), \"glucoseMgDl\": 123}"])
            })
    }

    func source(_ http: FakeLanHTTP, store: InMemoryReadingsStore = InMemoryReadingsStore()) -> JugglucoLanSource {
        JugglucoLanSource(
            http: http, store: store, clock: clock, interfaces: { Self.mac },
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
    }

    /// The first snapshot that satisfies `ok` (fails after 15 s: a busy CI runner).
    func wait(_ source: JugglucoLanSource, _ ok: @escaping @Sendable (LanSnapshot) -> Bool) async -> LanSnapshot? {
        await withTaskGroup(of: LanSnapshot?.self) { group in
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

    @Test func findsJugglucoOnTheNetworkThenReadsHistoryAndLive() async {
        let http = Self.network(clock.now)
        let store = InMemoryReadingsStore()
        let source = source(http, store: store)
        await source.set(LanConfig())
        let s = await wait(source) { $0.readings.count == 3 }
        #expect(s?.state == .connected(Self.phone))
        #expect(s?.monitoring == true)
        #expect(s?.readings.map(\.mgdl) == [119, 120, 123])
        #expect(await store.load(since: .distantPast).count == 3)  // kept in its own store
        // nothing outside the Mac's networks was asked, and no secret was sent while none is set
        #expect(http.requests.allSatisfy { LanAddress($0.url.host() ?? "")?.isPrivate == true })
        #expect(http.requests.allSatisfy { $0.headers.isEmpty })
        await source.set(nil)
        #expect(await wait(source) { $0.state == .off && !$0.monitoring } != nil)
    }

    /// This Mac's clock is right, and Juggluco still has an entry from when the phone's was two hours ahead (#396): the time doesn't move,
    /// the entry is left out, and the value of now is the newest.
    @Test func anEntryFromAClockAheadMovesNothing() async {
        let time = HeardClock(clock), store = InMemoryReadingsStore()
        let source = Self.reading(
            time, store, list: [(-300, 110), (7200, 140)], live: [[(0, 62)]], from: clock.now)
        await source.set(LanConfig(address: Self.phone))
        let s = await wait(source) { $0.readings.last?.mgdl == 62 }
        #expect(s?.readings.map(\.mgdl) == [110, 62])
        #expect(time.now == clock.now)
        await source.set(nil)
    }

    /// This Mac's clock is 30 min behind: the first live value says so, and what the list had of the last half hour comes in then.
    @Test func withThisMacsClockBehindEverythingComesIn() async {
        let time = HeardClock(clock), store = InMemoryReadingsStore()
        let right = clock.now.addingTimeInterval(30 * 60)
        let source = Self.reading(
            time, store, list: [(-45 * 60, 100), (-600, 110), (-60, 115)], live: [[(0, 62)]], from: right)
        await source.set(LanConfig(address: Self.phone))
        let s = await wait(source) { $0.readings.count == 4 }
        #expect(s?.readings.map(\.mgdl) == [100, 110, 115, 62])
        #expect(time.behind.map { ($0 / 60).rounded() } == 30)
        await source.set(nil)
    }

    /// The phone's clock was 12 min ahead, believed, and is right again: what it had dated later goes, the value of now is the newest.
    @Test func whatAPhoneAheadHadDatedGoes() async {
        let clock = FakeClock(steady: true), time = HeardClock(clock), store = InMemoryReadingsStore()
        let source = Self.reading(
            time, store, list: [(-300, 110)], live: [[(660, 120)], [(690, 121), (0, 62)], [(0, 62)]], from: clock.now)
        await source.set(LanConfig(address: Self.phone))
        let s = await wait(source) { $0.readings.last?.mgdl == 62 }
        #expect(s?.readings.map(\.mgdl) == [110, 62])
        #expect(time.now == clock.now)
        await source.set(nil)
    }

    /// Juggluco with these entries, and the live values of each connection (the last one's from then on), by their seconds from `now`.
    static func reading(
        _ clock: any TimeSource, _ store: InMemoryReadingsStore, list: [(Int, Int)], live: [[(Int, Int)]],
        from now: Date
    ) -> JugglucoLanSource {
        let t = Int(now.timeIntervalSince1970)
        let entries = list.map { "{\"date\": \((t + $0.0) * 1000), \"sgv\": \($0.1)}" }.joined(separator: ",")
        let lines = live.map {
            $0.flatMap { ["event: glucose", "data: {\"timestamp\": \(t + $0.0), \"glucoseMgDl\": \($0.1)}", ""] }
        }
        let connections = Mutex(0)
        let http = FakeLanHTTP(
            answer: { url, _ in url.path().hasSuffix("entries.json") ? (200, Data("[\(entries)]".utf8)) : (404, Data())
            },
            live: { _ in
                let n = connections.withLock {
                    $0 += 1; return $0
                }
                return (200, lines[min(n, lines.count) - 1])
            })
        return JugglucoLanSource(
            http: http, store: store, clock: clock, interfaces: { mac },
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
    }

    @Test func theSecretGoesOnlyToTheHostThatAskedForIt() async {
        let http = Self.network(clock.now, secret: "s3cret")
        let source = source(http)
        await source.set(LanConfig(secret: "s3cret"))
        #expect(await wait(source) { $0.state == .connected(Self.phone) } != nil)
        let withSecret = Set(http.requests.filter { !$0.headers.isEmpty }.compactMap { $0.url.host() })
        #expect(withSecret == [Self.phone])
        await source.set(nil)
    }

    @Test func aWrongSecretSaysSo() async {
        let source = source(Self.network(clock.now, secret: "right"))
        await source.set(LanConfig(address: Self.phone, secret: "wrong"))
        let s = await wait(source) { $0.state == .unauthorized(Self.phone) }
        #expect(s?.monitoring == false)
        await source.set(nil)
    }

    /// Once refused it isn't sent again by itself, and Juggluco is looked for on.
    @Test(arguments: ["", phone]) func aRefusedSecretIsNotSentAgain(_ address: String) async {
        let http = Self.network(clock.now, secret: "right")
        let looks = Mutex(0)
        let place = Mutex(Self.mac)
        let source = JugglucoLanSource(
            http: http, store: InMemoryReadingsStore(), clock: clock, interfaces: { place.withLock { $0 } },
            // it looks four times in a row, then waits
            sleep: { _ in
                if looks.withLock({
                    $0 += 1; return $0 % 4 == 0
                }) {
                    try await Task.sleep(for: .seconds(3600))
                }
            })
        func sent() -> Int { http.requests.filter { !$0.headers.isEmpty }.count }
        func looked(_ times: Int) async -> Bool {
            for _ in 0..<1500 where looks.withLock({ $0 }) < times { try? await Task.sleep(for: .milliseconds(10)) }
            return looks.withLock { $0 } == times
        }
        await source.set(LanConfig(address: address, secret: "wrong"))
        #expect(await looked(4))
        #expect(sent() == 1)
        #expect(await wait(source) { $0.state == .unauthorized(Self.phone) } != nil)
        // looking again by itself isn't the person asking
        await source.retry()
        #expect(await looked(8))
        #expect(sent() == 1)
        await source.sendsSecretAgain()
        await source.retry()
        #expect(await looked(12))
        #expect(sent() == 2)
        // another network: it may be theirs there
        place.withLock { $0 = [LanInterface(address: LanAddress("192.168.1.11")!, netmask: $0[0].netmask)] }
        await source.retry()
        #expect(await looked(16))
        #expect(sent() == 3)
        await source.set(LanConfig(address: address, secret: "right"))
        #expect(await wait(source) { $0.state == .connected(Self.phone) } != nil)
        await source.set(nil)
    }

    /// A redirect is the answer, never another request.
    @Test func redirectsAreNotFollowed() async throws {
        let server = try await Redirecting.start()
        defer { server.listener.cancel() }
        let http = URLSessionLanHTTP()
        let url = URL(string: "http://127.0.0.1:\(server.port)/api/v1/entries.json")!
        #expect(try await http.get(url, headers: ["api-secret": "a"], timeout: 5).status == 302)
        #expect(try await http.lines(url, headers: ["api-secret": "a"]).status == 302)
        #expect(server.asked.withLock { $0 } == ["/api/v1/entries.json", "/api/v1/entries.json"])
    }

    @Test func nothingAnsweringIsNotFound() async {
        let http = FakeLanHTTP(answer: { _, _ in nil })
        let source = source(http)
        await source.set(LanConfig())
        #expect(await wait(source) { $0.state == .notFound } != nil)
        #expect(http.requests.count == 253)
        await source.set(nil)
    }

    @Test func aTypedPublicAddressIsNeverContacted() async {
        let http = Self.network(clock.now)
        let source = source(http)
        await source.set(LanConfig(address: "8.8.8.8"))
        #expect(await wait(source) { $0.state == .refused("8.8.8.8") } != nil)
        await source.set(LanConfig(address: "phone.local"))
        #expect(await wait(source) { $0.state == .refused("phone.local") } != nil)
        #expect(http.requests.isEmpty)
    }

    @Test func aSweepThatFindsOnlyALockedJugglucoAsksForTheSecret() async {
        let source = source(Self.network(clock.now, secret: "right"))
        await source.set(LanConfig())
        #expect(await wait(source) { $0.state == .unauthorized(Self.phone) } != nil)
        await source.set(LanConfig(secret: "wrong"))
        #expect(await wait(source) { $0.state == .unauthorized(Self.phone) } != nil)
        await source.set(nil)
    }

    /// The history asked covers the time since the newest stored reading: a whole first day, a short gap after that.
    @Test func historyAskedCoversTheGap() async {
        func count(_ store: InMemoryReadingsStore) async -> String? {
            let http = Self.network(clock.now)
            let source = source(http, store: store)
            await source.set(LanConfig(address: Self.phone))
            _ = await wait(source) { $0.state == .connected(Self.phone) }
            await source.set(nil)
            let url = http.requests.first { $0.url.path().hasSuffix("entries.json") }?.url
            return url.flatMap { URLComponents(url: $0, resolvingAgainstBaseURL: false) }?
                .queryItems?.first { $0.name == "count" }?.value
        }
        #expect(await count(InMemoryReadingsStore()) == "1600")
        let recent = InMemoryReadingsStore([Reading(t: clock.now.addingTimeInterval(-120), mgdl: 100)])
        #expect(await count(recent) == "180")
        let night = InMemoryReadingsStore([Reading(t: clock.now.addingTimeInterval(-8 * 3600), mgdl: 100)])
        #expect(await count(night) == "490")
        // days away: everything since, up to a sensor's life
        let away = InMemoryReadingsStore([Reading(t: clock.now.addingTimeInterval(-3 * 86_400), mgdl: 100)])
        #expect(await count(away) == "4330")
        let long = InMemoryReadingsStore([Reading(t: clock.now.addingTimeInterval(-15.999 * 86_400), mgdl: 100)])
        #expect(await count(long) == "23040")
    }

    /// #136: the sensor's life comes from Juggluco after the history, and again when the live stream names a new
    /// sensor.
    @Test func readsTheSensorsLifeAndAgainForANewSensor() async {
        let asked = Mutex(0)
        let now = clock.now
        let t = Int(now.timeIntervalSince1970)
        let http = FakeLanHTTP(
            answer: { url, _ in
                guard url.host() == Self.phone else { return nil }
                if url.path().hasSuffix("entries.json") { return (200, Self.entries(now)) }
                if url.path().hasSuffix("sgv.json") {
                    let n = asked.withLock {
                        $0 += 1; return $0
                    }
                    // at the connection and for its first live value the old one, then the new one
                    let status = n <= 2 ? "01-10-26 08:00 (9d)" : "09-10-26 08:05 (0d 1h)"
                    let id = n <= 2 ? "3MH00OLD001" : "3MH00NEW002"
                    return (200, Data(#"[{"_id":"\#(id)#1","sgv":120,"sensor_status":"\#(status)"}]"#.utf8))
                }
                return (404, Data())
            },
            live: { url in
                guard url.host() == Self.phone else { return nil }
                return (
                    200,
                    [
                        "event: glucose", "data: {\"timestamp\": \(t - 1200), \"glucoseMgDl\": 121, \"sensorId\": 1}",
                        "",
                        "event: glucose", "data: {\"timestamp\": \(t), \"glucoseMgDl\": 122, \"sensorId\": 2}",
                    ]
                )
            })
        let source = source(http)
        await source.set(LanConfig(address: Self.phone))
        let first = JugglucoApi.sensor(Data(#"[{"sensor_status":"01-10-26 08:00"}]"#.utf8))
        let second = JugglucoApi.sensor(Data(#"[{"sensor_status":"09-10-26 08:05"}]"#.utf8))
        #expect(first != nil && second != nil && first != second)
        #expect(await wait(source) { $0.sensor == second } != nil)
        #expect(asked.withLock { $0 } == 4)
        await source.set(nil)
        #expect(await wait(source) { $0.state == .off && $0.sensor == nil } != nil)
    }

    /// #136: macOS refusing the local network is its own state (not "not found"), for a sweep and a typed address.
    @Test func aRefusedLocalNetworkIsItsOwnState() async {
        let http = FakeLanHTTP(answer: { _, _ in nil }, unanswered: JugglucoError.localNetworkDenied)
        let source = source(http)
        await source.set(LanConfig())
        #expect(await wait(source) { $0.state == .localNetworkDenied } != nil)
        await source.set(LanConfig(address: Self.phone))
        #expect(await wait(source) { $0.state == .localNetworkDenied && !$0.monitoring } != nil)
        await source.set(nil)
    }

    @Test func aDroppedStreamIsUnreachableButStillMonitored() async {
        let http = Self.network(clock.now)
        let source = source(http)
        await source.set(LanConfig(address: Self.phone))
        #expect(await wait(source) { $0.readings.count == 3 } != nil)
        http.dropLive()
        let s = await wait(source) { $0.state == .unreachable(Self.phone) }
        #expect(s?.monitoring == true)  // the no-data alert covers the gap
        await source.set(nil)
    }

    // MARK: the read-back of everything Juggluco holds (#299)

    /// Juggluco at `phone` holding a reading every 5 minutes for `days`: a history page (`$lt`) answers the `count`
    /// newest before it, whole seconds; each page's `$lt` goes into `pages`.
    static func holding(_ now: Date, days: Double, pages: Pages) -> FakeLanHTTP {
        FakeLanHTTP(
            answer: { url, _ in
                guard url.host() == phone else { return nil }
                if url.path().hasSuffix("status.json") { return (200, Data(#"{"name": "Juggluco"}"#.utf8)) }
                guard url.path().hasSuffix("entries.json") else { return (404, Data()) }
                let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
                guard let lt = items.first(where: { $0.name == "find[date][$lt]" })?.value.flatMap({ Int64($0) })
                else { return (200, entries(now)) }
                pages.asked.withLock { $0.append(lt) }
                #expect(items.first { $0.name == "interval" }?.value == "270")
                let count = Int(items.first { $0.name == "count" }?.value ?? "") ?? 0
                let first = Int64(now.timeIntervalSince1970 - days * 86_400)
                var t = (lt / 1000 - 1) / 300 * 300
                var out: [String] = []
                while t >= first && out.count < count {
                    out.append(#"{"date": \#(t * 1000), "sgv": 120, "delta": 0, "direction": "Flat"}"#)
                    t -= 300
                }
                return (200, Data(("[" + out.joined(separator: ",") + "]").utf8))
            },
            live: { url in
                guard url.host() == phone else { return nil }
                return (
                    200,
                    [
                        "event: glucose",
                        "data: {\"timestamp\": \(Int(now.timeIntervalSince1970)), \"glucoseMgDl\": 123}",
                    ]
                )
            })
    }

    /// The history pages a fake Juggluco was asked for (their `$lt`, ms).
    final class Pages: Sendable {
        let asked = Mutex<[Int64]>([])
        var all: [Int64] { asked.withLock { $0 } }
    }

    func backSource(
        _ http: FakeLanHTTP, store: InMemoryReadingsStore, history: JSONFileStore<FillMemory>? = nil,
        pauses: NightscoutSourceTests.Pauses
    ) -> JugglucoLanSource {
        JugglucoLanSource(
            http: http, store: store, clock: clock, interfaces: { Self.mac },
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) }, history: history,
            pause: { s in await pauses.take(s) })
    }

    /// Polls `ok` for up to 15 s.
    func until(_ ok: @escaping @Sendable () async -> Bool) async -> Bool {
        let deadline = ContinuousClock.now + .seconds(15)
        while ContinuousClock.now < deadline {
            if await ok() { return true }
            try? await Task.sleep(for: .milliseconds(10))
        }
        return false
    }

    /// Once connected, everything Juggluco holds comes back by itself: newest page first from where the live day
    /// starts, 5,000 a page with a pause between, to its first reading; then nothing more by itself.
    @Test func everythingJugglucoHoldsComesBackOnceByItself() async throws {
        let dir = FileManager.default.temporaryDirectory.appending(path: "lan-back-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let history = JSONFileStore<FillMemory>(url: dir.appending(path: "history.json"))
        let pages = Pages()
        let store = InMemoryReadingsStore()
        let pauses = NightscoutSourceTests.Pauses()
        let source = backSource(
            Self.holding(clock.now, days: 60, pages: pages), store: store, history: history, pauses: pauses)
        await source.set(LanConfig(address: Self.phone))
        #expect(await until { await history.load()?.whole == true })
        let asked = pages.all
        #expect(asked.first == Int64((clock.now.timeIntervalSince1970 - 86_400) * 1000))
        #expect(asked.count == 4)  // 59 days of a reading every 5 minutes: 16,992
        #expect(asked == asked.sorted(by: >))
        #expect(pauses.taken.withLock { $0 } == Array(repeating: JugglucoLanSource.pagePause, count: 3))
        let all = await store.load(since: .distantPast)
        #expect(try #require(all.first).t < clock.now.addingTimeInterval(-59.9 * 86_400))
        #expect(await wait(source) { $0.fill == .fills && $0.bringingBackTo == nil } != nil)
        // connected again later: nothing more
        clock.advance(by: 7_200)
        await source.retry()
        _ = await wait(source) { $0.state == .connected(Self.phone) }
        try await Task.sleep(for: .milliseconds(300))
        #expect(pages.all.count == 4)
        await source.set(nil)
    }

    /// The app ends in the middle: the next start goes on where what was stored reaches, 30 minutes after it began.
    @Test func aReadBackCutShortGoesOnWhereItGotTo() async throws {
        let dir = FileManager.default.temporaryDirectory.appending(path: "lan-back-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let file = dir.appending(path: "history.json")
        let pages = Pages()
        let http = Self.holding(clock.now, days: 120, pages: pages)
        let store = InMemoryReadingsStore()
        let pauses = NightscoutSourceTests.Pauses()
        // held before page 6: pages 1–4 are stored (10,000 at a time), the place kept where page 4 ends
        pauses.holdAt.withLock { $0 = 5 }
        let first = backSource(http, store: store, history: JSONFileStore(url: file), pauses: pauses)
        await first.set(LanConfig(address: Self.phone))
        #expect(await until { pauses.taken.withLock { $0.count } == 5 })
        let cut = try #require(await JSONFileStore<FillMemory>(url: file).load())
        #expect(!cut.whole && !cut.off && cut.wholeTo > 0)
        #expect(Int64(cut.wholeTo * 1000) == pages.all[4])
        let read = pages.all.count
        let again = backSource(
            http, store: store, history: JSONFileStore(url: file), pauses: NightscoutSourceTests.Pauses())
        clock.advance(by: 600)
        await again.set(LanConfig(address: Self.phone))
        _ = await wait(again) { $0.state == .connected(Self.phone) }
        try await Task.sleep(for: .milliseconds(300))
        #expect(pages.all.count == read)
        clock.advance(by: 21 * 60)
        await again.retry()
        #expect(await until { await JSONFileStore<FillMemory>(url: file).load()?.whole == true })
        #expect(pages.all[read] == Int64(cut.wholeTo * 1000))
        await again.set(nil)
        await first.set(nil)
        pauses.go()
    }

    /// *Stop* sticks (a day later nothing by itself); *Bring Back Your History* goes on where it stopped.
    @Test func aStopSticksUntilThePersonContinuesIt() async throws {
        let pages = Pages()
        let pauses = NightscoutSourceTests.Pauses()
        pauses.holdAt.withLock { $0 = 1 }
        let source = backSource(
            Self.holding(clock.now, days: 60, pages: pages), store: InMemoryReadingsStore(), pauses: pauses)
        await source.set(LanConfig(address: Self.phone))
        _ = try #require(await wait(source) { $0.fill == .running })
        #expect(await until { pauses.taken.withLock { $0.count } == 1 })
        await source.stopBringingBack()
        pauses.go()
        _ = try #require(await wait(source) { $0.fill == .stopped })
        #expect(pages.all.count == 1)
        clock.advance(by: 86_400)
        await source.retry()
        _ = await wait(source) { $0.state == .connected(Self.phone) }
        try await Task.sleep(for: .milliseconds(300))
        #expect(pages.all.count == 1)
        await source.bringBack()
        #expect(await until { pages.all.count >= 4 })
        let asked = pages.all
        #expect(asked[1] < asked[0])  // on from where it stopped, not from the top
        _ = try #require(await wait(source) { $0.fill == .fills && $0.bringingBackTo == nil })
        await source.set(nil)
    }
}

/// Answers every request with a redirect to another path of its own, and writes down what was asked for.
private final class Redirecting: Sendable {
    let listener: NWListener
    let asked = Mutex<[String]>([])
    var port: UInt16 { listener.port?.rawValue ?? 0 }

    private init(_ listener: NWListener) { self.listener = listener }

    static func start() async throws -> Redirecting {
        let parameters = NWParameters.tcp
        parameters.requiredLocalEndpoint = .hostPort(host: .ipv4(.loopback), port: .any)
        let server = Redirecting(try NWListener(using: parameters))
        let queue = DispatchQueue(label: "redirecting")
        server.listener.newConnectionHandler = { connection in
            connection.start(queue: queue)
            connection.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { data, _, _, _ in
                let line = String(decoding: data ?? Data(), as: UTF8.self).split(separator: " ").dropFirst().first
                server.asked.withLock { $0.append(String(line ?? "")) }
                let answer = "HTTP/1.1 302 Found\r\nLocation: /else\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                connection.send(content: Data(answer.utf8), completion: .contentProcessed { _ in connection.cancel() })
            }
        }
        await withCheckedContinuation { (ready: CheckedContinuation<Void, Never>) in
            server.listener.stateUpdateHandler = { state in
                switch state {
                case .ready, .failed:
                    server.listener.stateUpdateHandler = nil
                    ready.resume()
                default: break
                }
            }
            server.listener.start(queue: queue)
        }
        return server
    }
}
