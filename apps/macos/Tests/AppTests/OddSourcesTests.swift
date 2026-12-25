// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraApp

/// `OddNumbersTests` with the sources themselves: each asks a service made up here, whose answer has one number out of all
/// sense, keeps what it heard, and starts again on its files. Then the files: each of their numbers odd, and a start on them.
@Suite(.serialized) struct OddSourcesTests {
    typealias Heard = OddNumbersTests.Heard
    nonisolated static let now = 1_792_000_000.0

    /// A source waits for its next round: this one is over.
    nonisolated final class Rounds: Sendable {
        private let waits = Mutex(0)
        func sleep(_ seconds: Double) async throws {
            waits.withLock { $0 += 1 }
            try await Task.sleep(for: .seconds(3600))
        }
        func over() async -> Bool {
            for _ in 0..<1500 {
                if waits.withLock({ $0 > 0 }) { return true }
                try? await Task.sleep(for: .milliseconds(2))
            }
            return false
        }
    }

    nonisolated static func data(_ json: Any) -> Data {
        try! JSONSerialization.data(withJSONObject: json, options: .fragmentsAllowed)
    }

    /// A source on `folder`, answered with `message`: what it said.
    typealias Run = (_ message: Any, _ folder: URL, _ clock: FakeClock) async -> Heard?

