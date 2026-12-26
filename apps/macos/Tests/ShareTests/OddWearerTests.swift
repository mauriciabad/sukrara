// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

/// The follow itself as the app runs it, on its own stores: every kind of event of the wearer's phone, sealed and signed as it
/// does, each of their numbers once far out of all sense, and then a start on what was kept.
@Suite(.serialized, .endsInTime) struct OddWearerTests {
    let v = OgsVectors.shared
    let crypto = NostrSDKCrypto()

    /// Each kind of message, its `d` or `c` tag, and its author.
    func messages() throws -> [(name: String, kind: UInt16, tags: [[String]], by: String, body: [String: Any])] {
        func body(_ event: String) -> [String: Any] {
            try! JSONSerialization.jsonObject(with: Data((v.plaintext(event)!["content"] as! String).utf8))
                as! [String: Any]
        }
        var chunk = body("chunk")
        chunk["r"] = (chunk["r"] as! [Any]).prefix(2).map { $0 }
        let entry = body("treatment-owner"), hour = chunk["h"] as! Int, now = v.now
        chunk["p"] = [
            "iob": [[hour, 1.4]], "dose": [[hour + 5, 0.05, 0]], "mode": [Any](),
            "ivl": [
                ["k": "temp", "start": hour, "end": hour + 900, "exp": hour + 1800, "uh": 0.8, "pct": 80, "u": 0.2]
            ],
            "part": [["k": "insulin", "life": 3, "start": hour, "by": "pump"]],
            "alarm": [["k": "insulin_low", "t": hour]],
        ]
        let pump: [String: Any] = [
            "v": Wire.version, "type": "pump", "model": "minimed_780g", "algo": "pump", "t": now - 60,
            "src": [
                "id": "minimed", "rank": "online", "every": 300, "delay": 90, "bw": 60,
                "caps": ["iob", "max", "bolus"],
            ],
            "dlv": ["k": "automated", "uh": 0.85, "until": now + 600, "t": now - 60],
            "iob": ["u": 1.35, "counts": "bolus", "t": now - 60], "ins": ["u": 112, "min": 50, "t": now - 60],
            "bat": ["pct": 80, "chg": false, "t": now - 60], "max": 3,
        ]
        let status: [String: Any] = [
            "v": Wire.version, "type": "status", "src": "librelinkup", "st": "maintenance", "until": now + 600,
            "every": 300,
        ]
        let settings: [String: Any] = [
            "v": Wire.version, "type": "settings", "u": now * 1000, "graph": ["low": 65],
            "alerts": ["night": ["from": 1380, "to": 420]],
        ]
        return [
            ("roster", Wire.kindData, [["d", Wire.rosterD(sid: v.sid)]], "I", body("roster-1")),
            ("live", Wire.kindLive, [], "D", body("live")),
            ("alert", Wire.kindAlert, [], "D", body("alert")),
            (
                "chunk", Wire.kindData,
                [["d", Wire.chunkD(sid: v.sid, hour: hour)], ["c", Wire.glucoseC(sid: v.sid)]],
                "D", chunk
            ),
            (
                "treatment", Wire.kindData,
                [
                    ["d", Wire.treatmentD(sid: v.sid, id: entry["id"] as! String)],
                    ["c", Wire.treatmentsC(sid: v.sid)],
                ], "D", entry
            ),
            ("settings", Wire.kindData, [["d", Wire.settingsD(sid: v.sid)]], "D", settings),
            ("status", Wire.kindData, [["d", Wire.statusD(sid: v.sid)]], "D", status),
            ("pump", Wire.kindData, [["d", Wire.pumpD(sid: v.sid)]], "D", pump),
        ]
    }

    func event(_ kind: UInt16, _ tags: [[String]], by: String, _ body: Any, at: Int) throws -> SignedEvent {
        let author = v.secret(by), group = v.pub("G1")
        return try crypto.sign(
            kind: kind, content: crypto.nip44Encrypt(JSONText.encode(body), from: author, to: group),
            tags: tags + [["gk", Wire.gk(groupPublicKey: group)]], createdAt: at, with: author)
    }

    func active() -> FollowerState {
        var state = FollowerState(
            follower: v.secret("F"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .active
        state.sid = v.sid
        state.epochs = [.init(n: 1, g: v.secret("G1"))]
        state.devices = [v.pub("D")]
        return state
    }

    @Test func anAbsurdNumberNeverEndsTheFollow() async throws {
        let secrets = InMemorySecretStore()
        secrets.write(try active().encoded(), account: KeychainStore.followerAccount)
        let h = RuntimeHarness(now: v.now, secrets: secrets)
        defer { try? FileManager.default.removeItem(at: h.directory) }
        await h.runtime.start()
        var n = 0, taken: [String: Int] = [:]
        for m in try messages() {
            // the message itself is one this app takes
            var fresh = try FollowerSession(state: active(), crypto: crypto, clock: nil)
            let good = fresh.receive(try event(m.kind, m.tags, by: m.by, m.body, at: v.now - 30), now: v.now)
            if case .accepted = good.verdict {} else { Issue.record("\(m.name): \(good.verdict)") }
            for (i, v) in OddNumbers.variants(m.body, texts: false).enumerated() {
                let what = "another Sukrara, \(m.name): \(v.what)"
                OddNumbers.running(what)
                var tags = m.tags
                if m.name == "chunk", let hour = (v.message as? [String: Any])?["h"] as? NSNumber {
                    // its own, or it isn't read further
                    tags[0] = ["d", Wire.chunkD(sid: self.v.sid, hour: hour.intValue)]
                }
                for at in [self.v.now - 29 + i % 25, 0, .max] {
                    let e = try event(m.kind, tags, by: m.by, v.message, at: at)
                    var one = try FollowerSession(state: active(), crypto: crypto, clock: nil)
                    if case .accepted = one.receive(e, now: self.v.now).verdict { taken[m.name, default: 0] += 1 }
                    _ = (one.filters(now: self.v.now, newestStored: nil), one.canWrite, try? one.state.encoded())
                    // the state it left is what a start begins with
                    var again = try FollowerSession(state: one.state, crypto: crypto, clock: nil)
                    _ = again.receive(e, now: self.v.now + 3600)
                    OddNumbers.running("over a relay, one before \(what)")
                    await h.hub.push(e)
                    n += 1
                }
            }
        }
        print(
            "another Sukrara: \(n) events, taken: \(taken.sorted { $0.key < $1.key }.map { "\($0.key) \($0.value)" })")
        #expect(n > 500)
        // the runtime heard them all: this one, the newest, is the last
        let last = try event(
            Wire.kindLive, [], by: "D", ["v": Wire.version, "t": v.now - 1, "sgv": 143], at: v.now)
        OddNumbers.running("over a relay, the last ones")
        await h.hub.push(last)
        let recent = Date(timeIntervalSince1970: Double(v.now - 60))
        #expect(await eventually { (try? await h.stores.readings.load(since: recent))?.last?.mgdl == 143 })
        await h.runtime.stop()
        OddNumbers.running("a start on what the follow kept")
        let next = RuntimeHarness(now: v.now + 60, secrets: secrets, directory: h.directory)
        await next.runtime.start()
        #expect(await eventually { (try? await next.stores.readings.load(since: recent))?.last?.mgdl == 143 })
        await next.runtime.stop()
    }
}
