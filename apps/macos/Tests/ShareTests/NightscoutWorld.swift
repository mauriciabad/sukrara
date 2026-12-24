// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Synchronization
import Testing

/// This Mac, its person's Nightscout site (`old`, at `first`), and what answers at the site's `next` address: the same site,
/// or another one. Time goes on as a test says; each step waits for the end of its round with the site.
struct NightscoutWorld: Sendable {
    typealias Site = NightscoutSourceTests.Site
    static let first = NightscoutSourceTests.site
    static let next = first + "/new"

    let clock: FakeClock
    let old: Site
    let new: Site
    let source: NightscoutSource
    private let dir: URL
    private let rounds: Rounds

    /// How many rounds have ended (the source sleeps after each).
    private final class Rounds: Sendable { let ended = Mutex(0) }

    private init(clock: FakeClock, old: Site, new: Site, dir: URL) {
        let rounds = Rounds()
        self.clock = clock
        self.old = old
        self.new = new
        self.dir = dir
        self.rounds = rounds
        source = NightscoutSource(
            http: FakeNightscoutHTTP { $0.path.hasPrefix("/new/") ? new.answer($0) : old.answer($0) }, kept: dir,
            clock: clock,
            sleep: { _ in
                rounds.ended.withLock { $0 += 1 }
                try await Task.sleep(for: .seconds(3600))
            }, pause: { _ in })
    }

    /// `test` over a Mac that has read its site once. `new`: what the next address has (nil = the same site).
    static func run(new: Site? = nil, _ test: (NightscoutWorld) async throws -> Void) async throws {
        let old = Site()
        let dir = FileManager.default.temporaryDirectory.appending(path: "ns-world-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: dir) }
        let world = NightscoutWorld(clock: FakeClock(), old: old, new: new ?? old, dir: dir)
        for site in [old, world.new] {
            site.clock.withLock { $0 = { world.clock.now.timeIntervalSince1970 } }
        }
        world.measure([old])
        try await world.round { await world.source.set(Self.config(first)) }
        try await test(world)
        await world.source.set(nil)
    }

    private static func config(_ site: String) -> NightscoutConfig {
        NightscoutConfig(site: site, secret: NightscoutSourceTests.token)
    }

    /// Sukrara closed and opened again over the same files, reading `site`.
    func reopened(at site: String) async throws -> NightscoutWorld {
        await source.set(nil)
        let world = NightscoutWorld(clock: clock, old: old, new: new, dir: dir)
        try await world.round { await world.source.set(Self.config(site)) }
        return world
    }

    // MARK: - time

    /// Now, epoch s.
    var now: Int64 { Int64(clock.now.timeIntervalSince1970) }

    /// `act`, then the end of the round it starts.
    func round(_ act: () async throws -> Void) async throws {
        let before = rounds.ended.withLock { $0 }
        try await act()
        let deadline = ContinuousClock.now + .seconds(15)
        while rounds.ended.withLock({ $0 }) == before {
            try #require(ContinuousClock.now < deadline, "no round ended")
            try await Task.sleep(for: .milliseconds(5))
        }
    }

    /// `seconds` later `sites` (nil = the first address's) have a new reading, and this Mac asks the site it reads.
    func later(_ seconds: TimeInterval = 300, on sites: [Site]? = nil) async throws {
        clock.advance(by: seconds)
        measure(sites ?? [old])
        try await round { await source.retry() }
    }

    /// Each of `sites` gets a reading of now, a document of its own.
    func measure(_ sites: [Site]) {
        for site in sites {
            let reading: [String: Any] = [
                "_id": UUID().uuidString, "type": "sgv", "sgv": 120, "date": now * 1000, "device": "xDrip-DexcomG7",
            ]
            site.entries = [reading] + site.entries
        }
    }

    // MARK: - what the person does

    /// Logs an entry on this Mac, now, or a newer version of it; it goes up at once.
    @discardableResult func log(_ entry: Treatment) async throws -> Treatment {
        try await round { #expect(await source.write(entry)) }
        return entry
    }

    /// Logs `units` of rapid insulin on this Mac, now.
    func dose(_ units: Double) async throws -> Treatment {
        try await log(Treatment(k: .rapid, a: units, t: now, u: now * 1000, o: .mac))
    }

    /// Changes `entry` on this Mac, now.
    func change(_ entry: Treatment, _ change: (inout Treatment) -> Void) async throws {
        var e = entry
        change(&e)
        e.u = now * 1000
        try await log(e)
    }

    /// Types another address and answers *Same Person*, or *Someone Else*.
    func move(to: String = NightscoutWorld.next, from: String = NightscoutWorld.first, same: Bool = true) async throws {
        try await round {
            if same { await source.move(from: from, to: to) }
            await source.set(Self.config(to))
        }
    }

    // MARK: - what they see

    /// The entry `id` as this Mac shows it (nil = it doesn't).
    func here(_ id: String) async -> Treatment? { await here().first { $0.id == id } }

    func here() async -> [Treatment] {
        var snapshots = await source.snapshots().makeAsyncIterator()
        return await snapshots.next()?.treatments ?? []
    }
}

extension NightscoutSourceTests.Site {
    /// Someone corrects this Mac's entry `id` on the site, in its own editor: the document stays, with other fields.
    func correct(_ id: String, _ fields: [String: Any]) {
        treatments = treatments.map { d in
            d["identifier"] as? String == id ? d.merging(fields) { $1 } : d
        }
    }

    /// Someone deletes the entry on the site, by this Mac's `id` or the document's own: nothing of it is left there.
    func delete(_ id: String) {
        treatments = treatments.filter { $0["identifier"] as? String != id && $0["_id"] as? String != id }
    }

    /// The insulin of each document this Mac's entry `id` has on the site.
    func units(_ id: String) -> [Double] {
        treatments.filter { $0["identifier"] as? String == id }.compactMap { ($0["insulin"] as? NSNumber)?.doubleValue }
    }

    /// Another app's insulin on the site.
    func add(_ id: String, _ units: Double, at t: Int64) {
        treatments += [
            [
                "_id": id, "eventType": "Correction Bolus", "insulin": units, "enteredBy": "AndroidAPS",
                "created_at": NightscoutTime.iso(TimeInterval(t)),
            ]
        ]
    }

    /// A copy of its database as it is now: every document with its own id.
    func copy() -> NightscoutSourceTests.Site {
        let site = NightscoutSourceTests.Site()
        site.entries = entries
        site.treatments = treatments
        return site
    }
}