    static func each(_ source: String, _ message: Any, run: Run) async {
        let files = FileManager.default
        let clock = FakeClock(Date(timeIntervalSince1970: now))
        func start(_ what: String, _ message: Any, _ folder: URL, hears: Bool = false) async {
            if OddNumbersTests.skips("", what) { return }
            OddNumbers.running(what)
            let heard = await run(message, folder, clock)
            if hears { #expect(heard?.readings.isEmpty == false || heard?.pump != nil, "\(what)") }
            if let heard { OddNumbersTests.Rig(now).hear(heard) }
        }
        let good = files.temporaryDirectory.appending(path: "odd-\(UUID().uuidString)")
        defer { try? files.removeItem(at: good) }
        await start("\(source): the message itself", message, good, hears: true)
        var n = 0
        for v in OddNumbers.variants(message, texts: false) {
            let folder = files.temporaryDirectory.appending(path: "odd-\(UUID().uuidString)")
            await start("\(source): \(v.what)", v.message, folder)
            await start("\(source), a start after \(v.what)", message, folder)
            try? files.removeItem(at: folder)
            n += 1
        }
        print("\(source): \(n) numbers")
        // its files
        n = 0
        for file in files.enumerator(at: good, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? [] {
            guard let was = try? Data(contentsOf: file) else { continue }
            for v in damaged(was) {
                let folder = files.temporaryDirectory.appending(path: "odd-\(UUID().uuidString)")
                try! files.copyItem(at: good, to: folder)
                let path = file.path.replacing(good.path, with: folder.path)
                try! v.data.write(to: URL(filePath: path.replacing("/private/var", with: "/var")))
                await start("\(source), \(file.lastPathComponent)\(v.what)", message, folder)
                try? files.removeItem(at: folder)
                n += 1
            }
        }
        print("\(source): \(n) numbers in its files")
    }

    /// A file's bytes with one of its numbers odd.
    nonisolated static func damaged(_ data: Data) -> [(what: String, data: Data)] {
        if let json = try? JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed) {
            return OddNumbers.variants(json, texts: false).map { ($0.what, Self.data($0.message)) }
        }
        let lines = String(decoding: data, as: UTF8.self).split(separator: "\n", omittingEmptySubsequences: false)
        return lines.indices.prefix(4).flatMap { i -> [(what: String, data: Data)] in
            if let json = try? JSONSerialization.jsonObject(with: Data(lines[i].utf8)) {
                return OddNumbers.variants(json, texts: false).map { v in
                    var all = lines
                    all[i] = Substring(String(decoding: Self.data(v.message), as: UTF8.self))
                    return ("[\(i)]\(v.what)", Data(all.joined(separator: "\n").utf8))
                }
            }
            let fields = lines[i].split(separator: ",", omittingEmptySubsequences: false)
            return fields.indices.filter { Double(fields[$0]) != nil }.flatMap { f in
                OddNumbers.numbers.map { n in
                    var (all, row) = (lines, fields)
                    row[f] = Substring(n.stringValue)
                    all[i] = Substring(row.joined(separator: ","))
                    return ("[\(i)][\(f)] = \(n)", Data(all.joined(separator: "\n").utf8))
                }
            }
        }
    }

    // MARK: the sources

    @Test func nightscout() async {
        func ms(_ ago: Double) -> Double { (Self.now - ago) * 1000 }
        let message: [String: Any] = [
            "entries": [
                ["type": "sgv", "sgv": 131, "date": ms(60), "delta": 2], ["type": "sgv", "sgv": 128, "date": ms(360)],
            ],
            "treatments": [
                ["_id": "a1", "eventType": "Meal Bolus", "insulin": 4.5, "carbs": 40, "date": ms(600)],
                [
                    "_id": "a2", "eventType": "Temp Basal", "date": ms(1200), "duration": 30, "absolute": 0.8,
                    "percent": -20,
                ],
            ],
            "sensor": [["_id": "s1", "eventType": "Sensor Start", "date": ms(172_800)]],
            "devicestatus": [
                [
                    "_id": "d1", "device": "openaps://phone", "date": ms(120), "uploaderBattery": 74,
                    "openaps": ["iob": ["iob": 1.25]],
                    "pump": [
                        "reservoir": 112, "battery": ["percent": 60],
                        "extended": ["BaseBasalRate": 0.8, "TempBasalRemaining": 12],
                    ],
                ]
            ],
            "profile": [
                "defaultProfile": "D", "date": ms(500_000),
                "store": [
                    "D": [
                        "basal": [["timeAsSeconds": 0, "value": 0.8]],
                        "target_low": [["timeAsSeconds": 0, "value": 90]],
                    ]
                ],
            ],
        ]
        await Self.each("nightscout", message, run: Self.nightscoutSource)
    }

    /// A site as `message` has it, read by the app's own source on `folder`; no answer at all when it is empty.
    static func nightscoutSource(_ message: Any, _ folder: URL, _ clock: FakeClock) async -> Heard? {
        let m = message as! [String: Any]
        func part(_ key: String) -> Data { data(m[key] ?? [Any]()) }
        let (entries, treatments, sensor) = (part("entries"), part("treatments"), part("sensor"))
        let (status, profile) = (part("devicestatus"), part("profile"))
        let silent = m.isEmpty
        let rounds = Rounds()
        let source = NightscoutSource(
            http: FakeNightscoutHTTP { r in
                if silent { return nil }
                if r.path.hasPrefix("/api/v2/authorization/request/") {
                    return FakeNightscoutHTTP.json(#"{"token":"jwt","exp":1900000000}"#)
                }
                switch r.path {
                case "/api/v1/entries/sgv.json": return (200, entries, [:])
                case "/api/v1/devicestatus.json": return (200, status, [:])
                case let p where p.hasPrefix("/api/v1/profile"): return (200, profile, [:])
                case "/api/v1/treatments.json":
                    switch r.query("find[eventType]") {
                    case nil: return (200, r.query("find[identifier]") == nil ? treatments : Data("[]".utf8), [:])
                    case "Sensor Start": return (200, sensor, [:])
                    default: return (200, Data("[]".utf8), [:])
                    }
                default: return (404, Data(), [:])
                }
            }, kept: folder, clock: clock, sleep: rounds.sleep, pause: { _ in })
        await source.set(NightscoutConfig(site: "https://ns.example.org", secret: "sukrara-0123456789abcdef"))
        #expect(await rounds.over())
        var heard = Heard()
        for await s in await source.snapshots() {
            heard = Heard(readings: s.readings, sensor: s.sensor, treatments: s.treatments)
            if let info = s.pump { for await u in await source.pumpUpdates() { heard.pump = (info, u); break } }
            break
        }
        await source.set(nil)
        return heard
    }

    /// A long-acting dose no one gives, in a site's note, ended the app, and again at every start: it was in the log by then.
    /// It is the note it is, and the dose kept of it goes.
    @Test func theNoteThatEndedTheApp() async throws {
        let text = "Long-acting insulin 99999999999999999999 U"
        func site(_ notes: String) -> [String: Any] {
            [
                "entries": [["type": "sgv", "sgv": 131, "date": (Self.now - 60) * 1000]],
                "treatments": [
                    [
                        "_id": "a1", "eventType": "Note", "insulinType": "long-acting", "notes": notes,
                        "date": (Self.now - 600) * 1000,
                    ]
                ],
            ]
        }
        let folder = FileManager.default.temporaryDirectory.appending(path: "odd-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: folder) }
        let clock = FakeClock(Date(timeIntervalSince1970: Self.now))
        func start(_ message: [String: Any]) async throws -> [Treatment] {
            let heard = try #require(await Self.nightscoutSource(message, folder, clock))
            OddNumbersTests.Rig(Self.now).hear(heard)
            return heard.treatments.filter { !$0.del }
        }
        OddNumbers.running("the note, a dose of 12 U")
        #expect(try await start(site("Long-acting insulin 12 U")).map(\.a) == [12])
        // the log as an app that took it for a dose has left it
        let files =
            FileManager.default.enumerator(at: folder, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? []
        let log = try #require(
            files.first { (try? String(contentsOf: $0, encoding: .utf8))?.contains("\"a\":12") == true })
        let kept = try String(contentsOf: log, encoding: .utf8)
        try kept.replacing("\"a\":12", with: "\"a\":99999999999999999999").write(
            to: log, atomically: true, encoding: .utf8)
        OddNumbers.running("the note, a start on its dose without the site")
        #expect(try await start([:]).map(\.a) == [1e20])
        OddNumbers.running("the note, a start on its dose with the site")
        #expect(try await start(site(text)).map { [$0.k.rawValue, $0.n] } == [["note", text]])
        OddNumbers.running("the note, one more start")
        #expect(try await start(site(text)).map { [$0.k.rawValue, $0.n] } == [["note", text]])
    }

    @Test func libreLinkUp() async {
        let start = Int(Self.now)
        let message: [String: Any] = [
            "login": [
                "status": 0,
                "data": [
                    "user": ["id": "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"],
                    "authTicket": ["token": "tok", "expires": start + 3600],
                ],
            ],
            "graph": [
                "status": 0,
                "data": [
                    "connection": [
                        "firstName": "Ana", "lastName": "Example",
                        "sensor": ["sn": "0D00ABC123", "a": start - 172_800],
                        "glucoseMeasurement": [
                            "FactoryTimestamp": AppModelLibreLinkUpTests.time(
                                Date(timeIntervalSince1970: Self.now - 60)),
                            "ValueInMgPerDl": 131, "TrendArrow": 4,
                        ],
                    ],
                    "graphData": [
                        [
                            "FactoryTimestamp": AppModelLibreLinkUpTests.time(
                                Date(timeIntervalSince1970: Self.now - 600)),
                            "ValueInMgPerDl": 124,
                        ]
                    ],
                ],
            ],
        ]
        await Self.each("librelinkup", message) { message, folder, clock in
            let m = message as! [String: Any]
            let (login, graph) = (Self.data(m["login"]!), Self.data(m["graph"]!))
            let rounds = Rounds()
            let ana = AppModelLibreLinkUpTests.ana
            let source = LibreLinkUpSource(
                http: FakeLibreLinkUpHTTP { r in
                    if r.path == "/llu/auth/login" { return (200, login, [:]) }
                    if r.path == "/llu/connections" {
                        return FakeLibreLinkUpHTTP.json(
                            #"{"status":0,"data":[{"patientId":"\#(ana)","firstName":"Ana","lastName":"Example"}]}"#)
                    }
                    return (200, graph, [:])
                }, directory: folder, kept: folder.appending(path: "kept"), secrets: InMemorySecretStore(),
                clock: clock,
                sleep: rounds.sleep)
            let signedIn = await source.connect(email: "alex@example.com", password: "pw")
            await source.set(LibreLinkUpConfig(patient: ana))
            // a sign-in that is refused, by a status that isn't 0, starts no round
            if case .connected = signedIn { #expect(await rounds.over()) }
            var heard = Heard()
            for await s in await source.snapshots() {
                heard = Heard(readings: s.readings, sensor: s.sensor?.sensor, treatments: s.treatments)
                break
            }
            await source.set(nil)
            return heard
        }
    }

    @Test func dexcomShare() async {
        let message: [Any] = [60, 360, 660].map { ago in
            ["WT": Double((Self.now - ago) * 1000), "Value": 120.0, "Trend": 4]
        }
        await Self.each("dexcom share", message) { message, folder, clock in
            let http = FakeDexcomShareHTTP(clock: clock)
            // its time is a number inside a text
            let list = (message as! [[String: Any]]).map { r -> [String: Any] in
                var r = r
                let ms = r["WT"] as! NSNumber
                r["WT"] = "Date(\(CFNumberIsFloatType(ms) ? String(format: "%.0f", ms.doubleValue) : ms.stringValue))"
                return r
            }
            let body = String(decoding: Self.data(list), as: UTF8.self)
            http.change { $0.read = (200, body) }
            let rounds = Rounds()
            let source = DexcomShareSource(
                http: http, directory: folder, kept: folder.appending(path: "kept"), secrets: InMemorySecretStore(),
                clock: clock, sleep: rounds.sleep)
            _ = await source.connect(region: .ous, name: "ana", password: FakeDexcomShareHTTP.password)
            await source.set(DexcomShareConfig(account: FakeDexcomShareHTTP.identity("ana")))
            #expect(await rounds.over())
            var heard = Heard()
            for await s in await source.snapshots() {
                heard = Heard(readings: s.readings, treatments: s.treatments)
                break
            }
            await source.set(nil)
            return heard
        }
    }

    @Test func juggluco() async {
        let message: [Any] = [60, 120, 180].map { ago in
            ["_id": "3MH00ABCDE#\(ago)", "date": (Self.now - ago) * 1000, "sgv": 110, "delta": 1, "direction": "Flat"]
        }
        await Self.each("juggluco", message) { message, folder, clock in
            let entries = Self.data(message)
            let live = Self.data(
                (message as! [[String: Any]]).first.map {
                    [
                        "timestamp": $0["date"]!, "glucoseMgDl": $0["sgv"]!, "rateMgDlPerMinute": $0["delta"]!,
                        "recordId": $0["sgv"]!,
                    ]
                }!)
            let mac = [LanInterface(address: LanAddress("192.168.1.10")!, netmask: LanAddress("255.255.255.0")!)]
            let rounds = Rounds()
            let source = JugglucoLanSource(
                http: FakeLanHTTP(
                    answer: { url, _ in
                        guard url.host() == "192.168.1.50" else { return nil }
                        if url.path().hasSuffix("status.json") { return (200, Data(#"{"name": "Juggluco"}"#.utf8)) }
                        return url.path().hasSuffix(".json") ? (200, entries) : (404, Data())
                    },
                    live: { url in
                        url.host() == "192.168.1.50"
                            ? (200, ["event: glucose", "data: " + String(decoding: live, as: UTF8.self), ""]) : nil
                    }),
                open: { who in
                    LanHistory(
                        readings: ReadingsFileStore(
                            directory: KeptHistory.folder(KeptHistory.id(.lanJuggluco, who), in: folder), clock: clock))
                }, kept: folder, people: nil, clock: clock, interfaces: { mac },
                sleep: rounds.sleep, pause: { _ in })
            await source.set(LanConfig())
            var heard = Heard()
            for await s in await source.snapshots() where !s.readings.isEmpty || s.state != .looking {
                heard = Heard(readings: s.readings, sensor: s.sensor)
                break
            }
            // what comes live, and the history's
            try? await Task.sleep(for: .milliseconds(20))
            for await s in await source.snapshots() {
                heard = Heard(readings: s.readings, sensor: s.sensor)
                break
            }
            await source.set(nil)
            return heard
        }
    }
}
