// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// THE rule of whose readings count with two sensors on (contracts/sensor/two-sensors.json), as Android's.
@Suite struct TwoSensorsTests {
    private struct File: Decodable {
        struct Case: Decodable {
            struct Sensor: Decodable {
                var start: Double
                var readings: [[Double]]
            }
            var name: String
            var counts: String?
            var sensors: [String: Sensor]
            var expect: String?
        }
        var changeAfterS: Double
        var settleS: Double
        var runGapS: Double
        var handOverS: Double
        var cases: [Case]
    }

    private static func file() throws -> File {
        try JSONDecoder().decode(File.self, from: Data(contentsOf: Contracts.url("sensor/two-sensors.json")))
    }

    @Test func theNumbersAreTheContracts() throws {
        let file = try Self.file()
        #expect(file.changeAfterS == TwoSensors.changeAfter)
        #expect(file.settleS == TwoSensors.settle)
        #expect(file.runGapS == TwoSensors.runGap)
        #expect(file.handOverS == TwoSensors.handOver)
        #expect(TwoSensors.changeAfter < SensorTiming.stoppedAfter)
    }

    @Test func everyCase() throws {
        let now = 1_798_000_000.0
        for c in try Self.file().cases {
            let sensors = c.sensors.mapValues { s in
                SensorSeen(
                    start: now + s.start,
                    times: s.readings.flatMap { r in stride(from: r[0], through: r[1], by: r[2]).map { now + $0 } })
            }
            #expect(TwoSensors.next(c.counts, sensors, now: now) == c.expect, "\(c.name)")
        }
    }
}

/// Juggluco on the network with two sensors on (#374), as its web server answers then (12.0.5, read from its source; nothing of
/// it tried with two real sensors): the live stream has the newest value of either, with a number for the sensor; the history the
/// one that read last, then the ones before it; `/x/stream` every value of both. Reading the live stream moves the clock on.
private final class TwoSensorPhone: LanHTTP {
    struct Sensor: Sendable {
        var serial: String
        var start: Int
        var flat: Int
        var second: Int
        var gives: @Sendable (Int) -> Bool = { _ in true }

        /// When it took the values Juggluco has at `now`, newest first.
        func taken(_ now: Int) -> some Sequence<Int> {
            let first = start + 3600 + second
            let newest = now < first ? first - 60 : first + (now - first) / 60 * 60
            return sequence(first: newest) { $0 - 60 }.prefix { $0 >= first }.lazy.filter(gives)
        }

        func newest(_ now: Int) -> Int? {
            var t = now < start + 3600 + second ? 0 : start + 3600 + second + (now - start - 3600 - second) / 60 * 60
            while t >= start + 3600 {
                if gives(t) { return t }
                t -= 60
            }
            return nil
        }
    }

    static let address = "192.168.1.7"
    let clock: FakeClock
    let end: Int
    let sensors: [Sensor]
    /// Called with each second that passes.
    let onSecond: @Sendable (Int) async -> Void
    /// The live stream ended (its time is over): nothing is on the network any more.
    private let over = Mutex(false)
    /// The next answers of `/x/stream` that fail.
    let listFailures = Mutex(0)

    init(
        _ clock: FakeClock, end: Int, _ sensors: [Sensor], onSecond: @escaping @Sendable (Int) async -> Void = { _ in }
    ) {
        self.clock = clock
        self.end = end
        self.sensors = sensors
        self.onSecond = onSecond
    }

    private var now: Int { Int(clock.now.timeIntervalSince1970) }

    private func latest() -> (index: Int, t: Int)? {
        sensors.indices.compactMap { i in sensors[i].newest(now).map { (index: i, t: $0) } }
            .reversed().max { $0.t < $1.t }
    }

