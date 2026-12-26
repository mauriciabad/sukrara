// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraShare
import SukraraTesting
import Testing

/// RelayPool over scripted sockets: no test opens a network connection.
@Suite(.endsInTime) struct RelayPoolTests {
    let v = OgsVectors.shared
    let crypto = NostrSDKCrypto()
    let relay = "wss://relay.test.invalid"

    func pool(_ factory: FakeWebSocketFactory, authKey: SecretKeyHex? = nil) -> RelayPool {
        RelayPool(
            relays: [relay, "https://not-a-relay.invalid"], authKey: authKey, crypto: crypto, factory: factory,
            // reconnect delays pass at once; the watchdog's 60 s tick waits until the test ends (cancelled by stop)
            sleep: { seconds in
                if seconds >= 60 { try await Task.sleep(for: .seconds(3600)) } else { await Task.yield() }
            }, now: { 1_792_087_200 })
    }

    @Test func backoffDoublesToTheCapWithJitter() {
        let b = Backoff()
        #expect(b.delay(attempt: 0, jitter: 1) == 2)
        #expect(b.delay(attempt: 3, jitter: 1) == 16)
        #expect(b.delay(attempt: 30, jitter: 1) == 300)
        #expect(b.delay(attempt: 3, jitter: 0.5) == 8)
    }

