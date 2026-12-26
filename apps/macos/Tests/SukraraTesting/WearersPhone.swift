// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare

/// A wearer's phone as a follower hears it over a relay in memory: the keys of contracts/protocol/sync/first-hours.json, and each
/// reading stamped by its own clock as it sends it.
public struct WearersPhone {
    /// The follower it lets in, `requested`, as the Keychain holds it.
    public let follower: Data
    public let identity: String
    /// The time of the fixture's key and roster.
    public let start: Date
    public let hub = FakeRelayHub()
    private let keys: [String: [String: String]]
    private let events: [String: Any]
    private let crypto = NostrSDKCrypto()

    public init(followedBy name: String) throws {
        let data = try Data(contentsOf: Contracts.url("protocol/sync/first-hours.json"))
        let fixture = try JSONSerialization.jsonObject(with: data) as! [String: Any]
        keys = fixture["keys"] as! [String: [String: String]]
        events = fixture["events"] as! [String: Any]
        start = Date(timeIntervalSince1970: Double(fixture["now"] as! Int))
        identity = keys["I"]!["pub"]!
        var state = FollowerState(
            follower: SecretKeyHex(keys["F"]!["sec"]!)!, identity: identity, token: "t", code: "0000", pair: nil,
            me: Profile(name: name, avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .requested
        follower = try state.encoded()
    }

    /// It lets the follower in.
    public func letsIn() async {
        for name in ["key", "roster"] { await hub.push(SignedEvent.decode(json: JSONText.encode(events[name]!))!) }
    }

    /// What its link says to whoever opens it.
    public var invite: Invite {
        Invite(
            identity: identity, token: "t", expiry: Int(start.timeIntervalSince1970) + 3600, relays: [], profile: nil)
    }

    /// It lets in who asked with `invite`; `state`: theirs, as the Keychain holds it.
    public func letsIn(joined state: Data) async throws {
        let theirs = try crypto.publicKey(of: FollowerState.decode(state).follower)
        let key = SignedEvent.decode(json: JSONText.encode(events["key"]!))!
        let content = try crypto.unwrap(key, with: SecretKeyHex(keys["F"]!["sec"]!)!).content
        await hub.push(
            try crypto.giftWrap(
                kind: Wire.kindToFollower, content: content, from: SecretKeyHex(keys["I"]!["sec"]!)!, to: theirs,
                expiration: Int(start.timeIntervalSince1970) + 3600))
        await hub.push(SignedEvent.decode(json: JSONText.encode(events["roster"]!))!)
    }

    /// A reading taken and sent `at`.
    public func reads(_ mgdl: Int, at: Date) async throws {
        let (t, author) = (Int(at.timeIntervalSince1970), SecretKeyHex(keys["D"]!["sec"]!)!)
        let group = keys["G1"]!["pub"]!
        let content = try crypto.nip44Encrypt(
            "{\"v\":\(Wire.version),\"t\":\(t),\"sgv\":\(mgdl),\"r\":null,\"dev\":\"x\"}", from: author, to: group)
        await hub.push(
            try crypto.sign(
                kind: Wire.kindLive, content: content, tags: [["gk", Wire.gk(groupPublicKey: group)]], createdAt: t,
                with: author))
    }
}
