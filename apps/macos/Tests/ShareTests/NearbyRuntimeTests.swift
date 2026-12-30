// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraShare

/// The follower's Bluetooth path without a radio: the test plays the phones in range.
final class FakeNearby: NearbyTransport {
    let events: AsyncStream<NearbyEvent>
    private let continuation: AsyncStream<NearbyEvent>.Continuation
    private let leaves = Mutex<[String]>([])
    private let taken = Mutex<[SignedEvent]?>(nil)
    private let stops = Mutex(0)

    /// What it wrote to the phone, once it takes anything.
    var written: [SignedEvent] { taken.withLock { $0 ?? [] } }
    var stopped: Int { stops.withLock { $0 } }
    func takes() { taken.withLock { $0 = [] } }

    init() { (events, continuation) = AsyncStream.makeStream() }

    var left: [String] { leaves.withLock { $0 } }
    func start() async {}
    func stop() async {
        stops.withLock { $0 += 1 }
        continuation.finish()
    }
    func update(identity: NearbyLink.Identity) async {}
    func send(_ event: SignedEvent) async -> Bool {
        taken.withLock { now in
            now?.append(event)
            return now != nil
        }
    }
    func leave(phone: UUID, for seconds: Double) async { leaves.withLock { $0.append("\(phone) \(Int(seconds))") } }
    func info(_ info: BleInfo, _ owner: BleInfo.Owner, phone: UUID) {
        continuation.yield(.info(info, owner, phone: phone))
    }
}

/// Which phones the follower avoids, and for how long (B§6 "Which owner").
@Suite(.endsInTime) struct NearbyRuntimeTests {
    let v = OgsVectors.shared

