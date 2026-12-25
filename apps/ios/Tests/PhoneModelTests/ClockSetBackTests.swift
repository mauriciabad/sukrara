// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import Testing

@testable import PhoneModel

/// This iPhone's clock set back, by hand or by the network: the reading that came last is the newest, whatever its time.
struct ClockSetBackTests {
    private func inRange(_ world: LiveWorld, minutes: Int) async {
        for _ in 0..<minutes {
            await world.reading(120)
            await world.pass(minutes: 1)
        }
    }

    @Test(arguments: [2.0, 4, 30, 60, 1440]) func aLowRingsAtOnce(minutesBack: Double) async {
        let world = LiveWorld()
        await world.start()
        await inRange(world, minutes: 50)
        world.clock.set(forward: -minutesBack * 60)
        await world.reading(62)
        #expect(world.notifier.rang == ["low"])
        #expect(world.seen.values.last == 62)
    }

    /// iOS told of the change before the next reading: what shows then is old, never the values that are ahead.
    @Test func whatIsAheadLeavesTheCard() async {
        let world = LiveWorld()
        await world.start()
        await inRange(world, minutes: 50)
        world.clock.set(forward: -30 * 60)
        world.logic.cameToFront()
        await world.logic.settled()
        #expect(world.seen.values.isEmpty)
        #expect(world.notifier.rang.isEmpty)
        await world.reading(62)
        #expect(world.seen.values == [62])
    }

    @Test(arguments: [false, true]) func alsoWithTheAppEnded(before: Bool) async {
        let world = LiveWorld()
        await world.start()
        await inRange(world, minutes: 50)
        if before {
            world.clock.set(forward: -3600)
            await world.reading(121)
            world.endAndMakeAgain()
        } else {
            world.endAndMakeAgain()
            world.clock.set(forward: -3600)
        }
        await world.start()
        await world.pass(minutes: 1)
        await world.reading(62)
        #expect(world.notifier.rang == ["low"])
        #expect(world.seen.values.last == 62)
        // what the source is asked for begins at no time to come
        #expect(await world.desk.newest("me").map { $0 <= world.clock.now } == true)
    }

    /// An hour of readings, the clock an hour back for ten minutes, and right again: those of the hour are there again, and
    /// each time has one reading.
    @Test func putForwardAgainTheyAreBack() async {
        let world = LiveWorld()
        await world.start()
        await inRange(world, minutes: 60)
        world.clock.set(forward: -3600)
        for _ in 0..<10 {
            await world.reading(100)
            await world.pass(minutes: 1)
        }
        #expect(world.seen.values == Array(repeating: 100, count: 10))
        world.clock.set(forward: 3600)
        await inRange(world, minutes: 45)
        #expect(world.seen.values.filter { $0 == 120 }.count > 90)
        #expect(world.seen.values.count < 60 + 10 + 45 + 1)
        #expect(world.notifier.rang.isEmpty)
    }

    /// An online source says its own times: this iPhone's clock changes nothing of them.
    @Test func anotherSourceKeepsItsTimes() async {
        let world = LiveWorld()
        await world.start(SourceFacts(person: .yours, kind: .libreLinkUp))
        await inRange(world, minutes: 5)
        let real = world.clock.now
        world.clock.set(forward: -3600)
        await world.tell([.answered(world.clock.now), .readings([Reading(t: real, mgdl: 62)])])
        #expect(world.notifier.rang == ["low"])
        #expect(world.seen.values == [120, 120, 120, 120, 120, 62])
    }
}
