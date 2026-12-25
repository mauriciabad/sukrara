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
/// wait for the next reading) and a page's slow answer move the clock and take no time, so half an hour of read-back is
/// over in seconds.
@Suite(.endsInTime) struct NightscoutReadBackTests {
    static let site = "https://ns.example.org"
    static let other = "https://other.example.org"

    /// One question for entries: when (s since the start), and until when a read-back's page reaches (nil = a live read).
    struct Asked: Sendable {
        var at: Int
        var host: String
        var pageUntil: Int?
        var count: Int
    }

    /// The person's site, and another person's at `other`: a reading every `step` seconds since `first`.
    final class Server: Sendable {
        let clock: FakeClock
        let first: Int
        let step: Int
        /// Every document of an old page is glucose; else only its two ends are, so years of it are read in no time.
        let full: Bool
        let asked = Mutex<[Asked]>([])
        /// The minutes since the start with a low.
        let low = Mutex<ClosedRange<Int>?>(nil)
        /// The documents of these times (epoch s) have this as their `sgv`: a sensor's error code, or no number.
        let hole = Mutex<(times: ClosedRange<Int>, sgv: String)?>(nil)
        let liveStatus = Mutex(200)
        let pageStatus = Mutex(200)
        /// The pages (the first one asked is 1) that fail, each once.
        let failing = Mutex<Set<Int>>([])
        /// How long a page of 1,000 readings takes to arrive (s), a smaller one less by as much.
        let pageSeconds = Mutex(0.0)
        /// The last live read was answered: its wait is one for pages.
        let answered = Mutex(false)

        init(clock: FakeClock, first: Int, step: Int, full: Bool) {
            self.clock = clock
            self.first = first
            self.step = step
            self.full = full
        }

        static func mgdl(_ host: String?) -> Int { host == "other.example.org" ? 91 : 120 }

        /// How long the answer takes (s).
        func seconds(_ r: FakeNightscoutHTTP.Request) -> Double {
            guard r.query("find[date][$lt]") != nil else { return 0 }
            return pageSeconds.withLock { $0 } * (Double(r.query("count") ?? "") ?? 0) / 1000
        }

        /// A question as it is asked (its answer may come much later, or never).
        func ask(_ r: FakeNightscoutHTTP.Request) {
            guard r.path == "/api/v1/entries/sgv.json" else { return }
            let until = r.query("find[date][$lt]").flatMap { Int($0) }.map { $0 / 1000 }
            let at = Int(clock.now.timeIntervalSince1970) - start
            let count = Int(r.query("count") ?? "") ?? 0
            asked.withLock { $0.append(Asked(at: at, host: r.url.host() ?? "", pageUntil: until, count: count)) }
        }

