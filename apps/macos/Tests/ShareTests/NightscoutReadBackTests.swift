// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// When every test here starts, epoch s.
private let start = 1_800_000_000

/// Live readings while a site's old history comes back (#404). The source's own waits (the pause between two pages, the
/// wait for the next reading) move the clock and take no time, so half an hour of read-back is over in seconds.
@Suite(.endsInTime) struct NightscoutReadBackTests {
    static let site = "https://ns.example.org"
    static let other = "https://other.example.org"

    /// One question for entries: when (s since the start), and until when a read-back's page reaches (nil = a live read).
    struct Asked: Sendable {
        var at: Int
        var host: String
        var pageUntil: Int?
    }

    /// The person's site: a reading a minute since `first`.
    final class Server: Sendable {
        let clock: FakeClock
        let first: Int
        /// Every document of an old page is glucose; else only its two ends are, so years of it are read in no time.
        let full: Bool
        let asked = Mutex<[Asked]>([])
        /// The minutes since the start with a low.
        let low = Mutex<ClosedRange<Int>?>(nil)
        let liveStatus = Mutex(200)
        let pageStatus = Mutex(200)

        init(clock: FakeClock, first: Int, full: Bool) {
            self.clock = clock
            self.first = first
            self.full = full
        }

        func answer(_ r: FakeNightscoutHTTP.Request) -> FakeNightscoutHTTP.Answer? {
            if r.path.hasPrefix("/api/v2/authorization/request/") {
                return FakeNightscoutHTTP.json(#"{"token":"jwt-1","exp":1900000000}"#)
            }
            guard r.path == "/api/v1/entries/sgv.json" else { return FakeNightscoutHTTP.json("[]") }
            let now = Int(clock.now.timeIntervalSince1970)
            let from = (Int(r.query("find[date][$gte]") ?? "") ?? 0) / 1000
            let until = r.query("find[date][$lt]").flatMap { Int($0) }.map { $0 / 1000 }
            asked.withLock { $0.append(Asked(at: now - start, host: r.url.host() ?? "", pageUntil: until)) }
            let status = until == nil ? liveStatus.withLock { $0 } : pageStatus.withLock { $0 }
            guard status == 200 else { return FakeNightscoutHTTP.json("", status: status) }
            let newest = ((until ?? now + 1) - 1) / 60 * 60
            let oldest = max(from, first)
            let have = newest < oldest ? 0 : (newest - oldest) / 60 + 1
            let count = min(have, Int(r.query("count") ?? "") ?? 10)
            let lows = low.withLock { $0 }
            let docs = (0..<count).map { i -> String in
                if until != nil, !full, i != 0, i != count - 1 { return #"{"type":"cal"}"# }
                let t = newest - i * 60
                let isLow = t >= start && lows?.contains((t - start) / 60) == true
                return #"{"type":"sgv","sgv":\#(isLow ? 52 : 120),"date":\#(t * 1000)}"#
            }
            return FakeNightscoutHTTP.json("[\(docs.joined(separator: ","))]")
        }
    }

    /// The source's waits: each moves the clock on by itself, up to where `later` lets it.
    final class Time: Sendable {
        private struct State: Sendable {
            var end = Date(timeIntervalSince1970: TimeInterval(start))
            /// When each wait under way is over.
            var waiting: [UUID: Date] = [:]
        }

        let clock: FakeClock
        private let state = Mutex(State())

        init(_ clock: FakeClock) { self.clock = clock }

        func wait(_ s: Double) async throws {
            let id = UUID()
            let due = clock.now.addingTimeInterval(s)
            state.withLock { $0.waiting[id] = due }
            defer { state.withLock { $0.waiting[id] = nil } }
            while state.withLock({ $0.end < due }) { try await Task.sleep(for: .milliseconds(2)) }
            try Task.checkCancellation()
            clock.advance(by: max(0, due.timeIntervalSince(clock.now)))
        }

        /// `seconds` go by: the source does all it has to do in them, and waits for something later.
        func later(_ seconds: Int) async throws {
            let end = state.withLock { s in
                s.end += TimeInterval(seconds)
                return s.end
            }
            let deadline = ContinuousClock.now + .seconds(60)
            while !state.withLock({ s in s.waiting.values.contains { $0 > end } }) {
                try #require(ContinuousClock.now < deadline, "the source never came to rest")
                try await Task.sleep(for: .milliseconds(2))
            }
            clock.advance(by: max(0, end.timeIntervalSince(clock.now)))
        }
    }

    /// A Mac and its person's site: `pages` of 1,000 readings older than the live day.
    struct World {
        let server: Server
        let time: Time
        let source: NightscoutSource
        let dir: URL

        init(pages: Int, full: Bool = false) {
            let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(start)), steady: true)
            let server = Server(clock: clock, first: start - (1440 + pages * 1000 - 1) * 60, full: full)
            let time = Time(clock)
            self.server = server
            self.time = time
            dir = FileManager.default.temporaryDirectory.appending(path: "ns-back-\(UUID().uuidString)")
            source = NightscoutSource(
                http: FakeNightscoutHTTP { server.answer($0) }, kept: dir, clock: clock,
                sleep: { try await time.wait($0) }, pause: { try await time.wait($0) })
        }

