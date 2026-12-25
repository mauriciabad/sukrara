// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare
import SukraraTesting
import Testing

/// Anyone who knows this follower's key can send it a sealed message, and a relay keeps it for days: what one says of its
/// time, up to the largest number Nostr has, must not end the app before it sees who sent it.
@Suite(.serialized, .endsInTime) struct SealedTimeTests {
    let v = OgsVectors.shared
    let crypto = NostrSDKCrypto()

    /// As `giftWrap` makes it, with `time` for the message inside (NIP-59).
    func sealed(from sender: SecretKeyHex, time: UInt64) throws -> SignedEvent {
        let (me, to) = (try crypto.publicKey(of: sender), v.pub("F"))
        let message =
            #"{"pubkey":"\#(me)","created_at":\#(time),"kind":\#(Wire.kindToFollower),"tags":[],"content":"{}"}"#
        let seal = try crypto.sign(
            kind: 13, content: crypto.nip44Encrypt(message, from: sender, to: to), tags: [], createdAt: v.now,
            with: sender)
        let once = crypto.generateSecret()
        return try crypto.sign(
            kind: Wire.kindWrap, content: crypto.nip44Encrypt(seal.json(), from: once, to: to), tags: [["p", to]],
            createdAt: v.now, with: once)
    }

    @Test(arguments: [0, 1_792_000_000, UInt64(Int64.max), UInt64(Int64.max) + 1, .max])
    func aStrangersTimeNeverEndsTheApp(time: UInt64) throws {
        let stranger = crypto.generateSecret()
        let wrap = try sealed(from: stranger, time: time)
        OddNumbers.running("a sealed message of \(time)")
        let rumor = try crypto.unwrap(wrap, with: v.secret("F"))
        #expect(rumor.createdAt == Int(clamping: time))
        var state = FollowerState(
            follower: v.secret("F"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .active
        var follower = try FollowerSession(state: state, crypto: crypto)
        #expect(follower.receive(wrap, now: v.now).verdict == .rejected("wrap-not-from-identity"))
    }
}