        func answer(_ r: FakeNightscoutHTTP.Request) -> FakeNightscoutHTTP.Answer? {
            if r.path.hasPrefix("/api/v2/authorization/request/") {
                return FakeNightscoutHTTP.json(#"{"token":"jwt-1","exp":1900000000}"#)
            }
            guard r.path == "/api/v1/entries/sgv.json" else { return FakeNightscoutHTTP.json("[]") }
            let now = Int(clock.now.timeIntervalSince1970)
            let from = (Int(r.query("find[date][$gte]") ?? "") ?? 0) / 1000
            let until = r.query("find[date][$lt]").flatMap { Int($0) }.map { $0 / 1000 }
            let status = until == nil ? liveStatus.withLock { $0 } : pageStatus.withLock { $0 }
            if until == nil { answered.withLock { $0 = status == 200 } }
            let page = asked.withLock { $0.count { $0.pageUntil != nil } }
            if until != nil, failing.withLock({ $0.remove(page) != nil }) {
                return FakeNightscoutHTTP.json("", status: 503)
            }
            guard status == 200 else { return FakeNightscoutHTTP.json("", status: status) }
            let newest = ((until ?? now + 1) - 1) / step * step
            let oldest = max(from, first)
            let have = newest < oldest ? 0 : (newest - oldest) / step + 1
            let count = min(have, Int(r.query("count") ?? "") ?? 10)
            let lows = low.withLock { $0 }
            let hole = hole.withLock { $0 }
            let docs = (0..<count).map { i -> String in
                if until != nil, !full, i != 0, i != count - 1 { return #"{"type":"cal"}"# }
                let t = newest - i * step
                let isLow = t >= start && lows?.contains((t - start) / 60) == true
                let mgdl = isLow ? 52 : Self.mgdl(r.url.host())
                let sgv = hole.flatMap { $0.times.contains(t) ? $0.sgv : nil } ?? "\(mgdl)"
                return #"{"type":"sgv","sgv":\#(sgv),"date":\#(t * 1000)}"#
            }
            return FakeNightscoutHTTP.json("[\(docs.joined(separator: ","))]")
        }
    }

    /// The source's waits, the one for the next reading beside its pages' (the pause before one, a slow answer): whichever is
    /// over first moves the clock on by itself, up to where `later` lets it, once the source does nothing but wait.
    final class Time: Sendable {
        private struct Wait: Sendable {
            var due: Date
            var page: Bool
        }

        private struct State: Sendable {
            var end = Date(timeIntervalSince1970: TimeInterval(start))
            var waiting: [UUID: Wait] = [:]

            func first(page: Bool) -> (id: UUID, due: Date)? {
                waiting.first { $0.value.page == page }.map { ($0.key, $0.value.due) }
            }
        }

        let clock: FakeClock
        /// Whether the source reads pages in the wait it is in: with none of their waits under way, it is at work.
        private let paging: @Sendable () async -> Bool
        private let state = Mutex(State())

        init(_ clock: FakeClock, paging: @escaping @Sendable () async -> Bool) {
            self.clock = clock
            self.paging = paging
        }

        func wait(_ s: Double, page: Bool) async throws {
            let id = UUID()
            let due = clock.now.addingTimeInterval(s)
            state.withLock { $0.waiting[id] = Wait(due: due, page: page) }
            defer { state.withLock { $0.waiting[id] = nil } }
            while true {
                if let first = await first(), first.id == id, state.withLock({ $0.end >= due }) { break }
                try await Task.sleep(for: .milliseconds(1))
            }
            try Task.checkCancellation()
            clock.advance(by: max(0, due.timeIntervalSince(clock.now)))
        }

        /// The wait that is over first, nil while the source is at work.
        private func first() async -> (id: UUID, due: Date)? {
            guard let before = state.withLock({ $0.first(page: false)?.id }) else { return nil }
            // asked once the wait for the next reading began: its pages began before it
            let paging = await paging()
            return state.withLock { s in
                guard let reading = s.first(page: false), reading.id == before else { return nil }
                guard let page = s.first(page: true) else { return paging ? nil : reading }
                return page.due < reading.due ? page : reading
            }
        }

        /// `seconds` go by: the source does all it has to do in them, and waits for something later.
        func later(_ seconds: Int) async throws {
            let end = state.withLock { s in
                s.end += TimeInterval(seconds)
                return s.end
            }
            let deadline = ContinuousClock.now + .seconds(60)
            while await first().map({ $0.due <= end }) ?? true {
                try #require(ContinuousClock.now < deadline, "the source never came to rest")
                try await Task.sleep(for: .milliseconds(1))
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

        init(pages: Int, step: Int = 60, full: Bool = false) {
            let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(start)), steady: true)
            let first = start - 86_400 - (pages * 1000 - 1) * step
            let server = Server(clock: clock, first: first, step: step, full: full)
            let made = Mutex<NightscoutSource?>(nil)
            let time = Time(clock) {
                guard server.answered.withLock({ $0 }), let source = made.withLock({ $0 }) else { return false }
                var now = await source.snapshots().makeAsyncIterator()
                return await now.next()?.bringingBackTo != nil
            }
            self.server = server
            self.time = time
            dir = FileManager.default.temporaryDirectory.appending(path: "ns-back-\(UUID().uuidString)")
            let http = FakeNightscoutHTTP { server.answer($0) }
            http.hold { r in
                server.ask(r)
                let seconds = server.seconds(r)
                if seconds > 0 { try? await time.wait(seconds, page: true) }
            }
            source = NightscoutSource(
                http: http, kept: dir, clock: clock,
                sleep: { try await time.wait($0, page: false) }, pause: { try await time.wait($0, page: true) })
            made.withLock { $0 = source }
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
            let list = Array(server.asked.withLock { $0.filter { $0.pageUntil != nil } }.dropFirst(n))
            #expect(zip(list, list.dropFirst()).allSatisfy { $0.pageUntil! - $0.count * server.step == $1.pageUntil! })
        }

        /// Back to the site's first reading; with every document of it glucose (`full`), none is missing on the way.
        func expectAllCame() async {
            let all = await source.readings(since: .distantPast).map { Int($0.t.timeIntervalSince1970) }
            #expect(all.first == server.first)
            if server.full { #expect(zip(all, all.dropFirst()).allSatisfy { $1 - $0 <= server.step }) }
        }

        /// The disk takes no more of the site's history, or takes it again.
        func disk(refuses: Bool) throws {
            let folder = KeptHistory.folder(KeptHistory.id(.nightscout, NightscoutReadBackTests.site), in: dir)
            for path in [folder.path, folder.appending(path: ReadingsFileStore.monthsFolder).path]
            where FileManager.default.fileExists(atPath: path) {
                try FileManager.default.setAttributes([.posixPermissions: refuses ? 0o555 : 0o755], ofItemAtPath: path)
            }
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

    /// A page that takes longer than the wait for the next reading (a small server, a bad Wi-Fi): the live reads go on at the
    /// same times and a low is there as soon, and the read-back still gets to the site's first reading.
    @Test(arguments: [100.0, 3600.0])
    func aPageSlowerThanTheWaitHoldsUpNoLiveRead(pageSeconds: Double) async throws {
        let alone = World(pages: 0)
        await alone.read(Self.site)
        try await alone.later(3600)
        let world = World(pages: 2, full: true)
        world.server.low.withLock { $0 = 13...600 }
        world.server.pageSeconds.withLock { $0 = pageSeconds }
        await world.read(Self.site)
        try await world.later(5)
        let from = try #require(try world.fill()?.wholeTo)
        try await world.later(16 * 60 - 5)
        let middle = try await world.snapshot()
        #expect(middle.readings.last?.mgdl == 52, "a low of minute 13 isn't here at minute 16")
        #expect(middle.fill != .retrying, "a page cut short isn't a failure")
        try await world.later(44 * 60)
        #expect(world.live == alone.live)
        let hour = try #require(try world.fill())
        #expect(hour.failures == 0)
        #expect(hour.whole || hour.wholeTo < from, "the app ending now would lose the whole hour's pages")
        for _ in 0..<20 where try world.fill()?.whole != true { try await world.later(4 * 3600) }
        #expect(try world.fill()?.whole == true)
        await world.expectAllCame()
        await alone.close()
        await world.close()
    }

    /// Old Dexcom histories hold a sensor's error codes in a row, some sites documents without a number. A slow site is read
    /// in small pages, and one that holds nothing else is neither the site's end nor a failure.
    @Test(arguments: ["10", "null"]) func aSmallPageWithoutGlucoseLeadsFurtherBack(sgv: String) async throws {
        let world = World(pages: 1, full: true)
        let first = world.server.first
        world.server.hole.withLock { $0 = (first + 300 * 60...first + 400 * 60, sgv) }
        world.server.pageSeconds.withLock { $0 = 3600 }
        await world.read(Self.site)
        try await world.later(5)
        for _ in 0..<20 where try world.fill()?.whole != true { try await world.later(4 * 3600) }
        #expect(try world.fill()?.whole == true)
        #expect(try world.fill()?.failures == 0)
        let all = await world.source.readings(since: .distantPast).map { Int($0.t.timeIntervalSince1970) }
        #expect(all.first == first, "what is before the hole never came")
        #expect(zip(all, all.dropFirst()).filter { $1 - $0 > 60 }.map { ($1 - $0) / 60 } == [102])
        await world.close()
    }

    /// Three pages fail, each once and with many that came in between: it goes on an hour after each, as after the first.
    @Test func aFailureIsForgottenOnceItGotFurther() async throws {
        let world = World(pages: 200)
        world.server.failing.withLock { $0 = [40, 90, 150] }
        await world.read(Self.site)
        try await world.later(4 * 3600)
        #expect(world.server.failing.withLock { $0.isEmpty })
        #expect(try world.fill()?.whole == true)
        await world.expectAllCame()
        await world.close()
    }

    /// The disk is full for a while, in the middle and again at the last page: what it refused is asked for again.
    @Test func whatTheDiskRefusedIsAskedForAgain() async throws {
        let world = World(pages: 60, step: 300, full: true)
        await world.read(Self.site)
        try await world.later(45)
        try world.disk(refuses: true)
        try await world.later(60)
        try world.disk(refuses: false)
        #expect(try await world.snapshot().fill == .retrying)
        try await world.later(3600)
        try world.disk(refuses: true)
        try await world.later(60)
        try world.disk(refuses: false)
        #expect(try await world.snapshot().fill == .retrying)
        try await world.later(5 * 3600)
        #expect(try world.fill()?.whole == true)
        await world.expectAllCame()
        await world.close()
    }

    /// *Stop* while a page is on its way, and the site answers nothing after it: heard at once all the same.
    @Test func aStopDuringASlowPageEndsItAtOnce() async throws {
        let world = World(pages: 30)
        await world.read(Self.site)
        try await world.later(20)
        let place = world.back.count
        world.server.pageSeconds.withLock { $0 = 3600 }
        world.server.liveStatus.withLock { $0 = 500 }
        try await world.later(5)
        #expect(world.back.count == place + 1)
        await world.source.stopBringingBack()
        let after = try await world.snapshot()
        #expect(after.fill == .stopped && after.bringingBackTo == nil)
        #expect(try world.fill()?.off == true)
        world.server.pageSeconds.withLock { $0 = 0 }
        world.server.liveStatus.withLock { $0 = 200 }
        try await world.later(3600)
        #expect(world.back.count == place + 1)
        await world.source.bringBack()
        try await world.later(900)
        await world.expectAllCame()
        #expect(try world.fill()?.whole == true)
        await world.close()
    }

    /// Too many requests, said to a live read: old history waits an hour, as when it is said to a page.
    @Test func tooManyRequestsHoldTheReadBackForAnHour() async throws {
        let world = World(pages: 400)
        await world.read(Self.site)
        try await world.later(120)
        world.server.liveStatus.withLock { $0 = 429 }
        try await world.later(60)
        world.server.liveStatus.withLock { $0 = 200 }
        let held = world.back.count
        try await world.later(50 * 60)
        #expect(world.back.count == held)
        #expect(try await world.snapshot().fill == .retrying)
        try await world.later(3600)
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
        world.server.liveStatus.withLock { $0 = 500 }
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

    /// Try Again (a treatment written, the network back) in the middle, a page on its way for long too: the live read comes at
    /// once, the read-back goes on.
    @Test(arguments: [0.0, 3600.0])
    func tryAgainInTheMiddleReadsLiveAndGoesOn(pageSeconds: Double) async throws {
        let world = World(pages: 200)
        await world.read(Self.site)
        try await world.later(120)
        world.server.pageSeconds.withLock { $0 = pageSeconds }
        try await world.later(5)
        let live = world.live.count
        await world.source.retry()
        let deadline = ContinuousClock.now + .seconds(15)
        while world.live.count == live && ContinuousClock.now < deadline {
            try await Task.sleep(for: .milliseconds(5))
        }
        #expect(world.live.count == live + 1)
        world.server.pageSeconds.withLock { $0 = 0 }
        try await world.later(900)
        await world.expectAllCame()
        #expect(try world.fill()?.whole == true)
        await world.close()
    }

    /// Another person's site, chosen while a page of the first one's is on its way: neither history gets one of the other's.
    @Test func anotherSiteInTheMiddleGetsNothingOfTheEarlierOne() async throws {
        let world = World(pages: 90, full: true)
        await world.read(Self.site)
        try await world.later(60)
        world.server.pageSeconds.withLock { $0 = 3600 }
        try await world.later(2)
        world.server.pageSeconds.withLock { $0 = 0 }
        world.server.asked.withLock { $0 = [] }
        await world.read(Self.other)
        try await world.later(600)
        #expect(world.server.asked.withLock { $0.allSatisfy { $0.host == "other.example.org" } })
        await world.expectAllCame()
        #expect(await world.source.readings(since: .distantPast).allSatisfy { $0.mgdl == 91 })
        #expect(try world.fill(Self.other)?.whole == true)
        // the earlier one, chosen again: on from where its pages were stored
        world.server.asked.withLock { $0 = [] }
        await world.read(Self.site)
        try await world.later(3600)
        #expect(world.back.count > 0 && world.back.count < 90)
        await world.expectAllCame()
        #expect(await world.source.readings(since: .distantPast).allSatisfy { $0.mgdl == 120 })
        #expect(try world.fill()?.whole == true)
        await world.close()
    }
}
