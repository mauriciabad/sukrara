// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

/// Every follower sequence in contracts/protocol/sync (written by the Android tests, cross-checked with the Python
/// reference): each step's verdict and the final follower state must match. Owner-side files (no `steps`, e.g.
/// owner-conflict.json) and sections (replace-identity.json's `replace`: who the wearer's phone tells, and when it
/// replaces its identity) belong to the wearer's app.
@Suite(.endsInTime) struct SyncFixtureTests {
    static var followerSequences: [String] {
        let dir = Contracts.url("protocol/sync")
        let files = (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []
        return files.filter { $0.hasSuffix(".json") }.sorted().filter { name in
            loadJSON("protocol/sync/\(name)")["steps"] != nil
        }
    }

    @Test(arguments: followerSequences)
    func sequence(_ name: String) throws {
        let fixture = loadJSON("protocol/sync/\(name)")
        let keys = fixture["keys"] as! [String: [String: String]]
        let followerKey = keys[fixture["follower"] as! String]!
        let now = fixture["now"] as! Int
        var state = FollowerState(
            follower: SecretKeyHex(followerKey["sec"]!)!, identity: fixture["identity"] as! String, token: "t",
            code: "0000", pair: nil, me: Profile(name: "Mac", avatar: nil), wearer: nil,
            relays: Wire.defaultRelays)
        state.status = .requested
        let crypto = NostrSDKCrypto()
        var session = try FollowerSession(state: state, crypto: crypto, clock: nil)
        let identitySecret = try #require(
            keys.values.first { $0["pub"] == fixture["identity"] as? String }.flatMap { SecretKeyHex($0["sec"]!) })
        let events = fixture["events"] as! [String: Any]
        var readings: [Int: WireReading] = [:]
        var treatments: [String: TreatmentPayload] = [:]
        var sensor: SensorLife?
        var settings: SettingsPayload?
        var alerts = 0
        var status: WearerStatus?
        var pump: PumpPayload?
        var pumpHours: [Int: [Int]] = [:]
        for (i, step) in (fixture["steps"] as! [[String: Any]]).enumerated() {
            if step["restart"] as? Bool == true {
                // A relaunch: the state goes through the Keychain format; seen ids and rekey throttles are forgotten.
                session = try FollowerSession(
                    state: FollowerState.decode(session.state.encoded()), crypto: crypto, clock: nil)
                continue
            }
            let label = "\(name) step \(i) \(step["event"] as! String)"
            let event = try #require(SignedEvent.decode(json: JSONText.encode(events[step["event"] as! String]!)))
            let outcome = session.receive(event, now: now)
            #expect(outcome.verdict.description == step["expect"] as? String, "\(label)")
            let have = try outcome.publish.map { wrap in
                let body =
                    try JSONSerialization.jsonObject(
                        with: Data(try crypto.unwrap(wrap, with: identitySecret).content.utf8)) as? [String: Any]
                #expect(body?["type"] as? String == "rekey", "\(label)")
                return body?["have"] as? String
            }
            #expect(have == ((step["rekey"] as? String).map { [$0] } ?? []), "\(label) rekey")
            // the app to update after this step (THE VERSION RULE): "this", "wearer" or null, checked when given
            if step.keys.contains("update") {
                #expect(session.update?.rawValue == step["update"] as? String, "\(label) update")
            }
            for delta in outcome.deltas {
                switch delta {
                case .readings(let rs): for r in rs where readings[r.t] == nil { readings[r.t] = r }
                case .treatment(let t, _, _, _): treatments[t.id] = t
                case .sensor(let s): sensor = s
                case .settings(let s): settings = s
                case .alert: alerts += 1
                case .wearerStatus(let s): status = s
                case .pump(let p): pump = p
                case .pumpRows(let hour, let r):
                    pumpHours[hour] = [
                        r.iob.count, r.doses.count, r.intervals.count, r.modes.count, r.parts.count, r.alarms.count,
                    ]
                case .status, .roster: break
                }
            }
        }
        let expected = fixture["expected"] as! [String: Any]
        #expect(session.update?.rawValue == expected["update"] as? String, "\(name) update")
        #expect(session.state.status.rawValue == expected["status"] as? String, "\(name)")
        #expect(session.state.epochs.map(\.n).sorted() == expected["epochs"] as? [Int], "\(name)")
        #expect(session.state.devices == expected["devices"] as? [String], "\(name)")
        #expect(session.state.writers == expected["writers"] as? [String], "\(name)")
        // the wearer's profile: a roster without one keeps the last one (PROTOCOL-v2 Profiles)
        #expect(
            session.state.wearer.map { JSONText.encode($0.wireObject()) }
                == (expected["wearer"] as? [String: Any]).map { JSONText.encode($0) }, "\(name) wearer")
        let gotReadings = readings.values.sorted { $0.t < $1.t }.map { r -> [Double?] in
            [Double(r.t), Double(r.sgv), r.rate]
        }
        let wantReadings = (expected["readings"] as! [[Any]]).map { row in row.map { JSONNumber.double($0) } }
        #expect(gotReadings == wantReadings, "\(name)")
        if let s = expected["sensor"] as? [String: Int] {
            #expect(sensor == SensorLife(start: s["ss"]!, end: s["se"]!, warmupEnd: s["sw"]!), "\(name)")
        } else {
            #expect(sensor == nil, "\(name)")
        }
        let gotTreatments = treatments.values.sorted { $0.id < $1.id }.map {
            JSONText.encode(["id": $0.id, "k": $0.kind, "a": $0.amount, "u": $0.u, "o": $0.origin, "del": $0.deleted])
        }
        let wantTreatments = (expected["treatments"] as! [[String: Any]]).map {
            JSONText.encode($0.merging(["a": JSONNumber.double($0["a"]) ?? 0]) { $1 })
        }
        #expect(gotTreatments == wantTreatments, "\(name)")
        if let s = expected["settings"] as? [String: Any] {
            #expect(settings?.u == s["u"] as? Int, "\(name)")
            let body = try JSONSerialization.jsonObject(with: Data((settings?.json ?? "{}").utf8)) as? [String: Any]
            #expect(JSONText.encode(body?["graph"] ?? [:]) == JSONText.encode(s["graph"] ?? [:]), "\(name)")
            #expect(JSONText.encode(body?["alerts"] ?? [:]) == JSONText.encode(s["alerts"] ?? [:]), "\(name)")
        } else {
            #expect(settings == nil, "\(name)")
        }
        #expect(alerts == expected["alerts"] as? Int, "\(name)")
        // the wearer's newest source status (PROTOCOL-v2 "Source status", #265), kept in the Keychain state too
        if let s = expected["sourceStatus"] as? [String: Any] {
            let want = WearerStatus(
                src: s["src"] as! String, st: s["st"] as! String, sensor: s["sensor"] as? String,
                until: s["until"] as? Int, every: s["every"] as! Int, at: s["at"] as! Int)
            #expect(status == want, "\(name) sourceStatus")
            #expect(session.state.wearerStatus == want, "\(name) sourceStatus kept")
        } else {
            #expect(status == nil && session.state.wearerStatus == nil, "\(name) sourceStatus")
        }
        // the wearer's pump (PROTOCOL-v2 "Pump", sharing 4): the newest event, kept in the Keychain state too
        if expected.keys.contains("pump") {
            if let want = expected["pump"] as? [String: Any] {
                #expect(pump == session.state.pump?.payload, "\(name) pump kept")
                let st = pump?.status
                let got: [String: Any?] = [
                    "at": session.state.pump?.at, "src": pump?.source?.id, "model": st?.model,
                    "algo": st.map { $0.algorithm.rawValue }, "t": st?.t, "iob": st?.iob?.units,
                    "uh": st?.delivery?.rate, "usual": st?.usual, "peak": st?.peak, "dose": pump?.rows.doses.count,
                    "ivl": pump?.rows.intervals.count, "mode": pump?.rows.modes.count,
                    "part": pump?.rows.parts.count,
                ]
                for (key, value) in want {
                    let have = got[key] ?? nil
                    if let n = JSONNumber.double(value) {
                        #expect(have.flatMap { Double("\($0)") } == n, "\(name) pump \(key)")
                    } else if let text = value as? String {
                        #expect(have as? String == text, "\(name) pump \(key)")
                    } else {
                        #expect(have == nil, "\(name) pump \(key)")
                    }
                }
            } else {
                #expect(pump == nil && session.state.pump == nil, "\(name) pump")
            }
        }
        if let want = expected["pumpHours"] as? [[Int]] {
            #expect(pumpHours.keys.sorted().map { [$0] + pumpHours[$0]! } == want, "\(name) pumpHours")
        }
    }
}

enum JSONNumber {
    static func double(_ value: Any?) -> Double? { (value as? NSNumber).map(\.doubleValue) }
}
