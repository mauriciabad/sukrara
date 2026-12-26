// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Synchronization
import Testing

@testable import SukraraShare

/// When the wearer's treatments are all here (contracts/assistants/answers.json `stored`), and that the follower says so.
@Suite(.endsInTime) struct TreatmentsReadTests {
    @Test func everyCase() throws {
        let stored = loadJSON("assistants/answers.json")["stored"] as! [String: Any]
        let cases = stored["cases"] as! [[String: Any]]
        #expect(cases.count >= 25)
        for c in cases {
            var read = TreatmentsRead()
            for step in c["steps"] as! [String] {
                let parts = step.split(separator: " ").map(String.init)
                switch (parts[0], parts[1]) {
                case ("all", "lost"): read.lostAll()
                case ("all", "asked"): read.asked()
                case ("nearby", "connected"): read.nearbyConnected()
                case ("nearby", "began"): read.nearbyBegan()
                case ("nearby", "hour"): read.nearbyHour()
                case ("nearby", "lost"): read.nearbyLost()
                case ("nearby", "unreadable"): read.cantRead("x", sentAt: 100, now: 100, nearby: true)
                case (let relay, "hour"): read.hour(from: relay)
                case (let relay, "treatment"): read.treatment("t", from: relay)
                case (let relay, "end"): read.ended(relay)
                case (let relay, "lost"): read.lost(relay)
                case (_, "other"): read.isOfAnotherVersion("y", by: "w", sentAt: 100)
                case (_, "readable"): read.isKnown("y", by: "w", sentAt: 200)
                case (_, "older"): read.isKnown("y", by: "w", sentAt: 50)
                case (_, "resent"): read.isKnown("y", by: "phone", sentAt: 200)
                case (_, "unreadable"): read.cantRead("x", sentAt: 100, now: 100, nearby: false)
                default: Issue.record("\(step)?")
                }
            }
            #expect(read.isWhole(of: c["relays"] as! Int) == c["read"] as! Bool, "\(c["name"]!)")
        }
    }

    /// Somebody else is followed now: what couldn't be read of the one before isn't missing from their log.
    @Test func theNextPersonsLogIsTheirs() {
        var read = TreatmentsRead()
        read.isOfAnotherVersion("y", by: "w", sentAt: 100)
        read.anotherPerson()
        read.treatment("t", from: "a")
        read.ended("a")
        #expect(read.isWhole(of: 1))
    }

    /// Relays that say only what the test has them say.
    private actor Told: RelayLink {
        nonisolated let inbound: AsyncStream<RelayInbound>
        private nonisolated let continuation: AsyncStream<RelayInbound>.Continuation
        private(set) var asked: [String] = []

        init() { (inbound, continuation) = AsyncStream.makeStream() }
        func start() {}
        func stop() { continuation.finish() }
        func subscribe(_ id: String, _ filter: RelayFilter) { asked.append(id) }
        func close(_ id: String) {}
        func publish(_ event: SignedEvent) {}
        nonisolated func say(_ message: RelayInbound) { continuation.yield(message) }
    }

    /// A follower of the fixture's wearer, its relays and the wearer's phone nearby.
    private struct Following: Sendable {
        let runtime: FollowerRuntime
        let nearby = FakeNearby()
        let made: Pools
        private let events: [String: SignedEvent]

        final class Pools: Sendable {
            private let all = Mutex<[Told]>([])
            var last: Told { all.withLock { $0.last! } }
            var count: Int { all.withLock { $0.count } }
            func make() -> Told {
                let new = Told()
                all.withLock { $0.append(new) }
                return new
            }
        }

        /// `writers`: whether the roster held already lets the other follower add; `relays`: where the wearer sends to, nil = the one
        /// relay of the fixture's roster.
        init(writers: Bool = true, relays: [String]? = nil) throws {
            let fixture = loadJSON("protocol/sync/other-version.json")
            let keys = fixture["keys"] as! [String: [String: String]]
            var state = FollowerState(
                follower: SecretKeyHex(keys["F"]!["sec"]!)!, identity: keys["I"]!["pub"]!, token: "t", code: "0000",
                pair: nil, me: Profile(name: "Mac", avatar: nil), wearer: nil, relays: Wire.defaultRelays)
            state.status = .active
            state.sid = fixture["sid"] as? String
            state.epochs = [.init(n: 1, g: SecretKeyHex(keys["G1"]!["sec"]!)!)]
            state.devices = [keys["D"]!["pub"]!]
            state.writers = writers ? [keys["W"]!["pub"]!] : []
            let told = (fixture["events"] as! [String: Any]).compactMapValues {
                SignedEvent.decode(json: JSONText.encode($0))
            }
            // the relays its roster names, so that it changes nothing but who may add
            var reader = try FollowerSession(state: state, crypto: NostrSDKCrypto())
            #expect(
                reader.receive(try #require(told["roster-1"]), now: fixture["now"] as! Int).verdict
                    == .accepted("roster"))
            state.relays = relays ?? reader.state.relays
            let secrets = InMemorySecretStore()
            secrets.write(try state.encoded(), account: KeychainStore.followerAccount)
            let h = RuntimeHarness(now: fixture["now"] as! Int, secrets: secrets)
            let pools = Pools(), nearby = nearby
            made = pools
            events = told
            runtime = FollowerRuntime(
                secrets: secrets, stores: h.stores, crypto: NostrSDKCrypto(), clock: h.clock,
                me: Profile(name: "Mac", avatar: nil), makeRelays: { _, _ in pools.make() },
                makeNearby: { _ in nearby }, nearbyStays: true,
                sleep: { _ in try await Task.sleep(for: .seconds(3600)) })
        }