    private func runtime(_ h: RuntimeHarness, _ nearby: FakeNearby, stays: Bool = false) -> FollowerRuntime {
        FollowerRuntime(
            secrets: h.secrets, stores: h.stores, crypto: NostrSDKCrypto(), clock: h.clock,
            me: Profile(name: "Mac", avatar: nil), makeRelays: { _, _ in h.hub.connect() }, makeNearby: { _ in nearby },
            nearbyStays: stays,
            sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
    }

    private let stranger = BleInfo(nonce: "00", m: "00", identity: nil, relays: [], pairing: nil)

    @Test func anotherWearersPhoneIsAvoidedForTenMinutes() async throws {
        let h = RuntimeHarness(now: v.now, hub: FakeRelayHub(stored: [v.event("invite")]))
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby)
        await runtime.start()
        try await runtime.lookUpAndFollow(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        let phone = UUID()
        nearby.info(stranger, .other, phone: phone)
        #expect(await eventually { nearby.left == ["\(phone) 600"] })
        await runtime.stop()
    }

    /// A phone offering *Pair nearby* as `identity` (`secret`), with its pairing nonce `nb` committed in the offer.
    private struct Offerer {
        let secret: SecretKeyHex
        let identity: String
        let nb = NearbyPairing.nonce()

        init(_ crypto: NostrSDKCrypto) throws {
            secret = crypto.generateSecret()
            identity = try crypto.publicKey(of: secret)
        }

        func info(now: Int) -> BleInfo {
            BleInfo(
                nonce: "00", m: "00", identity: identity, relays: [],
                pairing: .init(
                    token: "C_TX2IzrmRf7hg8cATyckQ", expiry: now + 600, profile: Profile(name: "Marta", avatar: nil),
                    commit: NearbyPairing.commit(nb)))
        }

        func wrap(_ body: [String: Any], to follower: String, crypto: NostrSDKCrypto, now: Int) throws -> SignedEvent {
            try crypto.giftWrap(
                kind: Wire.kindToFollower, content: JSONText.encode(body), from: secret, to: follower,
                expiration: now + 3600)
        }
    }

    /// Joins the offer of `offerer` found over Bluetooth; returns the follower key and the request's nonce `n`.
    private func joinNearby(_ h: RuntimeHarness, _ nearby: FakeNearby, _ runtime: FollowerRuntime, _ offerer: Offerer)
        async throws -> (follower: String, na: String)
    {
        let crypto = NostrSDKCrypto()
        await runtime.start()
        await runtime.searchNearby(true)
        nearby.info(offerer.info(now: v.now), .unknown, phone: UUID())
        var offer: NearbyOffer?
        for await snapshot in await runtime.snapshots() {
            offer = snapshot.nearbyOffer
            if offer != nil { break }
        }
        try await runtime.joinNearby(try #require(offer))
        let state = try FollowerState.decode(try #require(try h.secrets.read(account: KeychainStore.followerAccount)))
        let follower = try crypto.publicKey(of: state.follower)
        #expect(await eventually { await h.hub.published().contains { $0.tag("p") == offerer.identity } })
        let request = try #require(await h.hub.published().first { $0.tag("p") == offerer.identity })
        let rumor = try crypto.unwrap(request, with: offerer.secret)
        let body = try JSONSerialization.jsonObject(with: Data(rumor.content.utf8)) as! [String: Any]
        return (follower, body["n"] as! String)
    }

    private func key(_ offerer: Offerer, to follower: String) throws -> SignedEvent {
        let crypto = NostrSDKCrypto()
        let g = try crypto.nsecEncode(v.secret("G1"))
        return try offerer.wrap(
            ["v": 5, "type": "key", "sid": v.sid, "epoch": 1, "g": g, "devices": [v.pub("D")], "relays": []],
            to: follower, crypto: crypto, now: v.now)
    }

    /// Without internet no relay takes the request: their phone gets it once it proved itself, and once only.
    @Test func thePhoneNearbyGetsTheRequestItself() async throws {
        let h = RuntimeHarness(now: v.now, hub: FakeRelayHub(stored: []))
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby, stays: true)
        let offerer = try Offerer(NostrSDKCrypto())
        _ = try await joinNearby(h, nearby, runtime, offerer)
        nearby.takes()
        let phone = UUID()
        nearby.info(offerer.info(now: v.now), .ours, phone: phone)
        #expect(await eventually { nearby.written.contains { $0.tag("p") == offerer.identity } })
        nearby.info(offerer.info(now: v.now), .ours, phone: phone)
        try await Task.sleep(for: .milliseconds(100))
        #expect(nearby.written.count == 1)
        // an iPhone goes to sleep: the relays rest, and what may wake it stays
        await runtime.rest()
        await runtime.reconnect()
        #expect(nearby.stopped == 0)
        await runtime.stop()
        #expect(nearby.stopped == 1)
    }

    /// docs/48: an offer of another version is shown with who updates, can't be joined, and an older wearer's phone
    /// gets the frozen `version` notice (from a one-time key).
    @Test func anOfferOfAnotherVersionSaysWhoUpdates() async throws {
        let h = RuntimeHarness(now: v.now)
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby)
        let offerer = try Offerer(NostrSDKCrypto())
        await runtime.start()
        await runtime.searchNearby(true)
        let this = offerer.info(now: v.now)
        func info(_ version: Int) -> BleInfo {
            BleInfo(
                nonce: this.nonce, m: this.m, identity: this.identity, relays: [], pairing: this.pairing,
                version: version)
        }
        nearby.info(info(Wire.version + 1), .unknown, phone: UUID())
        var offer: NearbyOffer?
        for await snapshot in await runtime.snapshots() {
            offer = snapshot.nearbyOffer
            if offer?.update == .thisApp { break }
        }
        #expect(offer?.wearerName == "Marta")
        await #expect(throws: FollowerJoinError.updateToJoin) { try await runtime.joinNearby(try #require(offer)) }
        #expect(await h.hub.published().isEmpty, "a newer wearer isn't told")
        nearby.info(info(Wire.version - 1), .unknown, phone: UUID())
        #expect(await eventually { await h.hub.published().contains { $0.tag("p") == offerer.identity } })
        await #expect(throws: FollowerJoinError.inviterUpdates) {
            try await runtime.joinNearby(NearbyOffer(invite: offer!.invite, commit: "", update: .wearer))
        }
        #expect(await !runtime.isFollowing)
        await runtime.stop()
    }

