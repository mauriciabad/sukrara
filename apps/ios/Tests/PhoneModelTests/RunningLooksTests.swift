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
        looks.looked(from: at(40), to: at(40.3))
        looks.looked(from: at(170), to: at(170.3))
        looks.opened(at: at(200))
        // the person's own aren't iOS's; the app that is open isn't asleep
        #expect(looks.day(until: at(230)) == Looks.Day(times: 2, longest: (170 - 40.3) * 60))
        // a day later only what is of that day
        #expect(looks.day(until: at(1440 + 100)).times == 1)
        #expect(looks.day(until: at(3 * 1440)) == Looks.Day())
    }

    @Test func aClockThatWasSetBackLeavesNothingOfTheFuture() {
        var looks = Looks()
        looks.looked(from: at(600), to: at(600.5))
        looks.looked(from: at(10), to: at(10.5))
        #expect(looks.day(until: at(11)) == Looks.Day(times: 1, longest: nil))
        for minute in 0..<900 { looks.looked(from: at(20 + Double(minute)), to: at(20.1 + Double(minute))) }
        #expect(looks.list.count == 500)
    }

    // MARK: What is said

    private struct World {
        let clock = FakeClock(steady: true)
        let ios: MadeUpIOS
        let paths = SukraraPaths(
            home: .temporaryDirectory.appending(path: "looks-\(UUID().uuidString)", directoryHint: .isDirectory))
        let keeper: LooksKeeper

        init() {
            ios = MadeUpIOS(clock)
            keeper = LooksKeeper(paths: paths, system: ios, clock: clock)
        }

        func facts(own: Bool = false, of history: String? = "ana") -> OutsideFacts {
            var facts = OutsideFacts()
            facts.glucose = GlucoseFacts(whose: .theirs, name: "Ana", history: history)
            facts.newest = Reading(t: clock.now, mgdl: 55)
            facts.ownSensor = own
            return facts
        }

        func pass(minutes: Double) {
            clock.advance(by: minutes * 60)
            ios.pass()
        }
    }

    /// Nothing unless it was asked for: a new notice is never somebody's new noise.
    @Test func offItSaysNothing() async {
        let world = World()
        await world.keeper.told(world.facts())
        world.pass(minutes: 24 * 60)
        #expect(world.ios.delivered.isEmpty && world.ios.toCome.isEmpty)
    }

    @Test func aSilentNoticeOnceItHasntLookedForSoLong() async {
        let world = World()
        #expect(await world.keeper.set(.h2))
        await world.keeper.told(world.facts())
        world.pass(minutes: 100)
        // it looks: counted anew
        await world.keeper.told(world.facts())
        world.pass(minutes: 119)
        #expect(world.ios.delivered.isEmpty)
        world.pass(minutes: 2)
        let note = world.ios.delivered[LookNotice.id]
        #expect(note?.title == "Sukrara hasn't looked for 2 h")
        #expect(note?.body.contains("Ana's last glucose is from") == true)
        // no alert, and no value: nobody knows how the glucose is
        #expect(note?.sound == nil && note?.interruptionLevel == .passive && world.ios.sounded.isEmpty)
        #expect(note.map { $0.title + $0.body }?.contains("55") == false)
        // the next look takes it away
        await world.keeper.told(world.facts())
        #expect(world.ios.delivered.isEmpty)
        // and so does turning it off, what waits too
        #expect(await world.keeper.set(.off))
        #expect(world.ios.toCome.isEmpty)
        // kept
        #expect(LooksKeeper(paths: world.paths, system: world.ios, clock: world.clock).settings.sayUnlooked == .off)
    }

    /// A sensor wakes Sukrara by itself, and its No Readings rings; without a source there is nothing to look at.
    @Test(arguments: [true, false]) func itIsNotForASensorNorForNobody(isSensor: Bool) async {
        let world = World()
        _ = await world.keeper.set(.h1)
        await world.keeper.told(world.facts())
        #expect(!world.ios.toCome.isEmpty)
        await world.keeper.told(isSensor ? world.facts(own: true) : world.facts(of: nil))
        #expect(world.ios.toCome.isEmpty)
    }
}
