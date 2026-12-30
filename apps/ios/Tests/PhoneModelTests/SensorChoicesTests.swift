// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// How long a sensor lasts and when it started, where its source doesn't say it (contracts/sources/sensor-life.json: the rule
/// itself is tested there, on the Mac).
struct SensorChoicesTests {
    private let day: TimeInterval = 86_400

    private func world(_ kind: PhoneModel.SourceKind, _ whose: Whose = .yours) async -> LiveWorld {
        let world = LiveWorld()
        await world.start(SourceFacts(person: whose, kind: kind), "account")
        return world
    }

    /// What LibreLinkUp says: a start, and 15 days taken for the length.
    private func said(_ world: LiveWorld, daysAgo: Double, _ lasts: Double = 15) -> SensorInfo {
        let start = (world.clock.now.timeIntervalSince1970 - daysAgo * day).rounded(.down)
        return SensorInfo(start: start, end: start + lasts * day, warmupEnd: start + 3600, renew: .libreApp)
    }

    @Test(arguments: [Whose.yours, .theirs]) func itsLengthIsTaken(whose: Whose) async {
        let world = await world(.libreLinkUp, whose)
        let sensor = said(world, daysAgo: 3)
        await world.tell(.sensor(sensor))
        #expect(world.seen.sensorEnd == sensor.end)
        #expect(await world.logic.parts.settings.set { $0.set(wear: 14 * 1440, for: .libreLinkUp) }.isDone)
        #expect(world.seen.sensorEnd == sensor.start + 14 * day)
        // the source says the same one again, and the next
        await world.tell(.sensor(sensor))
        #expect(world.seen.sensorEnd == sensor.start + 14 * day)
        world.clock.advance(by: day)
        await world.tell(.sensor(said(world, daysAgo: 0)))
        #expect(world.seen.sensorEnd == (world.clock.now.timeIntervalSince1970).rounded(.down) + 14 * day)
    }

    /// Before the source has said anything again, and with a choice that changes then.
    @Test func itStaysAfterARestart() async {
        let world = await world(.libreLinkUp)
        let sensor = said(world, daysAgo: 3)
        await world.tell(.sensor(sensor))
        #expect(await world.logic.parts.settings.set { $0.set(wear: 14 * 1440, for: .libreLinkUp) }.isDone)
        await world.logic.parts.settings.wentAway()
        await world.logic.settled()
        world.endAndMakeAgain()
        await world.start(SourceFacts(person: .yours, kind: .libreLinkUp), "account")
        #expect(world.seen.sensorEnd == sensor.start + 14 * day)
        #expect(await world.logic.parts.settings.set { $0.set(wear: 15 * 1440, for: .libreLinkUp) }.isDone)
        #expect(world.seen.sensorEnd == sensor.end)
    }

    /// Nobody chose anything: as the source says it, also one that says another length.
    @Test(arguments: PhoneModel.SourceKind.allCases) func untouchedItIsTheSources(kind: PhoneModel.SourceKind) async {
        let world = await world(kind)
        let sensor = said(world, daysAgo: 3, 10)
        await world.tell(.sensor(sensor))
        #expect(world.seen.sensorEnd == sensor.end)
    }

    /// Dexcom Share says nothing of the sensor: its start is set by hand, taken away again, and goes with the account.
    @Test func aStartSetByHand() async {
        let world = await world(.dexcomShare)
        let start = Date(timeIntervalSince1970: (world.clock.now.timeIntervalSince1970 - 2 * day).rounded(.down))
        let settings = { world.logic.parts.settings }
        #expect(world.seen.sensorEnd == nil)
        #expect(await settings().set { $0.set(wear: 10 * 1440, for: .dexcomShare) }.isDone)
        #expect(world.seen.sensorEnd == nil)
        #expect(await settings().set { $0.set(start: start) }.isDone)
        #expect(world.seen.sensorEnd == start.timeIntervalSince1970 + 10 * day)
        #expect(await settings().set { $0.set(start: nil) }.isDone)
        #expect(world.seen.sensorEnd == nil)
        #expect(await settings().set { $0.set(start: start) }.isDone)
        await world.tell([.source(SourceFacts(person: .yours, kind: .dexcomShare)), .history("another")])
        await world.tell(.sensor(nil))
        #expect(world.seen.sensorEnd == nil)
        #expect(settings().sensor.manualStart == nil)
    }

    /// Each length and the start are kept where the settings schema says.
    @Test func itsPlacesInTheSchema() throws {
        let data = try Data(contentsOf: Contracts.url("settings/settings.json"))
        let root = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        let places = try #require(root["settings"] as? [[String: Any]]).compactMap { $0["iphone"] as? [String: String] }
            .filter { $0["store"] == "sensorLife" }
        var choices = SensorChoices()
        choices.set(start: Date(timeIntervalSince1970: 1_800_000_000))
        for kind in PhoneModel.SourceKind.allCases { choices.set(wear: 14 * 1440, for: kind) }
        let kept = try #require(
            try JSONSerialization.jsonObject(with: JSONEncoder().encode(choices)) as? [String: Any])
        #expect(Set(places.compactMap { $0["key"] }) == Set(kept.keys))
    }

    /// Of somebody else's sensor only the length can be said.
    @Test func whoCanSayTheStart() {
        func takes(_ kind: PhoneModel.SourceKind, _ whose: Whose) -> Bool {
            SensorChoices.takesStart(SourceFacts(person: whose, kind: kind))
        }
        #expect(takes(.nightscout, .yours) && takes(.dexcomShare, .yours) && takes(.careLink, .yours))
        #expect(!takes(.nightscout, .theirs) && !takes(.dexcomShare, .theirs))
        #expect(!takes(.libreLinkUp, .yours) && !takes(.sensor, .yours) && !takes(.sukrara, .yours))
    }

    /// A length that is too short, or a wrong start, silences nothing: readings that go on ring as before, and when they stop
    /// long before that end, No Readings rings.
    @Test func aWrongLengthHidesNoLow() async {
        let world = await world(.dexcomShare)
        let start = world.clock.now.addingTimeInterval(-9.9 * day)
        #expect(await world.logic.parts.settings.set { $0.set(start: start) }.isDone)
        #expect(await world.logic.parts.settings.set { $0.set(wear: 10 * 1440, for: .dexcomShare) }.isDone)
        await world.reading(118)
        world.clock.advance(by: 0.2 * day)
        await world.reading(110)
        world.clock.advance(by: 300)
        await world.reading(65)
        #expect(world.notifier.rang == ["low"])
    }

    @Test func readingsThatStopBeforeTheEndRing() async {
        let world = await world(.dexcomShare)
        #expect(
            await world.logic.parts.settings.set { $0.set(start: world.clock.now.addingTimeInterval(-3 * day)) }.isDone)
        await world.reading(118)
        for _ in 0..<5 {
            await world.pass(minutes: 5)
            await world.tell(.answered(world.clock.now))
        }
        #expect(world.notifier.rang == ["no_data"])
    }
}
