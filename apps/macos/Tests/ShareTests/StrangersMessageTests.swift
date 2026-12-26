// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

/// Somebody this follower never met, who knows its key.
struct Stranger {
    let crypto = NostrSDKCrypto()
    let secret: SecretKeyHex

    init() { secret = crypto.generateSecret() }

    var pub: String { try! crypto.publicKey(of: secret) }

    /// What `giftWrap` makes (NIP-59) of `message`, the JSON of the message inside, with the seal and the wrap as given.
    func wrap(
        _ message: String, to: String, sealKind: UInt16 = 13, sealTime: Int = 1_792_000_000,
        time: Int = 1_792_000_000, tags: [[String]] = [], seal change: (String) -> String = { $0 }
    ) throws -> SignedEvent {
        let seal = try crypto.sign(
            kind: sealKind, content: crypto.nip44Encrypt(message, from: secret, to: to), tags: [],
            createdAt: sealTime, with: secret)
        let once = crypto.generateSecret()
        return try crypto.sign(
            kind: Wire.kindWrap, content: crypto.nip44Encrypt(change(seal.json()), from: once, to: to),
            tags: [["p", to]] + tags, createdAt: time, with: once)
    }

    /// The JSON of a message: each part as written there.
    func message(
        from: String? = nil, time: String = "1792000000", kind: String = "\(Wire.kindToFollower)", tags: String = "[]",
        content: String = "{}"
    ) -> String {
        #"{"pubkey":"\#(from ?? pub)","created_at":\#(time),"kind":\#(kind),"tags":\#(tags),"content":\#(JSONText.encode(content))}"#
    }
}

/// What reaches this follower before anybody knows who sent it: over the relays a sealed message, over Bluetooth whatever a
/// phone nearby says. None of it may end the app, change what it keeps, make it send or show anything.
@Suite(.serialized, .endsInTime) struct StrangersMessageTests {
    let v = OgsVectors.shared
    let crypto = NostrSDKCrypto()
    let stranger = Stranger()

