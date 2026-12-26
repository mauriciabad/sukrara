// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import PhoneModel

/// Swiped away in the app switcher, Sukrara reads nothing any more, and whoever believes to be watched has to know.
@Suite struct ClosedNoticeTests {
    @Test func aBannerWithoutASoundOnceTheAppIsGone() {
        let clock = FakeClock(steady: true)
        let ios = MadeUpIOS(clock)
        ClosedNotice(system: ios).closing()
        // not while the app is still there
        #expect(ios.delivered.isEmpty && ios.toCome.keys.sorted() == [ClosedNotice.id])
        clock.advance(by: 1)
        ios.pass()
        let note = ios.delivered[ClosedNotice.id]
        #expect(note?.title == "Sukrara is closed" && note?.interruptionLevel == .active)
        #expect(note?.sound == nil && ios.sounded.isEmpty)
        // the next run takes it away, once
        let next = ClosedNotice(system: ios)
        next.readsAgain()
        #expect(ios.delivered.isEmpty)
        ios.asked = []
        next.readsAgain()
        #expect(ios.asked.isEmpty)
    }

    /// Opened again within the second.
    @Test func openedAtOnceItNeverComes() {
        let clock = FakeClock(steady: true)
        let ios = MadeUpIOS(clock)
        ClosedNotice(system: ios).closing()
        ClosedNotice(system: ios).readsAgain()
        clock.advance(by: 5)
        ios.pass()
        #expect(ios.delivered.isEmpty)
    }

    @Test func onlyWhereSomebodyCountsOnIt() async {
        let world = LiveWorld()
        #expect(!world.logic.isCountedOn)
        await world.start()
        #expect(world.logic.isCountedOn)
        await world.tell(.why(WhyFacts(state: .sensorEnded)))
        #expect(!world.logic.isCountedOn)
        // another app has it: opening Sukrara doesn't bring it back
        await world.tell(.why(WhyFacts(state: .sensorTaken)))
        #expect(!world.logic.isCountedOn)
        await world.tell(.why(WhyFacts(state: .sensorQuiet)))
        #expect(world.logic.isCountedOn)
        var off = AlertSettings()
        off.on = false
        _ = await world.logic.set(alerts: off)
        #expect(!world.logic.isCountedOn)
        _ = await world.logic.set(alerts: AlertSettings())
        // the sensor was forgotten: another note says what that means
        await world.tell([.source(SourceFacts(person: .yours, kind: .sensor)), .history(nil)])
        #expect(!world.logic.isCountedOn)
        for person in [Whose.yours, .theirs] {
            await world.tell([.source(SourceFacts(person: person, kind: .libreLinkUp)), .history("account")])
            #expect(world.logic.isCountedOn)
        }
    }

    /// iOS may start Sukrara by itself: the note goes with a new reading, not with the start and not with what is known already.
    @Test func itGoesWhenTheGlucoseIsBack() async {
        let world = LiveWorld()
        await world.start()
        await world.reading(120)
        await world.pass(minutes: 30)
        world.endAndMakeAgain()
        var times = 0
        world.logic.readsAgain = { times += 1 }
        await world.start(opens: false)
        await world.reading(120, minutesAgo: 30)
        #expect(times == 0)
        await world.reading(110)
        #expect(times == 1)
        world.logic.cameToFront()
        #expect(times == 2)
    }

    /// A moment that iOS gives while the iPhone lies idle says whether it was of use.
    @Test func aWakeSaysWhetherAReadingCame() async {
        let world = LiveWorld()
        await world.start(opens: false)
        #expect(await !world.logic.wake(atMost: 0))
        world.desk.during = { [weak world] in
            guard let world else { return }
            world.desk.tell(.readings([Reading(t: world.clock.now, mgdl: 98)]))
        }
        #expect(await world.logic.wake(atMost: 0))
    }
}