    func get(_ url: URL, headers: [String: String], timeout: TimeInterval) async throws -> (status: Int, body: Data) {
        guard url.host() == Self.address, !over.withLock({ $0 }) else { throw URLError(.cannotConnectToHost) }
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func item(_ name: String) -> Int? { items.first { $0.name == name }?.value.flatMap { Int($0) } }
        let path = url.path()
        if path.hasSuffix("status.json") { return (200, Data(#"{"name": "Juggluco"}"#.utf8)) }
        if path.hasSuffix("sgv.json") { return (200, entries(1, before: .max, status: true)) }
        if path.hasSuffix("entries.json") {
            return (200, entries(item("count") ?? 0, before: item("find[date][$lt]").map { $0 / 1000 } ?? .max))
        }
        guard path.hasSuffix("x/stream"), let from = item("starttime"), let to = item("endtime") else {
            return (404, Data())
        }
        let fails = listFailures.withLock { n in
            defer { n = max(0, n - 1) }
            return n > 0
        }
        if fails { return (500, Data()) }
        var rows: [(t: Int, text: String)] = []
        for s in sensors {
            for t in s.taken(now) where t <= to {
                guard t >= from else { break }
                rows.append(
                    (t, "\(s.serial)\t1\t\(t)\t2026-12-24T00:00:00\t1\t\((t - s.start) / 60)\t\(s.flat)\t+0\tStable\n"))
            }
        }
        let head = "Sensorid\tnr\tUnixTime\tYYYY-mm-ddTHH:MM:SS\tTZ\tMin\tmg/dL\tRate\tChangeLabel\n"
        return (200, Data((head + rows.sorted { $0.t < $1.t }.map(\.text).joined()).utf8))
    }

    private func entries(_ count: Int, before: Int, status: Bool = false) -> Data {
        guard let first = latest()?.index else { return Data("[]".utf8) }
        var out: [String] = []
        var next = before
        for i in stride(from: first, through: 0, by: -1) {
            for t in sensors[i].taken(now) where t < next {
                guard out.count < count else { break }
                let said = status ? #","sensor_status":"0\#(i + 1)-10-26 08:00 (1d 2h)""# : ""
                out.append(
                    #"{"_id":"\#(sensors[i].serial)#\#((t - sensors[i].start) / 60)","date":\#(t)000,"#
                        + #""sgv":\#(sensors[i].flat),"delta":0.0,"direction":"Flat"\#(said)}"#)
                next = t
            }
        }
        return Data(("[" + out.joined(separator: ",") + "]").utf8)
    }

    func lines(_ url: URL, headers: [String: String]) async throws -> (
        status: Int, lines: AsyncThrowingStream<String, any Error>
    ) {
        let waiting = Mutex<[String]>([])
        let sent = Mutex<(index: Int, t: Int)?>(nil)
        let quiet = Mutex(now)
        return (
            200,
            AsyncThrowingStream(unfolding: {
                while true {
                    if let line = waiting.withLock({ $0.isEmpty ? nil : $0.removeFirst() }) { return line }
                    if let (i, t) = self.latest(), sent.withLock({ $0 == nil || $0! != (i, t) }) {
                        sent.withLock { $0 = (i, t) }
                        quiet.withLock { $0 = self.now }
                        let s = self.sensors[i]
                        waiting.withLock {
                            $0 = [
                                "event: glucose",
                                #"data: {"timestamp":\#(t),"sensorId":\#(i),"recordId":\#((t - s.start) / 60),"glucoseMgDl":\#(s.flat),"rateMgDlPerMinute":0.0}"#,
                            ]
                        }
                        continue
                    }
                    if self.now - quiet.withLock({ $0 }) >= 20 {
                        quiet.withLock { $0 = self.now }
                        return ": keep-alive"
                    }
                    if self.now >= self.end {
                        self.over.withLock { $0 = true }
                        return nil
                    }
                    self.clock.advance(by: 1)
                    await self.onSecond(self.now)
                }
            })
        )
    }
}

@Suite(.endsInTime) struct JugglucoTwoSensorsTests {
    static let t0 = 1_800_000_000
    static let old = "3MH00OLD001"
    static let new = "3MH00NEW002"

    /// The first sensor, 13 days old, reads a flat 100; the next one, on for 3 hours, a flat 160.
    private static func first(_ gives: @escaping @Sendable (Int) -> Bool = { _ in true }) -> TwoSensorPhone.Sensor {
        .init(serial: old, start: t0 - 13 * 86_400, flat: 100, second: 5, gives: gives)
    }

    private static func next(_ gives: @escaping @Sendable (Int) -> Bool = { _ in true }) -> TwoSensorPhone.Sensor {
        .init(serial: new, start: t0 - 3 * 3600, flat: 160, second: 35, gives: gives)
    }

    /// Reads until the phone's time is over: the readings kept, oldest first, and the last snapshot while it was connected.
    private func read(
        minutes: Int, _ sensors: [TwoSensorPhone.Sensor], people: LanPeople? = nil, listFailures: Int = 0,
        during: (@Sendable (Int, JugglucoLanSource) async -> Void)? = nil
    ) async throws -> (kept: [Reading], last: LanSnapshot, turns: JugglucoTurns?) {
        let clock = FakeClock(Date(timeIntervalSince1970: Double(Self.t0)), steady: true)
        let dir = FileManager.default.temporaryDirectory.appending(path: "two-sensors-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let file = JSONFileStore<LanPeople>(url: dir.appending(path: "reads.json"))
        if let people { try await file.save(people) }
        let store = InMemoryReadingsStore()
        let running = Mutex<JugglucoLanSource?>(nil)
        let phone = TwoSensorPhone(clock, end: Self.t0 + minutes * 60, sensors) { now in
            if let during, let source = running.withLock({ $0 }) { await during(now, source) }
        }
        let source = JugglucoLanSource(
            http: phone, open: { _ in LanHistory(readings: store) }, kept: nil, people: file, clock: clock,
            interfaces: { [] }, sleep: { _ in try await Task.sleep(for: .seconds(3600)) }, pause: { _ in })
        running.withLock { $0 = source }
        phone.listFailures.withLock { $0 = listFailures }
        await source.set(LanConfig(address: TwoSensorPhone.address))
        var last = LanSnapshot.off
        for await s in await source.snapshots() {
            last = s
            if s.state == .unreachable(TwoSensorPhone.address) { break }
        }
        await source.set(nil)
        return (await store.load(since: .distantPast), last, await file.load()?.turns?[LanPeople.first])
    }

    private static func at(_ r: Reading) -> Int { Int(r.t.timeIntervalSince1970) }

    /// #374: one line has one sensor's values, live and in the history, whichever read last.
    @Test func twoSensorsAtOnceNeverMakeOneLine() async throws {
        let (kept, last, turns) = try await read(minutes: 60, [Self.first(), Self.next()])
        #expect(Set(kept.map(\.mgdl)) == [100])
        #expect(kept.filter { Self.at($0) > Self.t0 }.count == 60)
        #expect(last.pair == JugglucoPair(counts: Self.old, other: Self.new))
        #expect(last.sensor == JugglucoApi.sensor(Data(#"[{"sensor_status":"01-10-26 08:00"}]"#.utf8)))
        #expect(turns?.serial == Self.old)
    }

    /// The first one stops: the other takes its turn 14 minutes later, with a gap no trend goes over.
    @Test func theFirstStopsAndTheOtherTakesItsTurn() async throws {
        let stop = Self.t0 + 1200
        let (kept, last, turns) = try await read(minutes: 60, [Self.first { $0 < stop }, Self.next()])
        let before = kept.filter { $0.mgdl == 100 }.map(Self.at)
        let after = kept.filter { $0.mgdl == 160 }.map(Self.at)
        let gap = try #require(after.min()) - (try #require(before.max()))
        #expect((751...899).contains(gap), "\(gap)")
        #expect(after.max() == Self.t0 + 59 * 60 + 35)
        #expect(last.pair == JugglucoPair(counts: Self.new, other: nil))
        #expect(last.sensor == JugglucoApi.sensor(Data(#"[{"sensor_status":"02-10-26 08:00"}]"#.utf8)))
        #expect(turns?.turns.map(\.serial) == [Self.old, Self.new])
    }

    @Test func outOfReachForTenMinutesIsNoChange() async throws {
        let away = Self.t0 + 600...Self.t0 + 1200
        let (kept, _, _) = try await read(minutes: 60, [Self.first { !away.contains($0) }, Self.next()])
        #expect(Set(kept.map(\.mgdl)) == [100])
    }

    /// Opened again between the two: it goes on with the one that counted, and its history has nothing of the other's.
    @Test func aRestartKeepsTheOneThatCounted() async throws {
        var people = LanPeople()
        people.sensors = [LanPeople.first: [Self.old, Self.new]]
        people.turns = [
            LanPeople.first: JugglucoTurns([
                .init(serial: Self.old, from: Double(Self.t0 - 12 * 86_400)),
                .init(serial: Self.new, from: Double(Self.t0 - 1800)),
            ])
        ]
        let (kept, last, _) = try await read(minutes: 30, [Self.first(), Self.next()], people: people)
        #expect(Set(kept.filter { Self.at($0) >= Self.t0 - 1800 }.map(\.mgdl)) == [160])
        #expect(Set(kept.filter { Self.at($0) < Self.t0 - 1800 }.map(\.mgdl)) == [100])
        #expect(last.pair == JugglucoPair(counts: Self.new, other: Self.old))
    }

    /// Opened again, the other one read last, and the list of both fails once: no reason to change, and nothing mixes.
    @Test func aListThatFailsOnceChangesNothing() async throws {
        var people = LanPeople()
        people.sensors = [LanPeople.first: [Self.old]]
        people.turns = [LanPeople.first: JugglucoTurns([.init(serial: Self.old, from: Double(Self.t0 - 12 * 86_400))])]
        let (kept, last, _) = try await read(
            minutes: 30, [Self.first(), Self.next()], people: people, listFailures: 1)
        #expect(Set(kept.map(\.mgdl)) == [100])
        #expect(last.pair?.counts == Self.old)
    }

    @Test func theOtherOneByHandCountsAtOnceAndStays() async throws {
        let change = Self.t0 + 1200
        let (kept, last, _) = try await read(minutes: 60, [Self.first(), Self.next()]) { now, source in
            if now == change { await source.use(Self.new) }
        }
        #expect(kept.filter { Self.at($0) > change }.allSatisfy { $0.mgdl == 160 })
        #expect(kept.filter { Self.at($0) < change - 60 }.allSatisfy { $0.mgdl == 100 })
        #expect(last.pair == JugglucoPair(counts: Self.new, other: Self.old))
    }

    @Test func jugglucosListIsReadByItsColumnNamesOnlyInMgPerDl() {
        let now = Date(timeIntervalSince1970: 1_798_000_100)
        let head = "Sensorid\tnr\tUnixTime\tYYYY-mm-ddTHH:MM:SS\tTZ\tMin\tmg/dL\tRate\tChangeLabel\n"
        let row = "3MH00OLD001\t7\t1798000000\t2026-12-23T04:26:40\t1\t18725\t112\t-0.4\tFalling\n"
        let e = JugglucoApi.stream(Data((head + row).utf8), now: now)
        #expect(e?.map(\.reading.mgdl) == [112])
        #expect(e?.first?.reading.sensorRate == -0.4)
        #expect(e?.first?.serial == "3MH00OLD001" && e?.first?.life == 18725)
        #expect(JugglucoApi.stream(Data(head.utf8), now: now) == [])
        let mmol = head.replacingOccurrences(of: "mg/dL", with: "mmol/L")
        #expect(JugglucoApi.stream(Data((mmol + row).utf8), now: now) == nil)
        #expect(JugglucoApi.stream(Data("[]".utf8), now: now) == nil)
        let url = JugglucoApi.streamURL(
            URL(string: "http://192.168.1.7:17580")!, from: 1_797_998_200, now: 1_798_000_000)
        #expect(
            url.absoluteString
                == "http://192.168.1.7:17580/x/stream?header&mg/dL&starttime=1797998200&endtime=1798000060")
    }
}
