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
    /// The addresses that don't answer now.
    let silent: Silent
    private let dir: URL
    private let rounds: Rounds

    /// How many rounds have ended (the source sleeps after each).
    private final class Rounds: Sendable { let ended = Mutex(0) }

    final class Silent: Sendable {
        private let addresses = Mutex<Set<String>>([])
        func insert(_ site: String) { addresses.withLock { _ = $0.insert(site) } }
        func remove(_ site: String) { addresses.withLock { _ = $0.remove(site) } }
        func contains(_ site: String) -> Bool { addresses.withLock { $0.contains(site) } }
    }

    private init(clock: FakeClock, old: Site, new: Site, silent: Silent, dir: URL) {
        let rounds = Rounds()
        self.clock = clock
        self.old = old
        self.new = new
        self.silent = silent
        self.dir = dir
        self.rounds = rounds
        source = NightscoutSource(
            http: FakeNightscoutHTTP { r in
                let next = r.path.hasPrefix("/new/")
                if silent.contains(next ? Self.next : Self.first) { return nil }
                return next ? new.answer(r) : old.answer(r)
            }, kept: dir, clock: clock,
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
        let world = NightscoutWorld(clock: FakeClock(), old: old, new: new ?? old, silent: Silent(), dir: dir)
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
        let world = NightscoutWorld(clock: clock, old: old, new: new, silent: silent, dir: dir)
        try await world.round { await world.source.set(Self.config(site)) }
        return world
    }

    /// The same, and until now it was a version that remembered neither the documents of a site nor who deleted what (0.23.0).
    func updated(at site: String) async throws -> NightscoutWorld {
        await source.set(nil)
        let folder = KeptHistory.folder(KeptHistory.id(.nightscout, NightscoutSite.parse(site).root), in: dir)
        let file = folder.appending(path: "state.json")
        var state = try JSONDecoder().decode(NightscoutState.self, from: Data(contentsOf: file))
        state.documents = nil
        state.deletions = nil
        state.past = nil
        try JSONEncoder().encode(state).write(to: file)
        return try await reopened(at: site)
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

    /// This Mac's clock jumps by `seconds` (back with a negative number); the sites' own stay right.
    func jump(_ seconds: TimeInterval) {
        clock.set(forward: seconds)
        for site in old === new ? [old] : [old, new] {
            let right = site.clock.withLock { $0 }
            site.clock.withLock { $0 = { right() - seconds } }
        }
    }

    /// Each of `sites` gets a reading of now, a document of its own.
    func measure(_ sites: [Site]) {
        for site in sites {
            let reading: [String: Any] = [
                "_id": site.objectId(), "type": "sgv", "sgv": 120, "date": now * 1000, "device": "xDrip-DexcomG7",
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

    /// Logs `units` of rapid insulin on this Mac, a minute later.
    @discardableResult func dose(_ units: Double) async throws -> Treatment {
        clock.advance(by: 60)
        return try await log(Treatment(k: .rapid, a: units, t: now, u: now * 1000, o: .mac))
    }

    /// Changes `entry` on this Mac, now; a deletion too (`del`).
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

    func here() async -> [Treatment] { await snapshot()?.treatments ?? [] }

    /// The units (or grams) of every entry this Mac shows, the smallest first.
    func amounts() async -> [Double] { await here().map(\.a).sorted() }

    func snapshot() async -> NightscoutSnapshot? {
        var snapshots = await source.snapshots().makeAsyncIterator()
        return await snapshots.next()
    }
}

extension NightscoutSourceTests.Site {
    /// Someone corrects the entry on the site, in its own editor, by this Mac's `id` or the document's own: the document stays,
    /// with other fields.
    func correct(_ id: String, _ fields: [String: Any]) {
        treatments = treatments.map { d in
            d["identifier"] as? String == id || d["_id"] as? String == id ? d.merging(fields) { $1 } : d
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

    /// The insulin of every document, the smallest first.
    func units() -> [Double] { treatments.compactMap { ($0["insulin"] as? NSNumber)?.doubleValue }.sorted() }

    /// Another app's insulin on the site, given and sent at `t`; its document's id.
    @discardableResult func add(_ units: Double, at t: Int64) -> String {
        let id = objectId(at: TimeInterval(t))
        treatments += [
            [
                "_id": id, "eventType": "Correction Bolus", "insulin": units, "enteredBy": "AndroidAPS",
                "created_at": NightscoutTime.iso(TimeInterval(t)),
            ]
        ]
        return id
    }

    /// When each document of this Mac's entry `id` says it was (`created_at`).
    func times(_ id: String) -> [String] {
        treatments.filter { $0["identifier"] as? String == id }.compactMap { $0["created_at"] as? String }
    }

    /// Its database becomes a copy of `site`'s as it is now: every document with its own id.
    func copy(_ site: NightscoutSourceTests.Site) {
        entries = site.entries
        treatments = site.treatments
    }
}
