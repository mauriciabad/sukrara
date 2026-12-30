// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The GATT share link (poc/spec/ogs-ble.md B§2–B§6, docs/07-bluetooth-followers.md): the wearer's phone is the
/// peripheral, this Mac a central. No bonding: trust comes only from the events, exactly as over relays.
public enum BleUUIDs {
    public static let service = "7c6a0001-5c3e-4f0a-9a57-c95e0b1e0007"
    /// Write with response: follower → wearer frames.
    public static let rx = "7c6a0002-5c3e-4f0a-9a57-c95e0b1e0007"
    /// Notify: wearer → follower frames.
    public static let tx = "7c6a0003-5c3e-4f0a-9a57-c95e0b1e0007"
}

/// Frame = `[msgId u16][idx u16][count u16]` big-endian + payload; per frame at most `min(mtu − 3, 512) − 6` bytes.
public enum BleFraming {
    public static let header = 6
    public static let maxAttribute = 512
    static let minPayload = 14

    /// Splits `payload` for an ATT `mtu` (an attribute value is at most 512 bytes even with MTU 517). Every frame fits
    /// one ATT Write Request / notification (`mtu − 3` bytes): never a long (prepared) write.
    public static func frames(msgId: UInt16, payload: Data, mtu: Int) -> [Data] {
        let per = max(min(mtu - 3, maxAttribute) - header, minPayload)
        let bytes = [UInt8](payload)
        let count = max(1, (bytes.count + per - 1) / per)
        precondition(count <= Int(UInt16.max), "BLE message too large")
        return (0..<count).map { idx in
            var frame = Data(capacity: header + per)
            for value in [msgId, UInt16(idx), UInt16(count)] {
                frame.append(contentsOf: [UInt8(value >> 8), UInt8(value & 0xff)])
            }
            frame.append(contentsOf: bytes[min(bytes.count, idx * per)..<min(bytes.count, (idx + 1) * per)])
            return frame
        }
    }
}

/// Per-peer reassembly with the B§4.3 limits: a buffer idle 30 s is dropped, a message over 256 KiB is dropped (its
/// later frames swallowed), at most 16 buffers are open (the oldest goes).
public struct BleReassembler: Sendable {
    public static let maxMessage = 256 * 1024
    public static let maxBuffers = 16
    public static let idle: TimeInterval = 30

    private struct Buffer {
        let count: Int
        var touched: Date
        var parts: [Int: Data] = [:]
        var size = 0
        var dead = false
    }

    private var buffers: [UInt16: Buffer] = [:]
    private var order: [UInt16] = []
    /// Messages dropped for a limit, for logs and tests.
    public private(set) var dropped = 0

    public init() {}

    /// The whole message once its last missing frame arrives; nil until then, for an invalid frame or a dropped one.
    public mutating func add(_ frame: Data, now: Date) -> Data? {
        let b = [UInt8](frame)
        guard b.count >= BleFraming.header else { return nil }
        let msgId = UInt16(b[0]) << 8 | UInt16(b[1])
        let idx = Int(UInt16(b[2]) << 8 | UInt16(b[3]))
        let count = Int(UInt16(b[4]) << 8 | UInt16(b[5]))
        guard count > 0, idx < count else { return nil }
        for (id, buffer) in buffers where now.timeIntervalSince(buffer.touched) > Self.idle {
            if !buffer.dead { dropped += 1 }
            remove(id)
        }
        if idx == 0 || buffers[msgId]?.count != count {
            remove(msgId)
            if buffers.count >= Self.maxBuffers, let oldest = order.first { remove(oldest) }
            buffers[msgId] = Buffer(count: count, touched: now)
            order.append(msgId)
        }
        guard var buffer = buffers[msgId] else { return nil }
        buffer.touched = now
        guard !buffer.dead else {
            buffers[msgId] = buffer
            return nil
        }
        let part = Data(b[BleFraming.header...])
        buffer.size += part.count - (buffer.parts.updateValue(part, forKey: idx)?.count ?? 0)
        if buffer.size > Self.maxMessage {
            buffer.dead = true
            buffer.parts = [:]
            dropped += 1
            buffers[msgId] = buffer
            return nil
        }
        guard buffer.parts.count == count else {
            buffers[msgId] = buffer
            return nil
        }
        remove(msgId)
        return (0..<count).reduce(into: Data()) { $0.append(buffer.parts[$1]!) }
    }

    private mutating func remove(_ id: UInt16) {
        buffers[id] = nil
        order.removeAll { $0 == id }
    }
}