        func gives(_ event: String, _ relay: String, as id: String = "treatments") {
            made.last.say(.event(events[event]!, subscription: id, relay: relay))
        }
        func ends(_ relay: String, _ id: String = "treatments") {
            made.last.say(.endOfStored(subscription: id, relay: relay))
        }
        /// Each its treatments, and the end.
        func givesAll(_ relays: String..., as id: String = "treatments") {
            for relay in relays {
                gives("writer-readable", relay, as: id)
                ends(relay, id)
            }
        }
        func now() async -> FollowerSnapshot {
            for await snapshot in await runtime.snapshots() { return snapshot }
            return .empty
        }
        func isRead() async -> Bool { await now().treatmentsRead }
        /// Everything said before is handled: an answer to the last thing said.
        func handled() async {
            let before = await now().relaysConnected ?? 0
            made.last.say(.connection(.connected, relay: "\(UUID())"))
            #expect(await eventually { await now().relaysConnected ?? 0 > before })
        }
    }

    @Test func theFollowerSaysWhenTheyAreAllHere() async throws {
        let f = try Following(relays: Wire.defaultRelays)
        await f.runtime.start()
        // the glucose is here, a relay that has nothing has ended
        f.gives("live-readable", "a", as: "live")
        f.ends("b")
        f.gives("writer-readable", "a")
        await f.handled()
        #expect(await f.now().treatments.count == 1)
        #expect(await !f.isRead())
        // one relay alone may lack the newest
        f.ends("a")
        await f.handled()
        #expect(await !f.isRead())
        f.givesAll("c")
        #expect(await eventually { await f.isRead() })
        // the connection is lost, and the relay is there again
        f.made.last.say(.connection(.disconnected, relay: "a"))
        await f.handled()
        #expect(await !f.isRead())
        f.givesAll("a")
        #expect(await eventually { await f.isRead() })
        // sleep
        await f.runtime.rest()
        #expect(await !f.isRead())
        await f.runtime.reconnect()
        await f.handled()
        #expect(await !f.isRead() && f.made.count == 2)
        f.givesAll("a", "b")
        #expect(await eventually { await f.isRead() })
        await f.runtime.stop()
    }

    /// The wearer's phone was replaced or lets somebody else add: the end of the first question isn't the second's.
    @Test func theEndOfAnEarlierQuestionDoesntCount() async throws {
        let f = try Following(writers: false)
        await f.runtime.start()
        #expect(await f.made.last.asked == ["inbox", "live", "roster", "settings", "treatments", "chunks"])
        f.gives("roster-1", "a", as: "roster")
        #expect(await eventually { await f.made.last.asked.last?.hasPrefix("treatments-") ?? false })
        f.givesAll("a", "b")
        await f.handled()
        #expect(await !f.isRead())
        f.givesAll("a", "b", as: "treatments-2")
        #expect(await eventually { await f.isRead() })
        await f.runtime.stop()
    }

    /// One of another version can't be read the second time either: after sleep the same dose comes again, and it is still missing.
    @Test func anotherVersionStaysUnread() async throws {
        let f = try Following(relays: Wire.defaultRelays)
        await f.runtime.start()
        func all() async {
            for relay in ["a", "b"] { f.gives("writer-older", relay) }
            f.givesAll("a", "b")
            await f.handled()
        }
        await all()
        #expect(await !f.isRead())
        await f.runtime.rest()
        await f.runtime.reconnect()
        await f.handled()
        await all()
        #expect(await !f.isRead())
        await f.runtime.stop()
    }

    /// The relay ends the question by itself after all came: what is logged from then on isn't given.
    @Test func aQuestionTheRelayEnded() async throws {
        let f = try Following(relays: Wire.defaultRelays)
        await f.runtime.start()
        f.givesAll("a", "b")
        #expect(await eventually { await f.isRead() })
        f.made.last.say(.closed(subscription: "treatments", reason: "error: too many", relay: "a"))
        #expect(await eventually { await !f.isRead() })
        await f.runtime.stop()
    }
}