        var live: [Int] { server.asked.withLock { $0.filter { $0.pageUntil == nil }.map(\.at) } }
        var back: [Int] { server.asked.withLock { $0.compactMap(\.pageUntil) } }

        func read(_ site: String) async {
            await source.set(NightscoutConfig(site: site, secret: NightscoutSourceTests.token, treatments: false))
        }

        func later(_ seconds: Int) async throws { try await time.later(seconds) }

        func fill(_ site: String = NightscoutReadBackTests.site) throws -> FillMemory? {
            let folder = KeptHistory.folder(KeptHistory.id(.nightscout, site), in: dir)
            let data = try Data(contentsOf: folder.appending(path: "state.json"))
            return try JSONDecoder().decode(NightscoutState.self, from: data).fill
        }

        func snapshot() async throws -> NightscoutSnapshot {
            var snapshots = await source.snapshots().makeAsyncIterator()
            return try #require(await snapshots.next())
        }

        /// No page twice, none left out.
        func expectOnePageAfterTheOther(from n: Int = 0) {
            let list = Array(back.dropFirst(n))
            #expect(zip(list, list.dropFirst()).allSatisfy { $0 - 60_000 == $1 })
        }

        func expectAllCame() async {
            let all = await source.readings(since: .distantPast)
            #expect(all.first.map { Int($0.t.timeIntervalSince1970) } == server.first)
        }

        func close() async {
            await source.set(nil)
            try? FileManager.default.removeItem(at: dir)
        }
    }

    /// Three years of a reading a minute: a low that begins in the middle of their read-back is there for the alerts when it
    /// is without one, and the live reads go on at the same times.
    @Test func aLowWhileThreeYearsComeBackIsReadAsSoonAsWithoutAReadBack() async throws {
        // a site with nothing older than the live day: no read-back to speak of
        let alone = World(pages: 0)
        await alone.read(Self.site)
        try await alone.later(3600)
        let world = World(pages: 1600)
        world.server.low.withLock { $0 = 13...600 }
        await world.read(Self.site)
        try await world.later(16 * 60)
        let middle = try await world.snapshot()
        #expect(middle.readings.last?.mgdl == 52, "a low of minute 13 isn't here at minute 16")
        #expect(middle.fill == .running)
        #expect(world.back.count > 600 && world.back.count < 1600)
        try await world.later(44 * 60)
        #expect(world.live == alone.live)
        #expect(world.back.count == 1600)
        world.expectOnePageAfterTheOther()
        await world.expectAllCame()
        #expect(try world.fill()?.whole == true)
        #expect(try await world.snapshot().bringingBackTo == nil)
        await alone.close()
        await world.close()
    }