/// What the wearer's phone says in INFO: `nonce` + `m` always; `i`, `relays`, `pair` only while "Pair nearby" is open.
public struct BleInfo: Equatable, Sendable {
    /// The *Pair nearby* offer: the invite token, its expiry, the wearer's profile and `commit` = `c`, the wearer's
    /// commitment to its pairing nonce (PROTOCOL-v2 "Nearby pairing").
    public struct Pairing: Equatable, Sendable {
        public let token: String
        public let expiry: Int
        public let profile: Profile?
        public let commit: String

        public init(token: String, expiry: Int, profile: Profile?, commit: String) {
            self.token = token
            self.expiry = expiry
            self.profile = profile
            self.commit = commit
        }
    }

    public let nonce: String?
    public let m: String?
    public let identity: String?
    public let relays: [String]
    public let pairing: Pairing?
    /// INFO's `v`, frozen like the HELLO's (formats.json `info`): an INFO without one is taken as this version's.
    public let version: Int
    /// INFO carries `pair` (frozen: an offer is open), readable or not; `otherProfile` = its profile when this version
    /// reads it (docs/48: an offer of another version says who offers, nothing to join).
    public let offersPair: Bool
    public let otherProfile: Profile?

    public init(
        nonce: String?, m: String?, identity: String?, relays: [String], pairing: Pairing?,
        version: Int = Wire.version, offersPair: Bool? = nil, otherProfile: Profile? = nil
    ) {
        self.nonce = nonce
        self.m = m
        self.identity = identity
        self.relays = relays
        self.pairing = pairing
        self.version = version
        self.offersPair = offersPair ?? (pairing != nil)
        self.otherProfile = otherProfile
    }

    /// Whose phone sent this INFO (B§6).
    public enum Owner: Equatable, Sendable {
        /// Our wearer's: `m` proves our `sid` over one of our HELLO nonces, or (before `sid`) `i` is our identity.
        case ours
        /// Another identity, or a missing / wrong proof while we know the `sid`.
        case other
        /// No `sid` yet (request pending) and no `i`: receive, don't write.
        case unknown
    }

    /// PROTOCOL-v2 "Bluetooth link", *Which owner* (contracts/protocol/ble/link-rules.json): once we know `sid`, `m` is
    /// checked first: only `m` over one of our nonces can make it ours (`i` is public while any wearer pairs, so a
    /// copied `i` never does), and an `i` naming another identity still makes it other. Before `sid`: `i` = our
    /// identity is ours, another `i` is other, no `i` (or no identity yet) is unknown.
    public func owner(identity ours: String?, sid: String?, nonces: [String]) -> Owner {
        if let sid {
            guard let nonce, nonces.contains(nonce), m == BleMessage.infoM(sid: sid, nonce: nonce) else {
                return .other
            }
            if let ours, let identity, identity != ours { return .other }
            return .ours
        }
        guard let ours, let identity else { return .unknown }
        return identity == ours ? .ours : .other
    }

    /// The invite a nearby pairing offer stands for (the token is the invite token), nil when it has none or it
    /// can't be listed at `now`: no invite token (Android's `BleMessages.TOKEN`), expired, or claiming to last longer than 10 minutes plus clock skew (a fake offer
    /// can't stay listed). Nothing in it is trusted until both devices show the same pairing code.
    public func offer(now: Int) -> NearbyOffer? {
        guard version == Wire.version, let identity, Hex.isKey(identity), let pairing, Self.isToken(pairing.token),
            NearbyPairing.offerExpiryOK(pairing.expiry, now: now)
        else { return nil }
        let invite = Invite(
            identity: identity, token: pairing.token, expiry: pairing.expiry, relays: relays,
            profile: pairing.profile)
        return NearbyOffer(invite: invite, commit: pairing.commit)
    }

    private static func isToken(_ s: String) -> Bool {
        (16...64).contains(s.utf8.count) && s.utf8.allSatisfy { "-_0123456789".utf8.contains($0) || Self.isLetter($0) }
    }
    private static func isLetter(_ c: UInt8) -> Bool { (0x41...0x5A).contains(c) || (0x61...0x7A).contains(c) }