    func follower() throws -> FollowerSession {
        var state = FollowerState(
            follower: v.secret("F"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .active
        state.sid = v.sid
        return try FollowerSession(state: state, crypto: crypto, clock: nil)
    }

    /// What the wearer's phone would send: a key, the end, another version.
    var wearersWords: [String] {
        let key = (v.plaintext("key-1")!["rumor"] as! [String: Any])["content"] as! String
        return [key, #"{"v":99,"type":"key"}"#, #"{"v":1,"type":"revoked"}"#, #"{"v":2,"type":"revoked"}"#]
            + [#"{"v":-1e999,"type":"key"}"#, "", "[", String(repeating: "[", count: 30_000)]
    }

    @Test func aStrangersSealedMessageChangesNothing() throws {
        let numbers = [
            "-1", "0", "1.5", "65536", "1e300", "-1e300", "1e999", "-1e999", "18446744073709551616", "\"1\"", "null",
        ]
        let lists = ["[[]]", "[[\"p\"]]", "[[\"expiration\",\"-9223372036854775808\"]]", "[[1]]", "{}", "[[[[]]]]"]
        let deep = String(repeating: "[", count: 20_000) + String(repeating: "]", count: 20_000)
        var wraps: [(String, SignedEvent)] = []
        func add(_ name: String, _ message: String, _ wrap: (String) throws -> SignedEvent) rethrows {
            wraps.append((name, try wrap(message)))
        }
        let to = v.pub("F")
        let plain = { (m: String) in try stranger.wrap(m, to: to) }
        for n in numbers {
            try add("time \(n)", stranger.message(time: n), plain)
            try add("kind \(n)", stranger.message(kind: n), plain)
        }
        for l in lists + [deep] { try add("tags \(l.prefix(40))", stranger.message(tags: l), plain) }
        for c in wearersWords {
            try add("says \(c.prefix(40))", stranger.message(content: c), plain)
            // in the wearer's name, sealed by itself
            try add("as the wearer \(c.prefix(40))", stranger.message(from: v.pub("I"), content: c), plain)
        }
        for m in ["{}", "[]", "1e999", "\"\"", deep, String(repeating: "x", count: 60_000)] {
            try add("no message \(m.prefix(10))", m, plain)
            try add("no seal \(m.prefix(10))", stranger.message()) { try stranger.wrap($0, to: to, seal: { _ in m }) }
        }
        try add("another seal", stranger.message()) { try stranger.wrap($0, to: to, sealKind: 14) }
        try add("a seal in the wearer's name", stranger.message()) {
            try stranger.wrap($0, to: to, seal: { $0.replacing(stranger.pub, with: v.pub("I")) })
        }
        for t in [0, Int.max] {
            try add("seal at \(t)", stranger.message()) { try stranger.wrap($0, to: to, sealTime: t) }
            try add("wrap at \(t)", stranger.message()) { try stranger.wrap($0, to: to, time: t) }
        }
        for x in ["9223372036854775807", "-9223372036854775808", "99999999999999999999", "", "1e300"] {
            try add("expires \(x)", stranger.message()) { try stranger.wrap($0, to: to, tags: [["expiration", x]]) }
        }

        var session = try follower()
        let before = session.state
        for (name, wrap) in wraps {
            OddNumbers.running("a stranger's sealed message: \(name)")
            let outcome = session.receive(wrap, now: v.now)
            let dropped: [FollowerSession.Verdict] = [
                .rejected("unwrap"), .rejected("wrap-not-from-identity"), .ignored("expired"),
            ]
            #expect(dropped.contains(outcome.verdict), "\(name): \(outcome.verdict)")
            #expect(outcome.deltas.isEmpty && outcome.publish.isEmpty && !outcome.resubscribe, "\(name)")
            #expect(session.state == before && session.update == nil, "\(name)")
        }
    }

    /// The same at a join: whoever sees the invite's wrap on a relay knows its key.
    @Test func aStrangersSealedMessageIsNoInvite() throws {
        let link = try #require(InviteLink.parse((v.derivations["invite"] as! [String: Any])["link"] as! String))
        let to = try crypto.publicKey(of: link.inviteKey)
        for time in ["-1", "0", "9223372036854775808", "18446744073709551615"] {
            for content in [#"{"type":"invite","v":99,"x":1e300}"#, #"{"type":"invite","v":-1e999}"#, "{}"] {
                OddNumbers.running("a stranger's invite at \(time)")
                let wrap = try stranger.wrap(
                    stranger.message(time: time, kind: "\(Wire.kindInvite)", content: content), to: to)
                switch InviteOpener(crypto: crypto).open(wrap, link: link, now: v.now) {
                case .failure(.fingerprintMismatch), .failure(.notAnInvite): break
                case let other: Issue.record("\(time) \(content): \(other)")
                }
            }
        }
    }

    /// Over the relay, at a start and later: the app goes on, keeps nothing of it, and still hears the wearer.
    @Test func theAppGoesOnAndHearsTheWearer() async throws {
        let fixture = loadJSON("protocol/sync/sensor-life.json")
        let keys = fixture["keys"] as! [String: [String: String]]
        let now = fixture["now"] as! Int
        var state = FollowerState(
            follower: SecretKeyHex(keys[fixture["follower"] as! String]!["sec"]!)!,
            identity: fixture["identity"] as! String, token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .requested
        let secrets = InMemorySecretStore()
        let kept = try state.encoded()
        secrets.write(kept, account: KeychainStore.followerAccount)
        let h = RuntimeHarness(now: now, secrets: secrets)
        let to = try crypto.publicKey(of: state.follower)
        func strangers() async throws {
            for time in ["18446744073709551615", "9223372036854775808", "0", "-1"] {
                await h.hub.push(try stranger.wrap(stranger.message(time: time), to: to, time: now))
            }
        }
        func files() -> [String] {
            (FileManager.default.enumerator(atPath: h.directory.path)?.allObjects as? [String] ?? []).sorted()
        }
        OddNumbers.running("a stranger's sealed messages over a relay")
        try await strangers()  // there before the app starts
        await h.runtime.start()
        try await strangers()
        try? await Task.sleep(for: .milliseconds(300))
        #expect(files().isEmpty)
        #expect(try secrets.read(account: KeychainStore.followerAccount) == kept)
        #expect(await h.hub.published().allSatisfy { $0.kind == Wire.kindWrap && $0.tag("p") != stranger.pub })
        let events = fixture["events"] as! [String: Any]
        for name in ["key-1", "roster-1", "sensor-new-warming"] {
            await h.hub.push(try #require(SignedEvent.decode(json: JSONText.encode(events[name]!))))
        }
        let warming = WearerSensor(start: now - 3200, end: now - 3200 + 15 * 86400, warmupEnd: now - 200)
        #expect(await eventually { await h.stores.sensor.load() == warming })
        await h.runtime.stop()
        try? FileManager.default.removeItem(at: h.directory)
    }

    /// Any phone in Bluetooth range is heard before it proved whose it is.
    @Test func nothingAPhoneNearbySaysEndsTheApp() throws {
        let event = v.event("live")
        let info = """
            {"v":\(Wire.version),"nonce":"n","m":"m","i":"\(v.pub("I"))","relays":["wss://relay.example.com"],"pair":\
            {"t":"0123456789abcdef","x":1792000000,"c":"\(v.pub("I"))","profile":{"name":"Ona","avatar":\
            {"v":1,"c":2,"s":"dots","a":45,"n":7}}}}
            """
        let deep = String(repeating: "[", count: 60_000)
        var messages = [
            "[]", "[1]", "[\"EVENT\"]", "[\"INFO\",[]]", deep, "[\"INFO\",\(deep)", "[\"EVENT\",{\"a\":\(deep)",
        ]
        for (type, body) in [("EVENT", event.json()), ("INFO", info)] {
            for number in body.ranges(of: /:-?[0-9]+/) {
                for odd in [
                    "1e999", "-1e999", "1e300", "-1e300", "-1", "9223372036854775808", "1.5", "null", "[-1e999]",
                ] {
                    messages.append("[\"\(type)\",\(body.replacingCharacters(in: number, with: ":\(odd)"))]")
                }
            }
            messages.append("[\"\(type)\",\(body.dropLast()),\"more\":{\"n\":[-1e999]}}]")
        }
        #expect(messages.count > 40)
        for message in messages {
            OddNumbers.running("from a phone nearby: \(message.prefix(300))")
            var link = NearbyLink(
                identity: .init(identity: v.pub("I"), sid: v.sid, follower: v.secret("F")), crypto: crypto)
            _ = link.connected(mtu: 517, nonce: "ours")
            for frame in BleFraming.frames(msgId: 9, payload: Data(message.utf8), mtu: 517) {
                for effect in link.received(frame, now: Date()) {
                    guard case .info(let info, let owner) = effect else { continue }
                    #expect(owner != .ours)
                    _ = (info.offer(now: v.now), info.otherOffer())
                    _ = info.pairing?.profile?.avatar.map { ($0.object, $0.version, $0.isKnown) }
                }
            }
            #expect(!link.verified)
        }
    }
}