    /// Anybody's phone can offer again and again, each time as somebody else: this app doesn't write to all of them.
    @Test func manyOffersOfAnotherVersionAreNotAllAnswered() async throws {
        let h = RuntimeHarness(now: v.now)
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby)
        let crypto = NostrSDKCrypto()
        let this = try Offerer(crypto).info(now: v.now)
        await runtime.start()
        await runtime.searchNearby(true)
        for _ in 0..<60 {
            let somebody = try crypto.publicKey(of: crypto.generateSecret())
            nearby.info(
                BleInfo(
                    nonce: this.nonce, m: this.m, identity: somebody, relays: [], pairing: this.pairing,
                    version: Wire.version - 1), .unknown, phone: UUID())
        }
        #expect(await eventually { nearby.left.count == 60 })
        #expect(await eventually { await h.hub.published().count == 20 })
        try? await Task.sleep(for: .milliseconds(100))
        #expect(await h.hub.published().count == 20)
        await runtime.stop()
    }

    /// #20: a phone posing as the wearer (another identity, any name) answers and approves at once; the Mac shows the
    /// code but follows nobody until the person confirms it, and a different code ends the join with the key removed.
    @Test func aPhonePosingAsTheWearerIsNeverFollowedWithoutTheCode() async throws {
        let h = RuntimeHarness(now: v.now)
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby)
        let crypto = NostrSDKCrypto()
        let impostor = try Offerer(crypto)
        let (follower, na) = try await joinNearby(h, nearby, runtime, impostor)

        await h.hub.inject(try key(impostor, to: follower))
        try await Task.sleep(for: .milliseconds(100))
        #expect(
            await runtime.currentLink
                == .requested(code: anyCode(h), wearer: "Marta", pairing: .init(code: nil, confirmed: false)))
        #expect(await runtime.confirmNearby(same: true) == false)  // no code yet: nothing to confirm

        await h.hub.inject(
            try impostor.wrap(["v": 5, "type": "pair", "n": impostor.nb], to: follower, crypto: crypto, now: v.now))
        let code = NearbyPairing.code(
            identity: impostor.identity, follower: follower, token: "C_TX2IzrmRf7hg8cATyckQ", followerNonce: na,
            wearerNonce: impostor.nb)
        #expect(
            await eventually {
                await runtime.currentLink
                    == .requested(code: anyCode(h), wearer: "Marta", pairing: .init(code: code, confirmed: false))
            })
        #expect(await !runtime.isFollowing)

        // the real wearer's phone shows another code: the person says so
        #expect(await runtime.confirmNearby(same: false))
        #expect(await runtime.currentLink == .notFollowing)
        #expect(try h.secrets.read(account: KeychainStore.followerAccount) == nil)
        await runtime.stop()
    }

    @Test func theSameCodeLetsTheHeldKeyIn() async throws {
        let h = RuntimeHarness(now: v.now)
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby)
        let crypto = NostrSDKCrypto()
        let wearer = try Offerer(crypto)
        let (follower, _) = try await joinNearby(h, nearby, runtime, wearer)
        // a pair nonce that doesn't open the offer's commitment is not from that phone
        await h.hub.inject(
            try wearer.wrap(
                ["v": 5, "type": "pair", "n": NearbyPairing.nonce()], to: follower, crypto: crypto, now: v.now))
        await h.hub.inject(try key(wearer, to: follower))
        await h.hub.inject(
            try wearer.wrap(["v": 5, "type": "pair", "n": wearer.nb], to: follower, crypto: crypto, now: v.now))
        #expect(
            await eventually {
                if case .requested(_, _, let pairing?) = await runtime.currentLink { return pairing.code != nil }
                return false
            })
        #expect(await !runtime.isFollowing)
        #expect(await runtime.confirmNearby(same: true))
        #expect(await eventually { await runtime.isFollowing })
        await runtime.stop()
    }

    /// The match code in the snapshot (the wearer types it only after a leaked link; unused nearby).
    private func anyCode(_ h: RuntimeHarness) -> String {
        guard let data = try? h.secrets.read(account: KeychainStore.followerAccount),
            let state = try? FollowerState.decode(data)
        else { return "" }
        return state.code
    }

    /// #181: a follow that ended (here: declined) is still listed, yet *Find phones nearby* lists a phone offering
    /// *Pair nearby*, and joining it replaces the ended follow.
    @Test func anEndedFollowStillListsPhonesOfferingPairing() async throws {
        let h = RuntimeHarness(now: v.now, hub: FakeRelayHub(stored: [v.event("invite")]))
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby)
        let crypto = NostrSDKCrypto()
        await runtime.start()
        try await runtime.lookUpAndFollow(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        let state = try FollowerState.decode(try #require(try h.secrets.read(account: KeychainStore.followerAccount)))
        let declined = try crypto.giftWrap(
            kind: Wire.kindToFollower, content: #"{"v":5,"type":"declined"}"#, from: v.secret("I"),
            to: try crypto.publicKey(of: state.follower), expiration: v.now + 3600)
        await h.hub.inject(declined)
        #expect(await eventually { await runtime.currentLink == .declined })

        await runtime.searchNearby(true)
        let marta = try Offerer(crypto)
        nearby.info(marta.info(now: v.now), .unknown, phone: UUID())
        var offer: NearbyOffer?
        for await snapshot in await runtime.snapshots() {
            offer = snapshot.nearbyOffer
            if offer != nil { break }
        }
        try await runtime.joinNearby(try #require(offer))
        #expect(
            await eventually {
                if case .requested(_, "Marta", _?) = await runtime.currentLink { return true }
                return false
            })
        await runtime.stop()
    }

    /// An iPhone whose follow has ended looks for nobody: near any phone with Sukrara both would be woken for nothing, for ever.
    /// Only while the person looks for one.
    @Test(arguments: ["declined", "revoked", "inviteExpired"]) func anEndedFollowStopsLookingOnAnIPhone(
        _ how: String
    ) async throws {
        let h = RuntimeHarness(now: v.now, hub: FakeRelayHub(stored: [v.event("invite")]))
        let made = Mutex<[FakeNearby]>([])
        let runtime = FollowerRuntime(
            secrets: h.secrets, stores: h.stores, crypto: NostrSDKCrypto(), clock: h.clock,
            me: Profile(name: "iPhone", avatar: nil), makeRelays: { _, _ in h.hub.connect() },
            makeNearby: { _ in
                let one = FakeNearby()
                made.withLock { $0.append(one) }
                return one
            }, nearbyStays: true, sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        let running: @Sendable () -> Int = { made.withLock { $0.count { $0.stopped == 0 } } }
        let crypto = NostrSDKCrypto()
        await runtime.start()
        #expect(running() == 0)
        try await runtime.lookUpAndFollow(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        #expect(await eventually { running() == 1 })
        let ended: LinkState
        switch how {
        case "inviteExpired":
            ended = .inviteExpired
            h.clock.advance(by: 40 * 86_400)
            await runtime.reconnect()
        default:
            ended = how == "declined" ? .declined : .revoked
            let state = try FollowerState.decode(
                try #require(try h.secrets.read(account: KeychainStore.followerAccount)))
            let follower = try crypto.publicKey(of: state.follower)
            await h.hub.inject(
                try crypto.giftWrap(
                    kind: Wire.kindToFollower,
                    content: #"{"v":5,"type":"\#(how)"}"#,
                    from: v.secret("I"), to: follower, expiration: v.now + 3600))
        }
        #expect(await eventually { await runtime.currentLink == ended })
        #expect(await eventually { running() == 0 })
        // iOS lets the app run now and then, and puts it to sleep: nobody is looked for
        await runtime.reconnect()
        await runtime.rest()
        #expect(running() == 0)
        await runtime.searchNearby(true)
        #expect(running() == 1)
        await runtime.searchNearby(false)
        #expect(running() == 0)
        await runtime.stop()
    }

    /// A phone that ends each link before its first word is left alone for longer each time, until it speaks.
    @Test func aPhoneThatEndsEachLinkAtOnceIsLeftAloneForLonger() {
        var ended = EndedAtOnce()
        let (phone, other) = (UUID(), UUID())
        #expect((0..<7).map { _ in ended.ended(phone) } == [3, 6, 12, 24, 48, 60, 60])
        #expect(ended.ended(other) == 3)
        ended.spoke(phone)
        #expect(ended.ended(phone) == 3)
    }

    @Test func aPhoneWithNothingToPairWithIsLeftFor5Seconds() async {
        let h = RuntimeHarness(now: v.now)
        let nearby = FakeNearby()
        let runtime = runtime(h, nearby)
        await runtime.start()
        await runtime.searchNearby(true)
        let phone = UUID()
        nearby.info(stranger, .unknown, phone: phone)
        #expect(await eventually { nearby.left == ["\(phone) 5"] })
        await runtime.stop()
    }
}
