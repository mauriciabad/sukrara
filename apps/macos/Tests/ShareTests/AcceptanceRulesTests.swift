// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

/// The follower acceptance rules: the OGS 27-step scenario (every verdict + the final state) and the cases it lacks.
@Suite(.endsInTime) struct AcceptanceRulesTests {
    let v = OgsVectors.shared
    let crypto = NostrSDKCrypto()

    func session(status: LinkStatus = .requested, clock: (any TimeSource)? = nil) throws -> FollowerSession {
        var state = FollowerState(
            follower: v.secret("F"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = status
        return try FollowerSession(state: state, crypto: crypto, clock: clock)
    }

    @Test func ogsScenario() throws {
        let scenario = v.raw["scenario"] as! [String: Any]
        let now = scenario["now"] as! Int
        var follower = try session()
        var readings = Set<Int>()
        var treatments: [String: TreatmentPayload] = [:]
        var sensor: SensorLife?
        var alerts = 0
        for (i, step) in (scenario["steps"] as! [[String: String]]).enumerated() {
            let outcome = follower.receive(v.event(step["event"]!), now: now)
            #expect(outcome.verdict.description == step["expect"], "step \(i) \(step["event"]!)")
            for delta in outcome.deltas {
                switch delta {
                case .readings(let rs): rs.forEach { readings.insert($0.t) }
                case .treatment(let t, _, _, _): treatments[t.id] = t
                case .sensor(let s): sensor = s
                case .alert: alerts += 1
                default: break
                }
            }
        }
        let final = scenario["final"] as! [String: Any]
        #expect(follower.state.status.rawValue == final["status"] as? String)
        #expect(follower.state.epochs.map(\.n).sorted() == final["epochs"] as? [Int])
        #expect(readings.count == final["readings"] as? Int)
        #expect(treatments.count == final["treatments"] as? Int)
        #expect(treatments.values.filter(\.deleted).count == final["deleted"] as? Int)
        #expect(follower.state.writers == final["writers"] as? [String])
        let s = final["sensor"] as! [String: Int]
        #expect(sensor == SensorLife(start: s["ss"]!, end: s["se"]!, warmupEnd: s["sw"]!))
        #expect(alerts == final["alerts"] as? Int)
    }

    @Test func keyDeliveryActivatesAndAsksToResubscribe() throws {
        var follower = try session()
        let outcome = follower.receive(v.event("key-1"), now: v.now)
        #expect(outcome.verdict == .accepted("key"))
        #expect(outcome.deltas == [.status(.active)])
        #expect(outcome.resubscribe)
        #expect(follower.state.sid == v.sid)
        #expect(
            follower.filters(now: v.now, newestStored: nil).keys.sorted() == [
                "chunks", "inbox", "live", "roster", "settings", "treatments",
            ])
    }

    @Test func unknownEpochIsReadableAfterTheKeyArrives() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("roster-1"), now: v.now)
        let early = v.event("live-epoch-2-early")
        #expect(follower.receive(early, now: v.now).verdict == .ignored("unknown-epoch"))
        _ = follower.receive(v.event("key-2"), now: v.now)
        _ = follower.receive(v.event("roster-2"), now: v.now)
        #expect(follower.receive(early, now: v.now).verdict == .accepted("live"))
    }

    @Test func rekeyRequestOnlyFromTheStreamAndThrottled() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("roster-1"), now: v.now)
        // Signed by roster device D under unknown epoch 2, but older than the key delivery: a backfill, not a missed
        // rotation.
        let early = v.event("live-epoch-2-early")
        #expect(follower.receive(early, now: v.now).verdict == .ignored("unknown-epoch"))
        #expect(follower.receive(early, now: v.now).publish.isEmpty)
        let newer = try crypto.sign(
            kind: Wire.kindLive, content: "x", tags: [["gk", early.tag("gk")!]], createdAt: v.now + 10,
            with: v.secret("D"))
        let first = follower.receive(newer, now: v.now)
        #expect(first.publish.count == 1)
        let wrap = try #require(first.publish.first)
        let rumor = try crypto.unwrap(wrap, with: v.secret("I"))
        #expect(rumor.sender == v.pub("F"))
        #expect(rumor.kind == Wire.kindToOwner)
        #expect(rumor.content.contains("\"type\":\"rekey\""))
        // `have` names the newest gk held (epoch 1), not the unknown one: the OGS vectors' rekey request.
        #expect(rumor.content.contains("\"have\":\"\(Wire.gk(groupPublicKey: v.pub("G1")))\""))
        let vector = try #require(v.plaintext("rekey-request")?["rumor"] as? [String: Any])
        func body(_ json: String?) throws -> NSDictionary? {
            try JSONSerialization.jsonObject(with: Data((json ?? "").utf8)) as? NSDictionary
        }
        #expect(try body(rumor.content) == body(vector["content"] as? String))
        #expect(wrap.expiration == v.now + Wire.ttlRequest)
        #expect(follower.receive(newer, now: v.now + 60).publish.isEmpty)
        #expect(follower.receive(newer, now: v.now + Wire.rekeyInterval).publish.count == 1)
    }

    @Test func strangersUnknownEpochSendsNothing() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        let event = try crypto.sign(
            kind: Wire.kindLive, content: "x", tags: [["gk", "deadbeef"]], createdAt: v.now, with: v.secret("X"))
        let outcome = follower.receive(event, now: v.now)
        #expect(outcome.verdict == .ignored("unknown-epoch"))
        #expect(outcome.publish.isEmpty)
    }

    @Test func settingsNewestUWinsFromDevicesOnly() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("roster-1"), now: v.now)
        func settings(u: Int, by signer: String, d: String? = nil, createdAt: Int) throws -> SignedEvent {
            let body = "{\"v\":5,\"type\":\"settings\",\"u\":\(u),\"graph\":{},\"alerts\":{}}"
            let content = try crypto.nip44Encrypt(body, from: v.secret(signer), to: v.pub("G1"))
            return try crypto.sign(
                kind: Wire.kindData, content: content,
                tags: [["d", d ?? Wire.settingsD(sid: v.sid)], ["gk", Wire.gk(groupPublicKey: v.pub("G1"))]],
                createdAt: createdAt, with: v.secret(signer))
        }
        let first = follower.receive(try settings(u: 100, by: "D", createdAt: v.now - 10), now: v.now)
        #expect(first.verdict == .accepted("settings"))
        guard case .settings(let s) = first.deltas.first else { Issue.record("no settings delta"); return }
        #expect(s.u == 100)
        #expect(
            follower.receive(try settings(u: 100, by: "D", createdAt: v.now - 9), now: v.now).verdict
                == .ignored("settings-older"))
        #expect(
            follower.receive(try settings(u: 99, by: "D", createdAt: v.now - 8), now: v.now).verdict
                == .ignored("settings-older"))
        #expect(
            follower.receive(try settings(u: 200, by: "X", createdAt: v.now - 7), now: v.now).verdict
                == .rejected("author-not-device"))
        #expect(
            follower.receive(try settings(u: 201, by: "D", createdAt: v.now - 6), now: v.now).verdict
                == .accepted("settings"))
        #expect(follower.state.settingsU == 201)
    }

    /// The wearer's phone corrects its newest reading under one time; an older event that comes last changes nothing.
    @Test func aCorrectedReadingHoldsWhicheverEventComesLast() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("roster-1"), now: v.now)
        func live(_ sgv: Int, at: Int) throws -> [FollowerSession.Delta] {
            let body = "{\"v\":5,\"t\":\(v.now - 60),\"sgv\":\(sgv),\"r\":null,\"dev\":\"x\"}"
            let content = try crypto.nip44Encrypt(body, from: v.secret("D"), to: v.pub("G1"))
            let event = try crypto.sign(
                kind: Wire.kindLive, content: content, tags: [["gk", Wire.gk(groupPublicKey: v.pub("G1"))]],
                createdAt: at, with: v.secret("D"))
            return follower.receive(event, now: v.now).deltas
        }
        func said(_ deltas: [FollowerSession.Delta]) -> [Int] {
            deltas.flatMap { d in if case .readings(let rs) = d { rs.map(\.sgv) } else { [Int]() } }
        }
        #expect(said(try live(72, at: v.now - 30)) == [72])
        #expect(said(try live(52, at: v.now - 6)) == [52])
        #expect(said(try live(71, at: v.now - 20)) == [])
        #expect(said(try live(52, at: v.now - 5)) == [52])
    }

    @Test func readingInTheFutureIsRefusedBeforeTheSensorChanges() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("roster-1"), now: v.now)
        let body = "{\"v\":5,\"t\":\(v.now + 3600),\"sgv\":120,\"r\":null,\"dev\":\"x\"}"
        let content = try crypto.nip44Encrypt(body, from: v.secret("D"), to: v.pub("G1"))
        let event = try crypto.sign(
            kind: Wire.kindLive, content: content, tags: [["gk", Wire.gk(groupPublicKey: v.pub("G1"))]],
            createdAt: v.now, with: v.secret("D"))
        let outcome = follower.receive(event, now: v.now)
        #expect(outcome.verdict == .rejected("reading-in-future"))
        #expect(outcome.deltas.isEmpty)
        #expect(follower.state.sensorCreatedAt == -1)
    }

    /// This Mac's clock half an hour behind: the wearer's phone says what time it is, so its readings aren't from the future (#396).
    @Test func aReadingIsTakenInWithThisMacsClockBehind() throws {
        let device = FakeClock(Date(timeIntervalSince1970: TimeInterval(v.now - 1800)), steady: true)
        let clock = HeardClock(device)
        var follower = try session(clock: clock)
        func now() -> Int { Int(clock.now.timeIntervalSince1970) }
        _ = follower.receive(v.event("key-1"), now: now())
        _ = follower.receive(v.event("roster-1"), now: now())
        let body = "{\"v\":5,\"t\":\(v.now - 5),\"sgv\":60,\"r\":null,\"dev\":\"x\"}"
        let content = try crypto.nip44Encrypt(body, from: v.secret("D"), to: v.pub("G1"))
        let event = try crypto.sign(
            kind: Wire.kindLive, content: content, tags: [["gk", Wire.gk(groupPublicKey: v.pub("G1"))]],
            createdAt: v.now, with: v.secret("D"))
        #expect(follower.receive(event, now: now()).verdict == .accepted("live"))
        device.advance(by: 600)
        #expect(now() == v.now + 600)
        #expect(clock.behind == 1800)
    }

    @Test func chunkFromTheFutureIsRefused() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("roster-1"), now: v.now)
        func chunk(hour: Int, rows: [(dt: Int, sgv: Int)], createdAt: Int) throws -> SignedEvent {
            let r = rows.map { "[\($0.dt),\($0.sgv)]" }.joined(separator: ",")
            let content = try crypto.nip44Encrypt(
                "{\"v\":5,\"h\":\(hour),\"r\":[\(r)]}", from: v.secret("D"), to: v.pub("G1"))
            return try crypto.sign(
                kind: Wire.kindData, content: content,
                tags: [
                    ["d", Wire.chunkD(sid: v.sid, hour: hour)], ["c", Wire.glucoseC(sid: v.sid)],
                    ["gk", Wire.gk(groupPublicKey: v.pub("G1"))],
                ], createdAt: createdAt, with: v.secret("D"))
        }
        let hour = v.now - v.now % 3600
        let later = try chunk(hour: hour + 7200, rows: [(60, 120)], createdAt: v.now)
        #expect(follower.receive(later, now: v.now).verdict == .rejected("reading-in-future"))
        let ahead = try chunk(hour: hour, rows: [(0, 110), (v.now + 301 - hour, 120)], createdAt: v.now)
        #expect(follower.receive(ahead, now: v.now).verdict == .rejected("reading-in-future"))
        let fine = try chunk(hour: hour, rows: [(0, 110), (v.now + 300 - hour, 120)], createdAt: v.now + 1)
        #expect(follower.receive(fine, now: v.now).verdict == .accepted("chunk"))
    }

    @Test func seenIdsAreCappedLeastRecentlySeenFirst() throws {
        var state = FollowerState(
            follower: v.secret("F"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .requested
        var follower = try FollowerSession(state: state, crypto: crypto, clock: nil, seenLimit: 3)
        let key = v.event("key-1"), roster = v.event("roster-1"), live = v.event("live")
        #expect(follower.receive(key, now: v.now).verdict == .accepted("key"))
        #expect(follower.receive(roster, now: v.now).verdict == .accepted("roster"))
        #expect(follower.receive(live, now: v.now).verdict == .accepted("live"))
        #expect(follower.receive(key, now: v.now).verdict == .ignored("duplicate"))  // the most recent now
        _ = follower.receive(v.event("chunk"), now: v.now)  // over the cap: down to the 2 most recent
        #expect(follower.receive(key, now: v.now).verdict == .ignored("duplicate"))
        #expect(follower.receive(live, now: v.now).verdict != .ignored("duplicate"))
    }

    @Test func declinedOnlyWhileWaiting() throws {
        var follower = try session()
        let declined = try crypto.giftWrap(
            kind: Wire.kindToFollower, content: "{\"v\":5,\"type\":\"declined\"}", from: v.secret("I"),
            to: v.pub("F"), expiration: v.now + 86_400)
        let outcome = follower.receive(declined, now: v.now)
        #expect(outcome.verdict == .accepted("declined"))
        #expect(follower.state.status == .declined)
        var active = try session(status: .active)
        let used = try crypto.giftWrap(
            kind: Wire.kindToFollower, content: "{\"v\":5,\"type\":\"invite-used\"}", from: v.secret("I"),
            to: v.pub("F"), expiration: v.now + 86_400)
        #expect(active.receive(used, now: v.now).verdict == .ignored("invite-used"))
        #expect(active.state.status == .active)
    }

    @Test func olderRosterIgnored() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("roster-1-writer"), now: v.now)
        #expect(follower.receive(v.event("roster-1"), now: v.now).verdict == .ignored("roster-older"))
    }

    @Test func stateSurvivesARestart() throws {
        var follower = try session()
        _ = follower.receive(v.event("key-1"), now: v.now)
        _ = follower.receive(v.event("treatment-owner"), now: v.now)
        _ = follower.receive(v.event("roster-1-writer"), now: v.now)
        let restored = try FollowerState.decode(follower.state.encoded())
        #expect(restored == follower.state)
        var again = try FollowerSession(state: restored, crypto: crypto, clock: nil)
        // trust survives: the hijack is still refused after a restart
        #expect(
            again.receive(v.event("treatment-writer-hijack"), now: v.now).verdict == .rejected("writer-not-creator"))
        #expect(again.receive(v.event("live"), now: v.now).verdict == .accepted("live"))
    }

    /// contracts/treatments/merge.json: the wire comparison a follower judges with (equal `u`: the greater origin wins).
    @Test func treatmentMergeCases() throws {
        let cases = try #require(loadJSON("treatments/merge.json")["cases"] as? [[String: Any]])
        func payload(_ v: Any?) throws -> TreatmentPayload {
            let v = try #require(v as? [String: Any])
            return TreatmentPayload(
                id: "x", kind: "rapid", amount: (v["a"] as? NSNumber)?.doubleValue ?? 0, t: 100, note: "",
                u: try #require((v["u"] as? NSNumber)?.intValue), deleted: false,
                origin: try #require(v["o"] as? String))
        }
        for c in cases {
            let cur = try payload(c["cur"]), inc = try payload(c["inc"])
            #expect(inc.isNewer(than: cur) == (c["wins"] as? String == "inc"), "\(c["name"] ?? "?")")
            #expect(cur.isNewer(than: inc) == (c["wins"] as? String == "cur"), "\(c["name"] ?? "?")")
        }
    }

    @Test func secretsNeverPrint() throws {
        let secret = v.secret("F")
        #expect(!"\(secret)".contains(secret.hex))
        #expect(!String(reflecting: secret).contains(secret.hex))
        var dumped = ""
        dump(secret, to: &dumped)
        #expect(!dumped.contains(secret.hex))
    }
}
