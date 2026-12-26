// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

/// A runtime over a fake relay hub, in-memory Keychain and real file stores in a temp directory.
struct RuntimeHarness {
    let hub: FakeRelayHub
    let secrets: any SecretStoring
    let clock: FakeClock
    let directory: URL
    let stores: FollowerStores
    let runtime: FollowerRuntime

    /// `directory`: an earlier harness's, to relaunch on the same stores. `leaveRelays`: where a `leave` goes (default:
    /// the hub); `sleep`: every wait of the runtime (default: an hour, i.e. none happens in a test).
    init(
        now: Int, hub: FakeRelayHub = FakeRelayHub(), secrets: any SecretStoring = InMemorySecretStore(),
        directory: URL? = nil, leaveRelays: FollowerRuntime.RelayFactory? = nil,
        sleep: @escaping @Sendable (Double) async throws -> Void = { _ in try await Task.sleep(for: .seconds(3600)) }
    ) {
        self.hub = hub
        self.secrets = secrets
        clock = FakeClock(Date(timeIntervalSince1970: Double(now)))
        self.directory =
            directory ?? FileManager.default.temporaryDirectory.appending(path: "sukrara-runtime-\(UUID().uuidString)")
        stores = .files(SukraraPaths(home: self.directory), clock: clock)
        runtime = FollowerRuntime(
            secrets: secrets, stores: stores, crypto: NostrSDKCrypto(), clock: clock,
            me: Profile(name: "Mac", avatar: nil), makeRelays: { _, _ in hub.connect() }, sleep: sleep,
            leaveRelays: leaveRelays)
    }

    var paths: SukraraPaths { SukraraPaths(home: directory) }
}

extension FollowerRuntime {
    /// The person opens `link`, sees who is inviting and clicks *Follow*.
    func lookUpAndFollow(link: String) async throws(FollowerJoinError) {
        try await join(invite: try await lookUp(link: link))
    }
}

/// Polls `condition` for up to 3 s (the runtime processes relay messages on its own tasks).
func eventually(_ condition: @Sendable () async -> Bool) async -> Bool {
    for _ in 0..<300 {
        if await condition() { return true }
        try? await Task.sleep(for: .milliseconds(10))
    }
    return false
}

@Suite(.endsInTime) struct FollowerRuntimeTests {
    let v = OgsVectors.shared
    let crypto = NostrSDKCrypto()

    /// Re-wraps the OGS key delivery (made by the Python reference) to `follower`.
    func keyDelivery(to follower: String) throws -> SignedEvent {
        let rumor = (v.raw["plaintexts"] as! [String: Any])["key-1"] as! [String: Any]
        let content = (rumor["rumor"] as! [String: Any])["content"] as! String
        return try crypto.giftWrap(
            kind: Wire.kindToFollower, content: content, from: v.secret("I"), to: follower,
            expiration: v.now + 3600)
    }

