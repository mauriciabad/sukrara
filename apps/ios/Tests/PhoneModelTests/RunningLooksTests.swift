// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

@testable import PhoneModel

/// An account, a site or another phone can't wake Sukrara: how often iOS lets it look, and what is said when it doesn't.
@Suite struct RunningLooksTests {
    private let noon = Date(timeIntervalSince1970: 1_800_000_000)
    private func at(_ minutes: Double) -> Date { noon.addingTimeInterval(minutes * 60) }

    // MARK: How often

    @Test func itCountsWhatIOSDidAndTheLongestSleep() {
        var looks = Looks()
        #expect(looks.day(until: noon) == Looks.Day())
        looks.opened(at: at(0))
        looks.left(at: at(10))
        looks.looked(at: at(40))
        looks.left(at: at(40.5))
        looks.looked(at: at(170))
        looks.opened(at: at(200))
        // the person's own aren't iOS's; the app that is open isn't asleep
        #expect(looks.day(until: at(230)) == Looks.Day(times: 2, longest: (170 - 40.5) * 60))
        // a day later only what is of that day
        #expect(looks.day(until: at(1440 + 100)).times == 1)
        #expect(looks.day(until: at(3 * 1440)) == Looks.Day())
    }

    @Test func aClockThatWasSetBackLeavesNothingOfTheFuture() {
        var looks = Looks()
        looks.looked(at: at(600))
        looks.looked(at: at(10))
        #expect(looks.day(until: at(11)) == Looks.Day(times: 1, longest: nil))
        for minute in 0..<900 { looks.looked(at: at(20 + Double(minute))) }
        #expect(looks.list.count == 500)
    }

    // MARK: What is said

    private final class Nowhere: Outside { func show(_ facts: OutsideFacts) {} }

    /// Somebody follows Ana through an account; `ios` holds what waits there.
    private func following(_ source: SourceFacts = SourceFacts(person: .theirs, kind: .libreLinkUp)) async -> (
        world: LiveWorld, ios: MadeUpIOS, part: RunningPart
    ) {
        let world = LiveWorld(outside: Nowhere())
        let ios = MadeUpIOS(world.clock)
        world.logic.parts.running.system = ios
        await world.start(source, "ana")
        await world.tell(.name("Ana"))
        return (world, ios, world.logic.parts.running)
    }

    private func pass(_ minutes: Double, _ world: LiveWorld, _ ios: MadeUpIOS) {
        world.clock.advance(by: minutes * 60)
        ios.pass()
    }

    /// Nothing unless it was asked for: a new notice is never somebody's new noise.
    @Test func offItSaysNothing() async {
        let (world, ios, part) = await following()
        await world.reading(55)
        await part.settled()
        pass(24 * 60, world, ios)
        #expect(ios.delivered.isEmpty && ios.toCome.isEmpty)
    }

    @Test func aSilentNoticeOnceItHasntLookedForSoLong() async throws {
        let (world, ios, part) = await following()
        #expect(await part.say(.h2))
        await world.reading(155)
        await part.settled()
        pass(100, world, ios)
        // it looks: counted anew
        await world.reading(155)
        await part.settled()
        pass(119, world, ios)
        #expect(ios.delivered.isEmpty)
        pass(2, world, ios)
        let note = try #require(ios.delivered[LookNotice.id])
        #expect(note.title == "Sukrara hasn't looked for 2 h")
        #expect(note.body.contains("Ana's last glucose is from"))
        // no alert, and no value: nobody knows how the glucose is
        #expect(note.sound == nil && note.interruptionLevel == .passive && ios.sounded.isEmpty)
        #expect(!(note.title + note.body).contains("155"))
        // the next look takes it away
        await world.reading(150)
        await part.settled()
        #expect(ios.delivered.isEmpty && ios.toCome.keys.contains(LookNotice.id))
        // and so does turning it off, what waits too
        #expect(await part.say(.off))
        await part.settled()
        #expect(ios.toCome.isEmpty)
    }

    /// A sensor wakes Sukrara by itself, and its No Readings rings; without a source there is nothing to look at.
    @Test func itIsNotForASensorNorForNobody() async {
        let (world, ios, part) = await following()
        _ = await part.say(.h1)
        await part.settled()
        #expect(ios.toCome.keys.contains(LookNotice.id))
        await world.tell([.source(SourceFacts()), .history(nil)])
        await part.settled()
        #expect(ios.toCome.isEmpty)
        let own = await following(SourceFacts(person: .yours, kind: .sensor, pairing: .paired))
        _ = await own.part.say(.h1)
        await own.world.reading(155)
        await own.part.settled()
        #expect(own.ios.toCome.isEmpty)
    }

    /// Both outlast the app, and a wake of iOS counts.
    @Test func itIsKept() async {
        let (world, _, part) = await following()
        _ = await part.say(.h4)
        await world.logic.wentAway()
        world.clock.advance(by: 3600)
        await world.logic.wake(atMost: 0)
        await world.logic.wentAway()
        world.endAndMakeAgain()
        await world.start(SourceFacts(person: .theirs, kind: .libreLinkUp), "ana", opens: false)
        let door = world.logic.doors.running
        #expect(door.sayUnlooked == .h4)
        #expect(door.looks.day(until: world.clock.now) == Looks.Day(times: 1, longest: 3600))
    }
}