    @Test func onlySecureRelaysAndSubscriptionsResentAfterReconnect() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.subscribe("live", RelayFilter(kinds: [Wire.kindLive], authors: [v.pub("D")]))
        await pool.start()
        #expect(await factory.waitForConnections(1))
        #expect(factory.urls.map(\.absoluteString) == [relay])  // only wss:// relays are used
        let first = factory.sockets[0]
        #expect(await first.waitUntilSent { $0.contains { $0.hasPrefix("[\"REQ\",\"live\"") } })
        await pool.publish(v.event("access-request"))
        first.fail()
        #expect(await factory.waitForConnections(2))
        let second = factory.sockets[1]
        #expect(
            await second.waitUntilSent { sent in
                sent.contains { $0.hasPrefix("[\"REQ\",\"live\"") } && sent.contains { $0.hasPrefix("[\"EVENT\"") }
            })
        await pool.stop()
    }

    /// What time it is by a relay is told once, before anything it sends (#396).
    @Test func aRelaysTimeIsToldAsItConnects() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.start()
        #expect(await factory.waitForConnections(1))
        let at = Date(timeIntervalSince1970: 1_792_087_200)
        factory.sockets[0].served = at
        for _ in 0..<2 { factory.sockets[0].push("[\"EOSE\",\"live\"]") }
        var told: [RelayInbound] = []
        for await message in pool.inbound {
            told.append(message)
            if told.count == 4 { break }
        }
        let end = RelayInbound.endOfStored(subscription: "live", relay: "relay.test.invalid")
        #expect(told == [.served(at), .connection(.connected, relay: "relay.test.invalid"), end, end])
        await pool.stop()
    }

    @Test func sameFilterIsNotResent() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.start()
        #expect(await factory.waitForConnections(1))
        let filter = RelayFilter(kinds: [Wire.kindWrap], p: [v.pub("F")])
        await pool.subscribe("inbox", filter)
        await pool.subscribe("inbox", filter)
        let socket = factory.sockets[0]
        #expect(await socket.waitUntilSent { !$0.isEmpty })
        #expect(socket.sent.filter { $0.hasPrefix("[\"REQ\"") }.count == 1)
        await pool.stop()
    }

    @Test func eventsEndOfStoredAndOkReachInbound() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.subscribe("live", RelayFilter(kinds: [Wire.kindLive], authors: [v.pub("D")]))
        await pool.start()
        #expect(await factory.waitForConnections(1))
        let socket = factory.sockets[0]
        let live = v.event("live")
        socket.push("[\"EVENT\",\"live\",\(live.json())]")
        socket.push("[\"EOSE\",\"live\"]")
        socket.push("[\"OK\",\"abc\",false,\"blocked\"]")
        var got: [RelayInbound] = []
        for await message in pool.inbound {
            got.append(message)
            if got.count == 4 { break }
        }
        #expect(
            got == [
                .connection(.connected, relay: "relay.test.invalid"),
                .event(live, subscription: "live", relay: "relay.test.invalid"),
                .endOfStored(subscription: "live", relay: "relay.test.invalid"),
                .ok(
                    RelayOk(eventId: "abc", accepted: false, message: "blocked"), relay: "relay.test.invalid",
                    url: relay),
            ])
        await pool.stop()
    }

    @Test func onlyEventsMatchingAnOpenSubscriptionReachInbound() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.subscribe("live", RelayFilter(kinds: [Wire.kindLive], authors: [v.pub("D")]))
        await pool.start()
        #expect(await factory.waitForConnections(1))
        let socket = factory.sockets[0]
        let live = v.event("live")
        let stranger = try crypto.sign(
            kind: Wire.kindLive, content: "x", tags: [], createdAt: v.now, with: v.secret("X"))
        let otherKind = try crypto.sign(
            kind: Wire.kindData, content: "x", tags: [["d", "z"]], createdAt: v.now, with: v.secret("D"))
        socket.push("[\"EVENT\",\"live\",\(stranger.json())]")
        socket.push("[\"EVENT\",\"live\",\(otherKind.json())]")
        socket.push("[\"EVENT\",\"never-opened\",\(live.json())]")
        socket.push("[\"EVENT\",\"live\",\(live.json())]")
        socket.push("[\"EOSE\",\"live\"]")
        var events: [SignedEvent] = []
        for await message in pool.inbound {
            if case .event(let e, _, _) = message { events.append(e) }
            if case .endOfStored = message { break }
        }
        #expect(events == [live])
        await pool.stop()
    }

    @Test func aRelaySendingMoreEventsThanItsBudgetLosesItsSocket() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.start()
        #expect(await factory.waitForConnections(1))
        let socket = factory.sockets[0]
        let frame = "[\"EVENT\",\"none\",\(v.event("live").json())]"
        // the clock stands still: no refill
        for _ in 0..<RelayPool.eventBurst { socket.push(frame) }
        socket.push("[\"EOSE\",\"none\"]")
        for await message in pool.inbound { if case .endOfStored = message { break } }
        #expect(factory.sockets.count == 1, "a full start's burst is fine")
        socket.push(frame)
        #expect(await factory.waitForConnections(2))
        await pool.stop()
    }

    @Test func authRequiredAnsweredWithNip42ThenReqResent() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory, authKey: v.secret("F"))
        await pool.subscribe("inbox", RelayFilter(kinds: [Wire.kindWrap], p: [v.pub("F")]))
        await pool.start()
        #expect(await factory.waitForConnections(1))
        let socket = factory.sockets[0]
        socket.push("[\"AUTH\",\"challenge-1\"]")
        socket.push("[\"CLOSED\",\"inbox\",\"auth-required: wraps only for their recipient\"]")
        #expect(await socket.waitUntilSent { $0.contains { $0.hasPrefix("[\"AUTH\"") } })
        let authFrame = try #require(socket.sent.first { $0.hasPrefix("[\"AUTH\"") })
        let array = try #require(try JSONSerialization.jsonObject(with: Data(authFrame.utf8)) as? [Any])
        let auth = try #require(SignedEvent.decode(json: JSONText.encode(array[1])))
        #expect(auth.kind == Wire.kindAuth)
        #expect(auth.pubkey == v.pub("F"))
        #expect(auth.tag("challenge") == "challenge-1")
        #expect(auth.tag("relay") == relay)
        #expect(crypto.verify(auth))
        socket.push("[\"OK\",\"\(auth.id)\",true,\"\"]")
        #expect(await socket.waitUntilSent { $0.filter { $0.hasPrefix("[\"REQ\",\"inbox\"") }.count == 2 })
        await pool.stop()
    }

    @Test func authRequiredBeforeTheChallengeIsAnsweredWhenItArrives() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory, authKey: v.secret("F"))
        await pool.subscribe("inbox", RelayFilter(kinds: [Wire.kindWrap], p: [v.pub("F")]))
        await pool.start()
        #expect(await factory.waitForConnections(1))
        let socket = factory.sockets[0]
        socket.push("[\"CLOSED\",\"inbox\",\"auth-required: who are you\"]")
        socket.push("[\"AUTH\",\"late-challenge\"]")
        #expect(
            await socket.waitUntilSent { $0.contains { $0.hasPrefix("[\"AUTH\"") && $0.contains("late-challenge") } })
        await pool.stop()
    }

    @Test func closedWithoutAnAuthKeyReachesInbound() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.start()
        #expect(await factory.waitForConnections(1))
        factory.sockets[0].push("[\"CLOSED\",\"inbox\",\"auth-required: x\"]")
        var got: [RelayInbound] = []
        for await message in pool.inbound {
            got.append(message)
            if got.count == 2 { break }
        }
        #expect(got.last == .closed(subscription: "inbox", reason: "auth-required: x", relay: "relay.test.invalid"))
        await pool.stop()
    }

    /// r-code-mac H3: a relay whose ping is never answered (half-open after sleep / a Wi-Fi roam) is dropped at the
    /// ping deadline and doesn't hold up the other relay's ping; the unanswered ping is cancelled then too.
    @Test func aHungPingIsDroppedAndDoesNotHoldUpTheOtherRelays() async throws {
        let factory = FakeWebSocketFactory()
        let clock = TestClock(1_792_087_200)
        let (ticks, tick) = AsyncStream.makeStream(of: Void.self)
        let pool = RelayPool(
            relays: [relay, "wss://second.test.invalid"], authKey: nil, crypto: crypto, factory: factory,
            sleep: { seconds in
                if seconds >= 60 {  // the watchdog's minute: one per tick
                    for await _ in ticks { return }
                    throw CancellationError()
                } else if seconds == RelayPool.pingTimeout {
                    try await Task.sleep(for: .milliseconds(200))
                } else {
                    await Task.yield()  // reconnect delays pass at once
                }
            }, now: { clock.now })
        await pool.start()
        #expect(await factory.waitForConnections(2))
        let (hung, healthy) = (factory.sockets[0], factory.sockets[1])
        hung.push("[\"NOTICE\",\"hi\"]")
        healthy.push("[\"NOTICE\",\"hi\"]")
        #expect(await eventually { await pool.connectedCount == 2 })
        hung.pingHangs = true
        clock.now += 200  // both silent for 200 s: pinged, not yet dropped
        tick.yield()
        #expect(await eventually { hung.isCancelled && healthy.pingCount == 1 })
        #expect(!healthy.isCancelled)
        #expect(await eventually { hung.openPings == 0 })  // the unanswered ping stopped waiting at the deadline
        await pool.stop()
    }

    /// A pool whose reconnect delays are recorded and pass at once (jitter 1: the delays are exact).
    func recordingPool(_ factory: FakeWebSocketFactory, delays: TestDelays, clock: TestClock) -> RelayPool {
        RelayPool(
            relays: [relay], authKey: nil, crypto: crypto, factory: factory,
            sleep: { seconds in
                if seconds == 60 {  // the watchdog's minute: waits until the test ends (cancelled by stop)
                    try await Task.sleep(for: .seconds(3600))
                } else {
                    delays.append(seconds)
                    await Task.yield()
                }
            }, now: { clock.now }, jitter: { 1 })
    }

    /// #263: nostr.mom answered every connection and closed it; the Mac reconnected every 2 s for days (and kept every
    /// socket: 4.7 GB). A relay that answers and then closes waits longer each time.
    @Test func aRelayThatAnswersThenClosesWaitsLongerEachTime() async throws {
        let factory = FakeWebSocketFactory()
        let delays = TestDelays()
        let pool = recordingPool(factory, delays: delays, clock: TestClock(1_792_087_200))
        await pool.start()
        for n in 1...6 {
            #expect(await factory.waitForConnections(n))
            factory.sockets[n - 1].push("[\"NOTICE\",\"bye\"]")
            factory.sockets[n - 1].fail()
        }
        #expect(await factory.waitForConnections(7))
        #expect(delays.all == [2, 4, 8, 16, 32, 64])
        await pool.stop()
    }

    /// A connection that stayed open a minute after the relay's first message starts the delays over.
    @Test func aConnectionThatHeldStartsTheDelaysOver() async throws {
        let factory = FakeWebSocketFactory()
        let delays = TestDelays()
        let clock = TestClock(1_792_087_200)
        let pool = recordingPool(factory, delays: delays, clock: clock)
        await pool.start()
        for n in 1...3 {
            #expect(await factory.waitForConnections(n))
            let socket = factory.sockets[n - 1]
            socket.push("[\"NOTICE\",\"hi\"]")
            #expect(await eventually { await pool.connectedCount == 1 })
            if n == 3 { clock.now += Backoff().resetAfter }
            socket.fail()
        }
        #expect(await factory.waitForConnections(4))
        #expect(delays.all == [2, 4, 2])
        await pool.stop()
    }

    @Test func stopIsTerminalAndClosesTheSockets() async throws {
        let factory = FakeWebSocketFactory()
        let pool = pool(factory)
        await pool.start()
        #expect(await factory.waitForConnections(1))
        factory.sockets[0].push("[\"NOTICE\",\"hi\"]")
        for await message in pool.inbound where message == .connection(.connected, relay: "relay.test.invalid") {
            break
        }
        #expect(await pool.connectedCount == 1)
        await pool.stop()
        #expect(factory.sockets[0].isCancelled)
        #expect(await pool.connectedCount == 0)
        await pool.start()
        try await Task.sleep(for: .milliseconds(50))
        #expect(factory.sockets.count == 1)  // no reconnect after stop
        for await _ in pool.inbound {}  // returns: the stream is finished
    }
}

/// The reconnect delays a pool asked for, in order.
final class TestDelays: @unchecked Sendable {
    // Guarded by `lock`.
    private let lock = NSLock()
    private var seconds: [Double] = []

    func append(_ delay: Double) { lock.withLock { seconds.append(delay) } }
    var all: [Double] { lock.withLock { seconds } }
}

/// A wall clock the test moves by hand.
final class TestClock: @unchecked Sendable {
    // Guarded by `lock`.
    private let lock = NSLock()
    private var seconds: Int

    init(_ seconds: Int) { self.seconds = seconds }

    var now: Int {
        get { lock.withLock { seconds } }
        set { lock.withLock { seconds = newValue } }
    }
}