    /// #55: the wearer's new sensor reaches the Mac while it warms up, before any reading (a reading-less live event,
    /// contracts/protocol/sync/sensor-life.json): the snapshot the menu bar and widgets draw carries it, no reading.
    @Test func aWarmingSensorArrivesBeforeAnyReading() async throws {
        let fixture = loadJSON("protocol/sync/sensor-life.json")
        let keys = fixture["keys"] as! [String: [String: String]]
        let now = fixture["now"] as! Int
        var state = FollowerState(
            follower: SecretKeyHex(keys[fixture["follower"] as! String]!["sec"]!)!,
            identity: fixture["identity"] as! String, token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .requested
        let secrets = InMemorySecretStore()
        secrets.write(try state.encoded(), account: KeychainStore.followerAccount)
        let h = RuntimeHarness(now: now, secrets: secrets)
        await h.runtime.start()
        let snapshots = await h.runtime.snapshots()
        let events = fixture["events"] as! [String: Any]
        for name in ["key-1", "roster-1", "sensor-new-warming"] {
            await h.hub.push(try #require(SignedEvent.decode(json: JSONText.encode(events[name]!))))
        }
        let warming = WearerSensor(start: now - 3200, end: now - 3200 + 15 * 86400, warmupEnd: now - 200)
        #expect(await eventually { await h.stores.sensor.load() == warming })
        var shown = false
        for await snapshot in snapshots where snapshot.sensor == warming {
            #expect(snapshot.readings.isEmpty)
            shown = true
            break
        }
        #expect(shown)
        await h.runtime.stop()
    }

    /// #408: after a start the relays bring back what the wearer's phone sent before its own update. Neither the person nor
    /// the wearer's phone hears of it; a phone that really is older is told at its next message (contracts/protocol/sync/
    /// other-version.json, over the relays).
    @Test func anOldMessageAfterAStartTellsNobodyToUpdate() async throws {
        let fixture = loadJSON("protocol/sync/other-version.json")
        let keys = fixture["keys"] as! [String: [String: String]]
        let events = fixture["events"] as! [String: Any]
        let now = fixture["now"] as! Int
        var state = FollowerState(
            follower: SecretKeyHex(keys["F"]!["sec"]!)!, identity: keys["I"]!["pub"]!, token: "t", code: "0000",
            pair: nil, me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .active
        state.sid = fixture["sid"] as? String
        state.epochs = [.init(n: 1, g: SecretKeyHex(keys["G1"]!["sec"]!)!)]
        state.devices = [keys["D"]!["pub"]!]
        state.writers = [keys["W"]!["pub"]!]
        let secrets = InMemorySecretStore()
        secrets.write(try state.encoded(), account: KeychainStore.followerAccount)
        let h = RuntimeHarness(now: now, secrets: secrets)
        func push(_ name: String) async throws {
            await h.hub.push(try #require(SignedEvent.decode(json: JSONText.encode(events[name]!))))
        }
        let identity = SecretKeyHex(keys["I"]!["sec"]!)!
        let notice = JSONText.encode(FollowerMessages.versionBody())
        @Sendable func notices() async -> Int {
            await h.hub.published().filter { (try? crypto.unwrap($0, with: identity))?.content == notice }.count
        }
        await h.runtime.start()
        try await push("treatment-old")
        try await push("writer-readable")  // events are read in order: once this one is stored, the old one was judged
        #expect(await eventually { (try? await h.stores.treatments.load().entries.count) == 1 })
        #expect(await notices() == 0)

        try await push("live-older")
        for await snapshot in await h.runtime.snapshots() where snapshot.update != nil {
            #expect(snapshot.update == .wearer)
            break
        }
        #expect(await eventually { await notices() == 1 })
        await h.runtime.stop()
    }

    @Test func joinRequestThenFollowFillsTheStores() async throws {
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let h = RuntimeHarness(now: v.now, hub: hub)
        await h.runtime.start()
        let snapshots = await h.runtime.snapshots()
        let invite = (v.derivations["invite"] as! [String: Any])["link"] as! String
        try await h.runtime.lookUpAndFollow(link: invite)

        // Requested: the access request (a gift wrap to the identity) went out, the key is in the Keychain.
        let stateData = try #require(try h.secrets.read(account: KeychainStore.followerAccount))
        let state = try FollowerState.decode(stateData)
        #expect(state.status == .requested)
        #expect(state.identity == v.pub("I"))
        let published = await hub.published()
        #expect(published.contains { $0.kind == Wire.kindWrap && $0.tag("p") == v.pub("I") })

        // The wearer allows: key, roster, an hour chunk, a live reading, a wearer treatment.
        let follower = try crypto.publicKey(of: state.follower)
        await hub.inject(try keyDelivery(to: follower))
        #expect(await eventually { await h.runtime.isFollowing })
        for name in ["roster-1", "chunk", "live", "treatment-owner"] { await hub.inject(v.event(name)) }
        #expect(await eventually { (try? await h.stores.readings.load(since: .distantPast).count) ?? 0 > 1 })
        #expect(await eventually { (try? await h.stores.treatments.load().entries.count) == 1 })
        let latest = try #require(try await h.stores.readings.load(since: .distantPast).last)
        #expect(Int(latest.t.timeIntervalSince1970) == 1_792_087_170 && latest.mgdl == 158)
        #expect(
            await h.stores.sensor.load()
                == WearerSensor(start: 1_791_828_000, end: 1_793_124_000, warmupEnd: 1_791_831_600))

        var sawFollowing = false
        for await snapshot in snapshots {
            if case .following = snapshot.link, snapshot.readings.last?.mgdl == 158 {
                sawFollowing = true
                break
            }
        }
        #expect(sawFollowing)
        await h.runtime.stop()
    }

    /// The owner, 2026-11-15: the Mac says whether readings come over Bluetooth nearby or the internet. The snapshot
    /// counts the relays connected (nil until the pool says), and `LinkPath` names the path: Bluetooth first, then the
    /// internet, else offline.
    @Test func theSnapshotSaysHowTheReadingsCome() async throws {
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let h = RuntimeHarness(now: v.now, hub: hub)
        await h.runtime.start()
        let snapshots = await h.runtime.snapshots()
        try await h.runtime.lookUpAndFollow(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        let (_, follower) = try followerKey(h)
        await hub.inject(try keyDelivery(to: follower))
        #expect(await eventually { await h.runtime.isFollowing })
        await hub.connection(.connected)
        var seen: [Int?] = []
        for await snapshot in snapshots {
            guard snapshot.link.isFollowing else { continue }
            if seen.last != snapshot.relaysConnected { seen.append(snapshot.relaysConnected) }
            if snapshot.relaysConnected == 1 {
                #expect(LinkPath.of(snapshot) == .internet)
                await hub.connection(.disconnected)
            }
            if snapshot.relaysConnected == 0, seen.contains(1) {
                #expect(LinkPath.of(snapshot) == .offline)
                break
            }
        }
        await h.runtime.stop()
    }

    @Test func bluetoothNamesThePathWhileItIsConnected() {
        var s = FollowerSnapshot.empty
        s.relaysConnected = 2
        #expect(LinkPath.of(s) == nil, "not following: no path")
        s.link = .following(wearer: "Marta", canWrite: false)
        #expect(LinkPath.of(s) == .internet)
        s.nearby = .connected(phone: "Marta's phone")
        #expect(LinkPath.of(s) == .nearby)
        s.relaysConnected = 0
        #expect(LinkPath.of(s) == .nearby, "over Bluetooth even with no relay")
        s.nearby = .searching
        #expect(LinkPath.of(s) == .offline)
        s.relaysConnected = nil
        #expect(LinkPath.of(s) == nil, "the relays haven't said yet")
    }

    /// A notice from the wearer's identity (`declined`, `invite-used`) gift-wrapped to `follower`.
    func notice(_ type: String, to follower: String) throws -> SignedEvent {
        try crypto.giftWrap(
            kind: Wire.kindToFollower, content: #"{"v":5,"type":"\#(type)"}"#, from: v.secret("I"), to: follower,
            expiration: v.now + 3600)
    }

    /// The follower key in the Keychain now, and its public key.
    func followerKey(_ h: RuntimeHarness) throws -> (state: FollowerState, pub: String) {
        let state = try FollowerState.decode(try #require(try h.secrets.read(account: KeychainStore.followerAccount)))
        return (state, try crypto.publicKey(of: state.follower))
    }

    /// #181: the wearer never answered and the invite expired (the wearer's phone can't allow it any more): a Mac that
    /// was off past the expiry stops waiting as soon as it starts, sends no new request, and takes a new invite.
    @Test func anUnansweredInviteEndsAtItsExpiry() async throws {
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let secrets = InMemorySecretStore()
        let h = RuntimeHarness(now: v.now, hub: hub, secrets: secrets)
        await h.runtime.start()
        let link = (v.derivations["invite"] as! [String: Any])["link"] as! String
        let invite = try await h.runtime.lookUp(link: link)
        try await h.runtime.join(invite: invite)
        #expect(try followerKey(h).state.inviteExpiry == invite.expiry)
        #expect(await eventually { await h.runtime.currentLink != .notFollowing })
        await h.runtime.stop()

        let later = RuntimeHarness(now: invite.expiry + 3600, hub: hub, secrets: secrets, directory: h.directory)
        await later.runtime.start()
        #expect(await eventually { await later.runtime.currentLink == .inviteExpired })
        #expect(try followerKey(later).state.status == .inviteExpired)
        // and a new invite replaces it ("Follow again…")
        await #expect(throws: FollowerJoinError.expired) { try await later.runtime.join(invite: invite) }
    }

    /// #173 / #174: a request waits with its match code, then moves on by itself as the wearer answers (no reconnect,
    /// no polling): Deny → declined, another device first → invite used, Allow → following. A follow that ended takes a
    /// new invite (it replaces the ended one, as on Android, so "Follow again…" works).
    @Test func aWaitingRequestMovesOnByItselfAndAnEndedOneTakesANewInvite() async throws {
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let h = RuntimeHarness(now: v.now, hub: hub)
        await h.runtime.start()
        let invite = (v.derivations["invite"] as! [String: Any])["link"] as! String

        try await h.runtime.lookUpAndFollow(link: invite)
        var (state, follower) = try followerKey(h)
        #expect(await h.runtime.currentLink == .requested(code: state.code, wearer: "Alex", pairing: nil))
        #expect(state.code == Wire.matchCode(followerPublicKey: follower, token: state.token))
        await hub.inject(try notice("declined", to: follower))
        #expect(await eventually { await h.runtime.currentLink == .declined })

        // the person pastes a new link: the ended follow is replaced (a new key, a new request)
        try await h.runtime.lookUpAndFollow(link: invite)
        let declinedKey = follower
        (state, follower) = try followerKey(h)
        #expect(follower != declinedKey)
        #expect(state.status == .requested)
        await hub.inject(try notice("invite-used", to: follower))
        #expect(await eventually { await h.runtime.currentLink == .inviteUsed })

        try await h.runtime.lookUpAndFollow(link: invite)
        (state, follower) = try followerKey(h)
        #expect(await h.runtime.currentLink == .requested(code: state.code, wearer: "Alex", pairing: nil))
        await hub.inject(try keyDelivery(to: follower))
        #expect(await eventually { await h.runtime.currentLink == .following(wearer: "Alex", canWrite: false) })
        // following: a new invite never replaces it
        await #expect(throws: FollowerJoinError.alreadyFollowing) { try await h.runtime.lookUp(link: invite) }
        await h.runtime.stop()
    }

    /// How You Appear: the typed name goes with the request; a change while following is sent at once and kept in
    /// the Keychain state; the snapshot carries both profiles.
    @Test func profileGoesWithTheRequestAndUpdatesWhileFollowing() async throws {
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let h = RuntimeHarness(now: v.now, hub: hub)
        await h.runtime.start()
        await h.runtime.setProfile(name: "  Ana's MacBook ", avatar: nil)
        let invite = (v.derivations["invite"] as! [String: Any])["link"] as! String
        try await h.runtime.lookUpAndFollow(link: invite)
        var state = try FollowerState.decode(try #require(try h.secrets.read(account: KeychainStore.followerAccount)))
        #expect(state.me.name == "Ana's MacBook")
        await hub.inject(try keyDelivery(to: try crypto.publicKey(of: state.follower)))
        #expect(await eventually { await h.runtime.isFollowing })
        let before = await hub.published().count
        let avatar = Avatar.v1(c: 3, s: "rings", a: 30, n: 5)
        await h.runtime.setProfile(name: "", avatar: avatar)  // blank keeps the name
        #expect(await hub.published().count == before + 1)
        state = try FollowerState.decode(try #require(try h.secrets.read(account: KeychainStore.followerAccount)))
        #expect(state.me == Profile(name: "Ana's MacBook", avatar: avatar))
        var seen: Profile?
        for await snapshot in await h.runtime.snapshots() {
            seen = snapshot.me
            break
        }
        #expect(seen == Profile(name: "Ana's MacBook", avatar: avatar))
        await h.runtime.stop()
    }

    /// Wake, the network coming back and a relay change can reconnect at once: the changes run one after another, so
    /// exactly one relay connection stays open (overlapping ones leaked pools that kept their sockets).
    @Test func overlappingReconnectsLeaveOneConnection() async throws {
        let h = RuntimeHarness(now: v.now, hub: FakeRelayHub(stored: [v.event("invite")]))
        await h.runtime.start()
        try await h.runtime.lookUpAndFollow(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        await withTaskGroup(of: Void.self) { group in
            for _ in 0..<8 { group.addTask { await h.runtime.reconnect() } }
        }
        var open = 0
        for relay in h.hub.relays where await !relay.isStopped { open += 1 }
        #expect(open == 1)
        // the triggers that arrived while one was queued joined it
        #expect(h.hub.relays.count < 2 + 8)
        await h.runtime.stop()
        for relay in h.hub.relays { #expect(await relay.isStopped) }
    }

    @Test func unfollowWipesTheWearersDataAndTheKey() async throws {
        let h = RuntimeHarness(now: v.now, hub: FakeRelayHub(stored: [v.event("invite")]))
        await h.runtime.start()
        try await h.runtime.lookUpAndFollow(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        try await h.stores.readings.merge([Reading(t: Date(timeIntervalSince1970: Double(v.now)), mgdl: 120)])
        await h.runtime.unfollow()
        #expect(try h.secrets.read(account: KeychainStore.followerAccount) == nil)
        #expect(try await h.stores.readings.load(since: .distantPast).isEmpty)
        #expect(await h.runtime.currentLink == .notFollowing)
        await h.runtime.stop()
    }

    /// *Keep it* while the disk refuses to put the history aside: nothing of it is deleted, nobody sees it meanwhile, nobody else's goes
    /// over it, and the next start puts it aside. The same person followed again goes on with it.
    @Test func aHistoryToKeepIsntDeletedWhenItCantBePutAside() async throws {
        let v = v
        let link = (v.derivations["invite"] as! [String: Any])["link"] as! String
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let h = RuntimeHarness(now: v.now, hub: hub)
        defer { try? FileManager.default.removeItem(at: h.directory) }
        await h.runtime.start()
        try await h.runtime.lookUpAndFollow(link: link)
        try await h.stores.readings.merge([Reading(t: Date(timeIntervalSince1970: Double(v.now)), mgdl: 120)])
        let kept = h.paths.kept
        try FileManager.default.createDirectory(at: kept, withIntermediateDirectories: true)
        func lock(_ on: Bool) throws {
            try FileManager.default.setAttributes([.posixPermissions: on ? 0o555 : 0o755], ofItemAtPath: kept.path)
        }
        try lock(true)
        await h.runtime.unfollow(keepHistory: true)
        #expect(await h.runtime.currentLink == .notFollowing)
        #expect(try h.secrets.read(account: KeychainStore.followerAccount) == nil)
        for await s in await h.runtime.snapshots() {
            #expect(s.readings.isEmpty)
            break
        }
        #expect(try await h.stores.readings.load(since: .distantPast).map(\.mgdl) == [120])
        await h.runtime.stop()

        // the disk refuses it still, also at the next start; the same person goes on with it
        let again = RuntimeHarness(now: v.now, hub: hub, secrets: h.secrets, directory: h.directory)
        await again.runtime.start()
        #expect(await again.runtime.currentLink == .notFollowing)
        #expect(try await again.stores.readings.load(since: .distantPast).map(\.mgdl) == [120])
        // the app ended before it had written that nobody is followed: it says it once more
        await again.runtime.unfollow(keepHistory: true)
        #expect(try h.secrets.read(account: KeychainStore.followerKeptAccount) != nil)
        try await again.runtime.lookUpAndFollow(link: link)
        #expect(try await again.stores.readings.load(since: .distantPast).map(\.mgdl) == [120])
        await again.runtime.unfollow(keepHistory: true)
        await again.runtime.stop()

        try lock(false)
        let last = RuntimeHarness(now: v.now, hub: hub, secrets: h.secrets, directory: h.directory)
        await last.runtime.start()
        let id = KeychainStore.followerKeptAccount
        #expect(await eventually { (try? h.secrets.read(account: id)) == .some(nil) })
        #expect(try await last.stores.readings.load(since: .distantPast).isEmpty)
        let all = KeptHistory.list(in: kept)
        #expect(all.count == 1)
        #expect(await KeptHistory.readings(try #require(all.first).id, in: kept).map(\.mgdl) == [120])
        await last.runtime.stop()
    }

    @Test func aLinkWithoutAnInviteOnTheRelaysIsNotFound() async throws {
        let h = RuntimeHarness(now: v.now)
        let runtime = FollowerRuntime(
            secrets: h.secrets, stores: h.stores, crypto: crypto, clock: h.clock, me: Profile(name: "Mac", avatar: nil),
            makeRelays: { _, _ in h.hub.connect() }, sleep: { _ in })
        await runtime.start()
        await #expect(throws: FollowerJoinError.notFound) {
            _ = try await runtime.lookUp(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        }
        await #expect(throws: FollowerJoinError.invalidLink) {
            _ = try await runtime.lookUp(link: "https://example.org")
        }
        #expect(await runtime.currentLink == .notFollowing)
        await runtime.stop()
    }

    /// No relay answers the lookup at all (no connection, no end of stored events): offline, not "not found".
    @Test func aLookupNoRelayAnswersIsOffline() async throws {
        let h = RuntimeHarness(now: v.now)
        let runtime = FollowerRuntime(
            secrets: h.secrets, stores: h.stores, crypto: crypto, clock: h.clock, me: Profile(name: "Mac", avatar: nil),
            makeRelays: { _, _ in SilentRelay() }, sleep: { _ in })
        await runtime.start()
        await #expect(throws: FollowerJoinError.offline) {
            _ = try await runtime.lookUp(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        }
        #expect(await runtime.currentLink == .notFollowing)
        await runtime.stop()
    }

    /// The lookup only reads: who is inviting (the invite's profile) comes back, while no key is made, nothing is
    /// published and the link stays *not following* until the person clicks *Follow*. An invite that expired while
    /// they decided is refused.
    @Test func lookingUpShowsWhoIsInvitingAndSendsNothing() async throws {
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let h = RuntimeHarness(now: v.now, hub: hub)
        await h.runtime.start()
        let invite = try await h.runtime.lookUp(link: (v.derivations["invite"] as! [String: Any])["link"] as! String)
        #expect(invite.identity == v.pub("I"))
        #expect(invite.profile?.name == "Alex")
        #expect(try h.secrets.read(account: KeychainStore.followerAccount) == nil)
        #expect(await hub.published().isEmpty)
        #expect(await h.runtime.currentLink == .notFollowing)
        let late = Invite(
            identity: invite.identity, token: invite.token, expiry: v.now - 1, relays: invite.relays,
            profile: invite.profile)
        await #expect(throws: FollowerJoinError.expired) { try await h.runtime.join(invite: late) }
        #expect(try h.secrets.read(account: KeychainStore.followerAccount) == nil)
        await h.runtime.stop()
    }

    @Test func anUnreadableKeychainKeepsTheHistoryAndSaysWhy() async throws {
        let h = RuntimeHarness(now: v.now, secrets: FailingSecretStore())
        try await h.stores.readings.merge([Reading(t: Date(timeIntervalSince1970: Double(v.now)), mgdl: 120)])
        let runtime = FollowerRuntime(
            secrets: FailingSecretStore(), stores: h.stores, crypto: crypto, clock: h.clock,
            me: Profile(name: "Mac", avatar: nil), makeRelays: { _, _ in h.hub.connect() })
        await runtime.start()
        guard case .broken = await runtime.currentLink else {
            Issue.record("expected broken")
            return
        }
        #expect(try await h.stores.readings.load(since: .distantPast).count == 1)
        await runtime.stop()
    }

    @Test func noKeychainItemAtStartWipesLeftovers() async throws {
        let h = RuntimeHarness(now: v.now)
        try await h.stores.readings.merge([Reading(t: Date(timeIntervalSince1970: Double(v.now)), mgdl: 120)])
        await h.runtime.start()
        #expect(try await h.stores.readings.load(since: .distantPast).isEmpty)
        #expect(await h.runtime.currentLink == .notFollowing)
        await h.runtime.stop()
    }

    @Test func treatmentOutboxGoesSendingSentAccepted() async throws {
        // The OGS writer W (roster-1-writer lists it), waiting for its key.
        var state = FollowerState(
            follower: v.secret("W"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .requested
        let secrets = InMemorySecretStore()
        secrets.write(try state.encoded(), account: KeychainStore.followerAccount)
        let hub = FakeRelayHub()
        let h = RuntimeHarness(now: v.now, hub: hub)
        let runtime = FollowerRuntime(
            secrets: secrets, stores: h.stores, crypto: crypto, clock: h.clock, me: state.me,
            makeRelays: { _, _ in hub.connect() }, sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        await runtime.start()
        await hub.inject(try keyDelivery(to: v.pub("W")))
        await hub.inject(v.event("roster-1-writer"))
        #expect(await eventually { await runtime.currentLinkIsWriter() })
        let entry = Treatment(
            id: "0b9e3f52-7c1d-4e8a-9f60-123456789abd", k: .rapid, a: 2, t: Int64(v.now - 60),
            u: Int64(v.now) * 1000, o: .follower)
        // #315: one this Mac can't store isn't sent, and isn't in the log (a folder in the file's place: every write fails)
        let file = SukraraPaths(home: h.directory).appSupport.appending(path: TreatmentFileStore.fileName)
        try? FileManager.default.removeItem(at: file)
        try FileManager.default.createDirectory(
            at: file.appending(path: "in-the-way"), withIntermediateDirectories: true)
        #expect(await runtime.send(entry) == .notStored)
        try FileManager.default.removeItem(at: file)
        #expect((try? await h.stores.treatments.load().entries[entry.id]) == nil)
        #expect(await runtime.send(entry) == .sending)
        // FakeRelay answers OK true at once → sent.
        #expect(await eventually { (try? await h.stores.treatments.load().entries[entry.id]?.delivery) == .sent })
        // The wearer's phone (device D, in the roster) echoes the same version → accepted, and the snapshot says so.
        let echo = try FollowerMessages(crypto: crypto, follower: v.secret("D")).treatment(
            TreatmentPayload(
                id: entry.id, kind: "rapid", amount: 2, t: Int(entry.t), note: "", u: Int(entry.u), deleted: false,
                origin: "follower"),
            sid: v.sid, groupSecret: v.secret("G1"), createdAt: v.now + 5)
        await hub.inject(echo)
        #expect(await eventually { (try? await h.stores.treatments.load().entries[entry.id]?.delivery) == .accepted })
        #expect(
            await eventually {
                var snapshots = await runtime.snapshots().makeAsyncIterator()
                return await snapshots.next()?.deliveries[entry.id] == .accepted
            })
        await runtime.stop()
    }
}

/// Relays that never answer (this Mac offline): nothing ever arrives on `inbound` until stopped.
actor SilentRelay: RelayLink {
    nonisolated let inbound: AsyncStream<RelayInbound>
    private let continuation: AsyncStream<RelayInbound>.Continuation

    init() { (inbound, continuation) = AsyncStream.makeStream() }

    func start() {}
    func stop() { continuation.finish() }
    func subscribe(_ id: String, _ filter: RelayFilter) {}
    func close(_ id: String) {}
    func publish(_ event: SignedEvent) {}
}

/// Lets the runtime's 90 s history waits pass one at a time, when the test says (every other wait blocks).
final class HistoryGate: @unchecked Sendable {
    // Guarded by `lock`.
    private let lock = NSLock()
    private var waiting: [CheckedContinuation<Void, Never>] = []
    private var credits = 0

    func sleep(_ seconds: Double) async throws {
        guard seconds == FollowerRuntimeHistoryTests.historyDelay else {
            try await Task.sleep(for: .seconds(3600))
            return
        }
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in
            let now = lock.withLock { () -> Bool in
                if credits > 0 {
                    credits -= 1
                    return true
                }
                waiting.append(c)
                return false
            }
            if now { c.resume() }
        }
    }

    /// One wait ends (now, or as soon as the runtime starts it).
    func pass() {
        let c = lock.withLock { () -> CheckedContinuation<Void, Never>? in
            if waiting.isEmpty {
                credits += 1
                return nil
            }
            return waiting.removeFirst()
        }
        c?.resume()
    }
}

/// PROTOCOL-v2 "Missing history" on a fake clock: 90 s after the backfill the runtime asks once for the empty hours
/// of a live stream, checks again 90 s later without asking twice, and asks again only 30 min after its last request.
@Suite(.endsInTime) struct FollowerRuntimeHistoryTests {
    static let historyDelay: Double = 90
    let v = OgsVectors.shared
    let crypto = NostrSDKCrypto()

    @Test func emptyHoursOfALiveStreamAreAskedForAtMostEveryHalfHour() async throws {
        let hub = FakeRelayHub(stored: [v.event("invite")])
        let gate = HistoryGate()
        let h = RuntimeHarness(now: v.now, hub: hub)
        let runtime = FollowerRuntime(
            secrets: h.secrets, stores: h.stores, crypto: crypto, clock: h.clock, me: Profile(name: "Mac", avatar: nil),
            makeRelays: { _, _ in hub.connect() }, sleep: { try await gate.sleep($0) })
        await runtime.start()
        let invite = (v.derivations["invite"] as! [String: Any])["link"] as! String
        try await runtime.lookUpAndFollow(link: invite)
        let state = try FollowerState.decode(try #require(try h.secrets.read(account: KeychainStore.followerAccount)))
        await hub.inject(
            try crypto.giftWrap(
                kind: Wire.kindToFollower,
                content: ((v.raw["plaintexts"] as! [String: Any])["key-1"] as! [String: Any])["rumor"]
                    .flatMap { ($0 as? [String: Any])?["content"] as? String } ?? "",
                from: v.secret("I"), to: try crypto.publicKey(of: state.follower), expiration: v.now + 3600))
        #expect(await eventually { await runtime.isFollowing })
        for name in ["roster-1", "chunk", "live"] { await hub.inject(v.event(name)) }
        #expect(await eventually { (try? await h.stores.readings.load(since: .distantPast).count) ?? 0 > 1 })

        // the wraps to the identity: the access request so far; a history request is one more
        @Sendable func requests() async -> Int { await hub.published().filter { $0.tag("p") == v.pub("I") }.count }
        let before = await requests()
        gate.pass()  // 90 s after the backfill: the empty hours are asked for
        #expect(await eventually { await requests() == before + 1 })
        gate.pass()  // 90 s later: still empty, but the last request was just now
        try await Task.sleep(for: .milliseconds(300))
        #expect(await requests() == before + 1)

        // 31 min later, readings still arriving: a reconnect's backfill asks again
        h.clock.advance(by: 31 * 60)
        try await h.stores.readings.merge([Reading(t: h.clock.now, mgdl: 120)])
        await runtime.reconnect()
        gate.pass()
        #expect(await eventually { await requests() == before + 2 })
        await runtime.stop()
    }
}

extension FollowerRuntime {
    /// Test helper: the link state of the newest snapshot.
    var currentLink: LinkState {
        get async {
            var iterator = snapshots().makeAsyncIterator()
            return await iterator.next()?.link ?? .notFollowing
        }
    }

    var isFollowing: Bool { get async { await currentLink.isFollowing } }

    /// Test helper: the newest snapshot.
    var snapshotNow: FollowerSnapshot {
        get async {
            var iterator = snapshots().makeAsyncIterator()
            return await iterator.next() ?? .empty
        }
    }

    func currentLinkIsWriter() async -> Bool {
        if case .following(_, let canWrite) = await currentLink { return canWrite }
        return false
    }
}

/// A Keychain that can't be read (locked / access denied).
final class FailingSecretStore: SecretStoring {
    func read(account: String) throws -> Data? { throw KeychainError.status(-25308) }
    func write(_ data: Data, account: String) throws { throw KeychainError.status(-25308) }
    func delete(account: String) throws { throw KeychainError.status(-25308) }
}

/// A Keychain that refuses reads until `recover()` (the login keychain not unlocked yet at a login-item launch).
final class FlakySecretStore: SecretStoring, @unchecked Sendable {
    // Guarded by `lock`.
    private let lock = NSLock()
    private var failing = true
    private let inner = InMemorySecretStore()

    func recover() { lock.withLock { failing = false } }

    func read(account: String) throws -> Data? {
        if lock.withLock({ failing }) { throw KeychainError.status(-25308) }
        return inner.read(account: account)
    }

    func write(_ data: Data, account: String) throws { inner.write(data, account: account) }
    func delete(account: String) throws { inner.delete(account: account) }
}

/// r-code-mac H2: an unreadable Keychain at start is retried (backoff and every reconnect) and the snapshot says this
/// Mac still follows, so the app keeps alerting on the stored readings.
@Suite(.endsInTime) struct KeychainRetryTests {
    let v = OgsVectors.shared
    let requested = LinkState.requested(code: "0000", wearer: nil, pairing: nil)

    func secrets() throws -> FlakySecretStore {
        var state = FollowerState(
            follower: v.secret("F"), identity: v.pub("I"), token: "t", code: "0000", pair: nil,
            me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
        state.status = .requested
        let secrets = FlakySecretStore()
        try secrets.write(try state.encoded(), account: KeychainStore.followerAccount)
        return secrets
    }

    func runtime(
        _ secrets: FlakySecretStore, _ h: RuntimeHarness, sleep: @escaping @Sendable (Double) async throws -> Void
    )
        -> FollowerRuntime
    {
        FollowerRuntime(
            secrets: secrets, stores: h.stores, crypto: NostrSDKCrypto(), clock: h.clock,
            me: Profile(name: "Mac", avatar: nil), makeRelays: { _, _ in h.hub.connect() }, sleep: sleep)
    }

    @Test func reconnectReadsTheKeychainAgain() async throws {
        let secrets = try secrets()
        let h = RuntimeHarness(now: v.now, secrets: secrets)
        try await h.stores.readings.merge([Reading(t: Date(timeIntervalSince1970: Double(v.now)), mgdl: 120)])
        let runtime = runtime(secrets, h) { _ in try await Task.sleep(for: .seconds(3600)) }
        await runtime.start()
        var snapshots = await runtime.snapshots().makeAsyncIterator()
        let broken = try #require(await snapshots.next())
        guard case .broken = broken.link else {
            Issue.record("expected broken, got \(broken.link)")
            return
        }
        #expect(broken.keychainUnreadable)
        #expect(broken.readings.count == 1)  // still the wearer's
        secrets.recover()
        await runtime.reconnect()
        let requested = requested
        #expect(await eventually { await runtime.currentLink == requested })
        await runtime.stop()
    }

    @Test func retriesOnItsOwnWithBackoff() async throws {
        let secrets = try secrets()
        let h = RuntimeHarness(now: v.now, secrets: secrets)
        let delays = DelayLog()
        let runtime = runtime(secrets, h) { seconds in
            delays.add(seconds)
            try await Task.sleep(for: .milliseconds(20))
        }
        await runtime.start()
        #expect(await eventually { delays.values.count >= 3 })
        #expect(Array(delays.values.prefix(3)) == [5, 10, 20])
        secrets.recover()
        let requested = requested
        #expect(await eventually { await runtime.currentLink == requested })
        await runtime.stop()
    }
}

/// The delays a runtime asked to sleep, in order.
final class DelayLog: @unchecked Sendable {
    // Guarded by `lock`.
    private let lock = NSLock()
    private var log: [Double] = []

    func add(_ seconds: Double) { lock.withLock { log.append(seconds) } }
    var values: [Double] { lock.withLock { log } }
}
