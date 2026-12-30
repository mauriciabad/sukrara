// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraKotlin
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

@testable import PhoneModel

/// Bluetooth made up: the hub with Android's engine on one side, the Mac's follower on the other, and no internet for either.
@Suite(.serialized, .timeLimit(.minutes(15)))
struct NearbyWayTests {
    /// Android's engine and the follower have the real clock; two minutes pass here in a moment, and nothing may be from the future.
    private func iPhone(_ air: Air) -> LiveWorld {
        LiveWorld(at: Date() - 300) { files in
            let secrets = LockableStore()
            return (
                { log, telling in
                    KotlinSharing(
                        log: log, secrets: secrets, handled: files.sharingHandled, testRelays: [nowhere], radio: air,
                        failed: { Issue.record("survived \($0)") }, telling: telling)
                }, secrets
            )
        }
    }

    @Test func withoutInternetFromTheCodeToTheLow() async throws {
        let air = Air()
        let world = iPhone(air)
        var facts: SharingFacts { world.seen.sharing }
        let sharing = world.logic.sharing
        await world.start()
        await world.reading(120, minutesAgo: 1)
        try await until("never shared") { facts.state == .never }
        // nobody to share with: nothing is advertised
        #expect(!air.isOpen && facts.nearby?.state == .off && facts.nearby?.isOn == false)
        #expect(await sharing.set(name: "Ana").isDone)
        // off until it is asked for, also for pairing
        #expect(await sharing.pairNearby().failure == .notAllowed)
        #expect(await sharing.set(nearby: true).isDone)
        #expect(!air.isOpen)
        #expect(await sharing.pairNearby().isDone)
        try await until("open") { air.isOpen && facts.nearby?.pairingEnds != nil && facts.nearby?.state == .on }
        #expect(facts.invites.isEmpty)

        let berta = NearbyFollower("Berta", air)
        await berta.runtime.start()
        await berta.runtime.searchNearby(true)
        try await until("found") { berta.now?.nearbyFacts.found?.name == "Ana" }
        try await berta.runtime.joinNearby(try #require(berta.now?.nearbyOffer))
        try await until("a request") { facts.requests.first?.isNearby == true }
        try await until("their code") { berta.now?.nearbyFacts.code?.digits != nil }
        let request = facts.requests[0]
        #expect(request.code == berta.now?.nearbyFacts.code?.digits && request.code.count == 6)
        // it was for one
        #expect(facts.nearby?.pairingEnds == nil)

        #expect(await sharing.allow(request.id, canAdd: true, code: nil).isDone)
        try await Task.sleep(for: .seconds(1))
        #expect(berta.now?.link.isFollowing == false)
        #expect(await berta.runtime.confirmNearby(same: true))
        try await until("following") { berta.now?.link.isFollowing == true }
        try await until("120") { await berta.values() == [120] }
        world.clock.advance(by: 60)
        await world.reading(60)
        try await until("the low") { berta.alerts.contains { $0.fires && $0.sgv == 60 } }
        try await until("60") { await berta.values().last == 60 }
        try await until("named") { facts.nearby?.devices.map(\.follower) == [request.id] }

        // what they add gets here the same way
        let carbs = treatment("22222222-2222-4222-8222-222222222222", 20, .carbs, by: .follower)
        #expect(await berta.runtime.send(carbs) != .notAllowed)
        try await until("their carbs") { world.seen.log.entries.contains { $0.id == carbs.id } }

        // asleep, their relays rest and this link stays
        await berta.runtime.rest()
        world.clock.advance(by: 60)
        await world.reading(66)
        try await until("66") { await berta.values().last == 66 }

        // either switch
        #expect(await sharing.set(nearby: false).isDone)
        try await until("closed") { !air.isOpen && facts.nearby?.state == .off }
        #expect(await sharing.set(nearby: true).isDone)
        try await until("open again") { air.isOpen }
        #expect(await sharing.set(on: false).isDone)
        try await until("closed again") { !air.isOpen }
        await berta.runtime.stop()
    }

    @Test func anotherCodeEndsItWithoutAWord() async throws {
        let air = Air()
        let world = iPhone(air)
        let sharing = world.logic.sharing
        await world.start()
        await world.reading(120)
        if case .failure(let why) = await sharing.pairNearby() {
            #expect(why == .notAllowed)
        } else {
            Issue.record("no name")
        }
        #expect(await sharing.set(name: "Ana").isDone)
        #expect(await sharing.set(nearby: true).isDone)
        #expect(await sharing.pairNearby().isDone)
        let berta = NearbyFollower("Berta", air)
        await berta.runtime.start()
        await berta.runtime.searchNearby(true)
        try await until("found") { berta.now?.nearbyOffer != nil }
        try await berta.runtime.joinNearby(try #require(berta.now?.nearbyOffer))
        try await until("their code") { berta.now?.nearbyFacts.code?.digits != nil }
        #expect(await berta.runtime.confirmNearby(same: false))
        try await until("over") { berta.now?.link == .notFollowing }
        #expect(await berta.values().isEmpty)
        // left without anybody: nobody can ask any more
        await sharing.endPairing()
        #expect(world.seen.sharing.nearby?.pairingEnds == nil)
        await berta.runtime.stop()
    }
}

/// Nobody answers there.
private nonisolated let nowhere = "ws://127.0.0.1:9"

/// The radio of the iPhone, and all who are near it.
nonisolated final class Air: NSObject, SukraraKotlin.Radio, @unchecked Sendable {
    private struct State {
        nonisolated(unsafe) var events: RadioEvents?
        var ears: [String: AsyncStream<Data>.Continuation] = [:]
    }
    private let state = Mutex(State())

    var isOpen: Bool { state.withLock { $0.events != nil } }

    func open(events: RadioEvents) {
        nonisolated(unsafe) let events = events
        state.withLock { $0.events = events }
        events.state(state: .on)
    }

    func close() {
        state.withLock {
            $0.events = nil
            $0.ears.values.forEach { $0.finish() }
            $0.ears = [:]
        }
    }

    func send(frame: KotlinByteArray, to: String) -> Bool {
        let data = Data(frame)
        return state.withLock { $0.ears[to] }?.yield(data) != nil
    }

    /// nil = nothing is advertised.
    func listen(as id: String) -> AsyncStream<Data>? {
        let (frames, ear) = AsyncStream.makeStream(of: Data.self)
        let isThere = state.withLock { now in
            guard now.events != nil else { return false }
            now.ears[id] = ear
            now.events?.listens(device: id, longest: 182)
            return true
        }
        return isThere ? frames : nil
    }

    func leave(as id: String) {
        state.withLock {
            $0.ears.removeValue(forKey: id)?.finish()
            $0.events?.left(device: id)
        }
    }

    func write(_ frame: Data, as id: String) async -> Bool {
        await withCheckedContinuation { done in
            state.withLock {
                guard let events = $0.events else { return done.resume(returning: false) }
                events.wrote(device: id, longest: 182, parts: [WritePart(offset: 0, bytes: frame.kotlin)]) {
                    @Sendable in done.resume(returning: $0.boolValue)
                }
            }
        }
    }
}

/// `NearbyCentral` in that air: the real link's rules, no Core Bluetooth.
private actor AirCentral: NearbyTransport {
    nonisolated let events: AsyncStream<NearbyEvent>
    private let tell: AsyncStream<NearbyEvent>.Continuation
    private let air: Air
    private var link: NearbyLink
    private var id = UUID()
    private var life: Task<Void, Never>?
    private var sends: [Int: CheckedContinuation<Bool, Never>] = [:]
    private var count = 0

    init(_ identity: NearbyLink.Identity, _ air: Air) {
        self.air = air
        link = NearbyLink(identity: identity, crypto: NostrSDKCrypto())
        (events, tell) = AsyncStream.makeStream()
    }

    func start() {
        life = Task {
            while !Task.isCancelled {
                id = UUID()
                tell.yield(.state(.searching))
                if let frames = air.listen(as: id.uuidString) {
                    apply(link.connected(mtu: 185, nonce: nonce()))
                    for await frame in frames { apply(link.received(frame, now: Date())) }
                    apply(link.disconnected())
                }
                try? await Task.sleep(for: .milliseconds(100))
            }
        }
    }

    func stop() {
        life?.cancel()
        air.leave(as: id.uuidString)
        apply(link.disconnected())
        tell.finish()
    }

    func update(identity: NearbyLink.Identity) {
        guard link.identity != identity else { return }
        link.identity = identity
        if link.isConnected { apply(link.hello(nonce: nonce())) }
    }

    func send(_ event: SignedEvent) async -> Bool {
        count += 1
        let token = count
        return await withCheckedContinuation {
            sends[token] = $0
            apply(link.send(event, token: token))
        }
    }

    func leave(phone: UUID, for seconds: Double) { if phone == id { air.leave(as: id.uuidString) } }

    private func nonce() -> String { String(UUID().uuidString.lowercased().filter(\.isHexDigit)) }

    private func apply(_ effects: [NearbyLink.Effect]) {
        for effect in effects {
            switch effect {
            case .write(let frame):
                Task { [air, id] in wrote(await air.write(frame, as: id.uuidString)) }
            case .event(let event): tell.yield(.event(event))
            case .info(let info, let owner):
                if owner == .ours { tell.yield(.state(.connected(phone: "iPhone"))) }
                tell.yield(.info(info, owner, phone: id))
            case .sent(let token, let ok): sends.removeValue(forKey: token)?.resume(returning: ok)
            }
        }
    }

    private func wrote(_ ok: Bool) { apply(link.wrote(ok: ok)) }
}

/// A follower who has only that.
private final class NearbyFollower {
    let runtime: FollowerRuntime
    private(set) var now: FollowerSnapshot?
    private(set) var alerts: [AlertPayload] = []
    private let directory = FileManager.default.temporaryDirectory.appending(path: "sukrara-near-\(UUID().uuidString)")
    private var tasks: [Task<Void, Never>] = []

    init(_ name: String, _ air: Air) {
        let clock = SystemClock()
        let runtime = FollowerRuntime(
            secrets: InMemorySecretStore(), stores: .files(SukraraPaths(home: directory), clock: clock),
            crypto: NostrSDKCrypto(), clock: clock, me: Profile(name: name, avatar: nil),
            makeRelays: { _, key in RelayPool(relays: [nowhere], authKey: key, crypto: NostrSDKCrypto()) },
            makeNearby: { AirCentral($0, air) }, nearbyStays: true)
        self.runtime = runtime
        tasks = [
            Task { [weak self] in for await s in await runtime.snapshots() { self?.now = s } },
            Task { [weak self] in for await a in await runtime.alerts() { self?.alerts.append(a) } },
        ]
    }

    func values() async -> [Int] {
        await runtime.readings(since: .now - 3600).sorted { $0.t < $1.t }.map(\.mgdl)
    }

    deinit {
        tasks.forEach { $0.cancel() }
        try? FileManager.default.removeItem(at: directory)
    }
}
