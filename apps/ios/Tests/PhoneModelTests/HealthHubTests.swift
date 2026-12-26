// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import PhoneModel

/// The hub gives Apple Health one's own glucose and log, and nobody else's (#402).
struct HealthHubTests {
    private let world = LiveWorld()
    private let health = HandHealth()

    private func begin(_ source: SourceFacts = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)) async {
        world.logic.parts.health.store = health
        await world.start(source)
        let answer = await world.logic.doors.health.set(on: true)
        #expect((try? answer.get()) != nil)
        await settled()
    }

    private func settled() async {
        await world.logic.settled()
        await world.logic.parts.health.writer?.settled()
    }

    @Test func oneOwnReadingsAndLog() async {
        await begin()
        await world.reading(120)
        _ = await world.logic.log([world.entry(.carbs, 15), world.entry(.rapid, 2)])
        await settled()
        #expect(health.glucose == [120])
        #expect(health.held.count == 3)
        #expect(world.logic.doors.health.facts?.state == .written(world.clock.now))
        // iOS ended the app: it goes on, and still knows what is there
        world.endAndMakeAgain()
        world.logic.parts.health.store = health
        world.clock.advance(by: 60)
        await world.start()
        await world.reading(118)
        await settled()
        #expect(health.glucose == [120, 118])
        #expect(health.saved.count == 4)
    }

    @Test(arguments: [
        SourceFacts(person: .theirs, kind: .nightscout), SourceFacts(person: .theirs, kind: .libreLinkUp),
        SourceFacts(person: .theirs, kind: .sukrara), SourceFacts(person: .yours, kind: .sukrara),
    ]) func nothingOfAnybodyElseNorFromAnotherPhone(_ source: SourceFacts) async {
        await begin()
        await world.reading(120)
        // Health is written beside the readings
        await settled()
        await world.tell([.source(source), .history("them")])
        // a linked Sukrara's readings wait until it has said how it stands with them
        if source.isLinked { await world.tell([.link(LinkFacts(state: .following)), .wearer(.empty)]) }
        world.clock.advance(by: 300)
        await world.reading(60)
        #expect(world.seen.values.last == 60)
        await world.tell(.treatments(LogFacts(entries: [world.entry(.carbs, 40)])))
        await settled()
        #expect(health.glucose == [120])
        #expect(health.held.count == 1)
        #expect(world.logic.doors.health.facts?.isOn == true)
    }

    @Test func offNothingGoesAndNobodyIsAsked() async {
        world.logic.parts.health.store = health
        await world.start()
        await world.reading(120)
        await settled()
        #expect(health.saved.isEmpty)
        #expect(world.logic.doors.health.facts == HealthFacts())
    }
}
