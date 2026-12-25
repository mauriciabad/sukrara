// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation

/// Constants and tag derivations of CGM-over-Nostr protocol v2 (contracts/protocol/PROTOCOL-v2.md). Changing
/// anything here breaks following an existing wearer (pinned by the OGS vectors).
public enum Wire {
    // Event kinds.
    public static let kindLive: UInt16 = 21078
    public static let kindAlert: UInt16 = 21079
    public static let kindData: UInt16 = 30078
    public static let kindWrap: UInt16 = 1059
    public static let kindToOwner: UInt16 = 30500
    public static let kindToFollower: UInt16 = 30501
    public static let kindInvite: UInt16 = 30502
    public static let kindAuth: UInt16 = 22242
    public static let kindBleId: UInt16 = 21080

    /// Version inside every content body: the sharing format's (contracts/apps/formats.json; 5 since #315's
    /// settings; 4 added the pump, docs/54 P1). Treatments carry their own `v`: 3 (the infusion sets, #315).
    public static let version = 5
    public static let treatmentVersion = 3
    /// The invite rumor's `v` (PROTOCOL-identity "Short invites").
    public static let inviteVersion = 3

    // Gift-wrap TTLs (absolute expiration = now + TTL), seconds.
    public static let ttlRequest = 7 * 86_400
    public static let ttlHistory = 86_400
    /// A follower's `version` notice (PROTOCOL-v2 "Version notice"): a week, sent again at most daily while it lasts.
    public static let ttlVersion = 7 * 86_400
    /// A message of an older version says that the wearer's phone needs to update only when it was sent this recently
    /// (PROTOCOL-v2 "Another version"): twice the longest *Upload interval*, so a phone in use always has one.
    static let versionWindow = 2 * 3600
    public static let ttlTreatment = 30 * 86_400
    /// A follower's `leave` (PROTOCOL-v2 "Leave"): a year on the relays, so a wearer's phone off for long still gets it.
    public static let ttlLeave = 365 * 86_400
    /// The wearer's source status (PROTOCOL-v2 "Source status"): a week.
    public static let ttlStatus = 7 * 86_400
    /// The wearer's pump (PROTOCOL-v2 "Pump"): a week.
    public static let ttlPump = 7 * 86_400

    /// A follower drops an alert whose `at` is older than this (seconds).
    public static let alertMaxAge = 600
    /// A reading further than this in the future is refused (seconds).
    public static let futureTolerance = 300
    /// One rekey request per unknown epoch per this many seconds.
    public static let rekeyInterval = 300

    /// The only default relays (measured 2026-10-17: they take new keys' events and serve gift wraps).
    public static let defaultRelays = [
        "wss://nos.lol", "wss://relay.primal.net", "wss://nostr.mom", "wss://relay.snort.social",
    ]

    /// Invite link prefixes (PROTOCOL-identity "Short invites"): the web link and the app's own scheme.
    public static let inviteBase = "https://sukrara.mauri.app/join#"
    public static let inviteScheme = "sukrara:join#"

    /// `H(x) = hex(sha256(x))[:32]`.
    public static func h(_ text: String) -> String { String(Hex.encode(SHA256.hash(data: Data(text.utf8))).prefix(32)) }

    /// `gk = hex(sha256(G.pub bytes))[:8]`, the epoch name in tags.
    public static func gk(groupPublicKey: String) -> String {
        String(Hex.encode(SHA256.hash(data: Data(Hex.decode(groupPublicKey) ?? []))).prefix(8))
    }

    public static func rosterD(sid: String) -> String { h("cgm2:roster:\(sid)") }
    public static func glucoseC(sid: String) -> String { h("cgm2:glucose:\(sid)") }
    public static func chunkD(sid: String, hour: Int) -> String { h("cgm2:h:\(sid):\(hour)") }
    public static func treatmentsC(sid: String) -> String { h("cgm2:treatments:\(sid)") }
    public static func treatmentD(sid: String, id: String) -> String { h("cgm2:tr:\(sid):\(id)") }
    public static func settingsD(sid: String) -> String { h("cgm2:settings:\(sid)") }
    public static func statusD(sid: String) -> String { h("cgm2:status:\(sid)") }
    public static func pumpD(sid: String) -> String { h("cgm2:pump:\(sid)") }
    public static func backupD(identity: String) -> String { h("cgm2:backup:\(identity)") }

    /// `int(sha256(F.pub_hex + token)) mod 10000`, zero-padded: what the wearer types for a nearby pairing.
    public static func matchCode(followerPublicKey: String, token: String) -> String {
        let digest = SHA256.hash(data: Data((followerPublicKey + token).utf8))
        let value = digest.reduce(0) { ($0 * 256 + Int($1)) % 10_000 }
        return String(format: "%04d", value)
    }
}