    /// A *Pair nearby* offer of another version (docs/48 "When versions differ"): `v` isn't this app's and the frozen
    /// `i` and `pair` are there. Only who offers is read (the profile when this version still reads it); it can't be
    /// joined, and `update` says which side updates.
    public func otherOffer() -> NearbyOffer? {
        guard version != Wire.version, offersPair, let identity, Hex.isKey(identity) else { return nil }
        let invite = Invite(
            identity: identity, token: "", expiry: 0, relays: relays, profile: pairing?.profile ?? otherProfile)
        return NearbyOffer(invite: invite, commit: "", update: version > Wire.version ? .thisApp : .wearer)
    }
}

/// BLE share messages: the UTF-8 of a JSON array (B§3).
public enum BleMessage: Equatable, Sendable {
    case hello(nonce: String, id: String?)
    case info(BleInfo)
    case event(SignedEvent)

    /// `m = H("cgm2:ble:" + sid + ":" + nonce)`: the phone proves it holds the stream's `sid` without naming it.
    public static func infoM(sid: String, nonce: String) -> String { Wire.h("cgm2:ble:\(sid):\(nonce)") }

    public func encoded() -> Data {
        switch self {
        case .hello(let nonce, let id):
            var body: [String: Any] = ["v": Wire.version, "nonce": nonce]
            if let id { body["id"] = id }
            return Data(JSONText.encode(["HELLO", body]).utf8)
        case .event(let event):
            return Data("[\"EVENT\",\(event.json())]".utf8)
        case .info(let info):
            var body: [String: Any] = ["v": info.version]
            if let nonce = info.nonce { body["nonce"] = nonce }
            if let m = info.m { body["m"] = m }
            if let identity = info.identity { body["i"] = identity }
            if !info.relays.isEmpty { body["relays"] = info.relays }
            if let pairing = info.pairing {
                var pair: [String: Any] = ["t": pairing.token, "x": pairing.expiry, "c": pairing.commit]
                if let profile = pairing.profile { pair["profile"] = profile.wireObject() }
                body["pair"] = pair
            }
            return Data(JSONText.encode(["INFO", body]).utf8)
        }
    }

    /// nil for anything that isn't a well-formed `[type, body]` this Mac understands.
    public static func parse(_ data: Data) -> BleMessage? {
        guard let array = try? JSONSerialization.jsonObject(with: data) as? [Any], array.count > 1,
            let type = array[0] as? String
        else { return nil }
        switch type {
        case "EVENT":
            guard let object = array[1] as? [String: Any] else { return nil }
            return SignedEvent.decode(json: JSONText.encode(object)).map(BleMessage.event)
        case "INFO":
            guard let o = array[1] as? [String: Any] else { return nil }
            let pair = o["pair"] as? [String: Any]
            let pairing = pair.flatMap { p -> BleInfo.Pairing? in
                guard let t = p["t"] as? String, let x = (p["x"] as? NSNumber)?.intValue,
                    let c = p["c"] as? String, Hex.isKey(c)
                else { return nil }
                return .init(
                    token: t, expiry: x, profile: (p["profile"] as? [String: Any]).flatMap(Profile.init(wire:)),
                    commit: c)
            }
            return .info(
                BleInfo(
                    nonce: o["nonce"] as? String, m: o["m"] as? String, identity: o["i"] as? String,
                    relays: Relays.list(o["relays"]), pairing: pairing,
                    version: (o["v"] as? NSNumber)?.intValue ?? Wire.version, offersPair: pair != nil,
                    otherProfile: (pair?["profile"] as? [String: Any]).flatMap(Profile.init(wire:))))
        case "HELLO":
            guard let o = array[1] as? [String: Any], let nonce = o["nonce"] as? String else { return nil }
            return .hello(nonce: nonce, id: o["id"] as? String)
        default: return nil
        }
    }
}

/// The HELLO identity proof (B§5): the follower key's BIP-340 signature of a kind-21080 event (created_at 0, no tags,
/// never sent) whose content is `H("cgm2:ble-id:" + sid + ":" + nonce + ":" + dev)`; this Mac's `dev` is `mac`.
public enum HelloProof {
    /// What this is, for the wearer's list.
    public static var device: String {
        #if os(iOS)
            "phone"
        #else
            "mac"
        #endif
    }

    public static func content(sid: String, nonce: String, dev: String = device) -> String {
        Wire.h("cgm2:ble-id:\(sid):\(nonce):\(dev)")
    }

    public static func sign(sid: String, nonce: String, follower: SecretKeyHex, crypto: any NostrCrypto)
        throws(CryptoError) -> String
    {
        try crypto.sign(
            kind: Wire.kindBleId, content: content(sid: sid, nonce: nonce), tags: [], createdAt: 0, with: follower
        ).sig
    }
}
