// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import PhoneModel

/// Home looks back at the years a source keeps by itself, and no rule hears of them.
struct HistoryOlderTests {
    @Test func aSitesYearsAreSeenWithoutBeingCopied() async throws {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .nightscout), "site")
        await world.reading(120)
        let now = world.clock.now
        let old = now.addingTimeInterval(-700 * 86_400)
        let years = InMemoryReadingsStore()
        try await years.merge(
            (0..<12).map { Reading(t: old.addingTimeInterval(Double($0) * 300), mgdl: 45) }
                // the same moment as one of the hub's: that one goes first
                + [Reading(t: now.addingTimeInterval(-30), mgdl: 300)])
        world.desk.keeps["site"] = years
        let before = world.seen.olderTold
        await world.tell(.olderStored)
        #expect(world.seen.olderTold == before + 1)
        #expect(await world.logic.oldestReading(of: "site") == old)
        let seen = await world.logic.readings(of: "site", from: old, to: old.addingTimeInterval(3600))
        #expect(seen.map(\.sgv) == Array(repeating: 45, count: 12))
        let today = await world.logic.readings(
            of: "site", from: now.addingTimeInterval(-3600), to: now.addingTimeInterval(1))
        #expect(today.map(\.sgv) == [120])
        // twelve lows of two years ago: nothing rings, now or later
        #expect(world.notifier.rang.isEmpty)
        // nor is somebody else's history asked for them
        #expect(await world.logic.readings(of: "other", from: old, to: now).isEmpty)
        // the report and a file have them too
        let own = try #require(await world.logic.ownHistory())
        #expect(try await own.readings.oldest() == old)
    }

    @Test func aStoreThatCantBeReadTakesNothingFromTheOther() async throws {
        let own = InMemoryReadingsStore()
        let t = Date(timeIntervalSince1970: 1_800_000_000)
        try await own.merge([Reading(t: t, mgdl: 100)])
        let both = WithOlder(own: own, older: Broken())
        #expect(try await both.load(since: .distantPast).map(\.mgdl) == [100])
        #expect(try await both.oldest() == t)
    }

    private struct Broken: ReadingsStoring {
        struct Gone: Error {}
        func load(since: Date) async throws -> [Reading] { throw Gone() }
        func merge(_ readings: [Reading]) async throws { throw Gone() }
        func correct(_ readings: [Reading]) async throws { throw Gone() }
        func remove(_ wrong: TakenAhead.Wrong) async throws { throw Gone() }
        func removeAll() async throws { throw Gone() }
        var issue: StoreIssue? { get async { nil } }
    }
}