    @Test func aStopInTheMiddleEndsItAndThePersonsAskGoesOnWhereItWas() async throws {
        let world = World(pages: 200)
        await world.read(Self.site)
        try await world.later(120)
        await world.source.stopBringingBack()
        try await world.later(300)
        let stopped = world.back.count
        #expect(stopped > 60 && stopped < 200)
        let after = try await world.snapshot()
        #expect(after.fill == .stopped && after.bringingBackTo == nil)
        try await world.later(3600)
        #expect(world.back.count == stopped)
        await world.source.bringBack()
        try await world.later(900)
        world.expectOnePageAfterTheOther()
        await world.expectAllCame()
        #expect(try world.fill()?.whole == true)
        await world.close()
    }

    /// The site stops answering: no page is asked meanwhile, *Stop* is heard all the same, and without one it goes on where
    /// it was.
    @Test(arguments: [false, true])
    func aLiveReadThatFailsHoldsTheReadBack(stop: Bool) async throws {
        let world = World(pages: 400)
        await world.read(Self.site)
        try await world.later(120)
        world.server.liveStatus.withLock { $0 = 429 }
        try await world.later(400)
        let held = world.back.count
        #expect(held > 60 && held < 400)
        try await world.later(240)
        #expect(world.back.count == held)
        if stop {
            await world.source.stopBringingBack()
            let after = try await world.snapshot()
            #expect(after.fill == .stopped && after.bringingBackTo == nil)
        }
        world.server.liveStatus.withLock { $0 = 200 }
        try await world.later(1800)
        if stop {
            #expect(world.back.count == held)
        } else {
            world.expectOnePageAfterTheOther()
            await world.expectAllCame()
        }
        #expect(try world.fill()?.whole == !stop)
        await world.close()
    }

    @Test(arguments: [500, 429])
    func aPageThatFailsLeavesTheLiveReadsAloneAndGoesOnAnHourLater(status: Int) async throws {
        let world = World(pages: 200)
        await world.read(Self.site)
        try await world.later(120)
        world.server.pageStatus.withLock { $0 = status }
        try await world.later(300)
        let failed = world.back.count
        #expect(try world.fill()?.failures == 1)
        #expect(try await world.snapshot().health(at: world.time.clock.now) == .live)
        world.server.pageStatus.withLock { $0 = 200 }
        try await world.later(3000)
        #expect(world.back.count == failed)
        try await world.later(1800)
        // the page that failed is asked again, and nothing else
        try #require(world.back.count > failed)
        #expect(world.back[failed] == world.back[failed - 1])
        world.expectOnePageAfterTheOther(from: failed)
        await world.expectAllCame()
        #expect(try world.fill()?.whole == true)
        await world.close()
    }

    /// Try Again (a treatment written, the network back) in the middle: the live read comes at once, the read-back goes on.
    @Test func tryAgainInTheMiddleReadsLiveAndGoesOn() async throws {
        let world = World(pages: 200)
        await world.read(Self.site)
        try await world.later(120)
        let live = world.live.count
        await world.source.retry()
        let deadline = ContinuousClock.now + .seconds(15)
        while world.live.count == live && ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(5))
        }
        #expect(world.live.count == live + 1)
        try await world.later(900)
        #expect(Set(world.back).count == 200)
        await world.expectAllCame()
        #expect(try world.fill()?.whole == true)
        await world.close()
    }

    @Test func anotherSiteInTheMiddleGetsNothingOfTheEarlierOne() async throws {
        let world = World(pages: 90, full: true)
        await world.read(Self.site)
        try await world.later(60)
        world.server.asked.withLock { $0 = [] }
        await world.read(Self.other)
        try await world.later(600)
        #expect(world.server.asked.withLock { $0.allSatisfy { $0.host == "other.example.org" } })
        world.expectOnePageAfterTheOther()
        await world.expectAllCame()
        #expect(try world.fill(Self.other)?.whole == true)
        // the earlier one, chosen again: on from where its pages were stored
        world.server.asked.withLock { $0 = [] }
        await world.read(Self.site)
        try await world.later(3600)
        #expect(world.back.count > 0 && world.back.count < 90)
        await world.expectAllCame()
        #expect(try world.fill()?.whole == true)
        await world.close()
    }
}
