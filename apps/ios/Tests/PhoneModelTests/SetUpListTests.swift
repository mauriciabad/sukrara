// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// *Finish Setting Up*: what is left, and what it takes to be asked no more.
struct SetUpListTests {
    private let now = Date(timeIntervalSince1970: 1_798_257_600)
    private let sensor = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)

    private func facts(
        _ source: SourceFacts? = nil, _ change: (inout SetUpFacts) -> Void = { _ in }
    ) -> SetUpFacts {
        var facts = SetUpFacts(
            phone: PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed, setUp: true),
            source: source ?? sensor, sharing: SharingFacts(state: .never), hasWidget: false, canImport: true)
        change(&facts)
        return facts
    }

    @Test func whatWasPutOffIsListedWithTheLevelsFirst() {
        #expect(facts().open == [.levels, .night, .share, .history, .widget])
        // the first start asks by itself
        #expect(facts { $0.phone.setUp = false }.open.isEmpty)
        #expect(facts(SourceFacts()).open.isEmpty)
    }

    @Test func aRowGoesOnceItIsDone() {
        let done = facts {
            $0.kept.levelsConfirmed = now
            $0.nightIsOn = true
            $0.hasWidget = true
            $0.canImport = false
            $0.sharing = SharingFacts(
                state: .sharing, followers: [Follower(id: "a", name: "Ana", since: now, canAdd: false)])
        }
        #expect(done.open.isEmpty)
        // iOS hasn't said whether there is a widget: nobody is told to add one
        #expect(!facts { $0.hasWidget = nil }.open.contains(.widget))
    }

    @Test func onlyTheLevelsCantBeTakenOffTheList() {
        let door = SettingsDoor()
        door.tell(KeptSettings())
        SetUpItem.allCases.forEach(door.close)
        #expect(facts { $0.kept = door.kept }.open == [.levels])
        door.bringBack(.night)
        #expect(facts { $0.kept = door.kept }.open == [.levels, .night])
        door.confirmLevels(at: now)
        #expect(facts { $0.kept = door.kept }.open == [.night])
    }

    @Test func whoFollowsAnotherSukraraHasTheirLevels() {
        let follower = facts(SourceFacts(person: .theirs, kind: .sukrara)) { $0.settingsFromThem = true }
        #expect(follower.open == [.widget] && !follower.asksOnHome(at: now))
        // an account brings no levels, and somebody else's glucose isn't shared or imported
        #expect(facts(SourceFacts(person: .theirs, kind: .libreLinkUp)).open == [.levels, .night, .widget])
    }

    @Test func homeAsksAgainTheNextDay() {
        let door = SettingsDoor()
        door.tell(KeptSettings())
        #expect(facts { $0.kept = door.kept }.asksOnHome(at: now))
        door.askLater(at: now)
        #expect(!facts { $0.kept = door.kept }.asksOnHome(at: now.addingTimeInterval(23 * 3600)))
        #expect(facts { $0.kept = door.kept }.asksOnHome(at: now.addingTimeInterval(24 * 3600)))
        door.confirmLevels(at: now)
        #expect(!facts { $0.kept = door.kept }.asksOnHome(at: now.addingTimeInterval(48 * 3600)))
    }

    @Test func aSearchIsRememberedOnceAndTheNewestFirst() {
        var kept = KeptSettings()
        for text in ["low", "graph", "Sonido", " LOW ", "", "sonído", "a", "b", "c"] { kept.searched(text) }
        #expect(kept.searches == ["c", "b", "a", "sonído", "LOW"])
    }

    /// What was confirmed is known again after the app's end.
    @Test func theHubKeepsIt() async throws {
        let world = LiveWorld()
        await world.start()
        world.logic.doors.settings.confirmLevels(at: now)
        await world.logic.wentAway()
        world.endAndMakeAgain()
        #expect(!world.logic.doors.settings.isKnown)
        await world.start()
        #expect(world.logic.doors.settings.kept.levelsConfirmed == now)
    }

    @Test func aCrashIsSaidForADayAndOnce() {
        let door = SettingsDoor()
        door.tell(crash: CrashRecord(at: now, text: ""))
        #expect(door.crashOnHome(at: now) == nil)
        door.tell(KeptSettings())
        #expect(door.crashOnHome(at: now.addingTimeInterval(60)) != nil)
        #expect(door.crashOnHome(at: now.addingTimeInterval(24 * 3600)) == nil)
        door.sawCrash()
        #expect(door.crashOnHome(at: now.addingTimeInterval(60)) == nil)
        door.tell(crash: CrashRecord(at: now.addingTimeInterval(600), text: ""))
        #expect(door.crashOnHome(at: now.addingTimeInterval(660)) != nil)
    }
}
