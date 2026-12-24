// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Testing

@testable import PhoneModel

/// Which block shows in which state.
struct HomeBlockTests {
    private let now = Date(timeIntervalSince1970: 1_798_135_200)

    private func blocks(_ scene: DebugScene, change: (inout DebugFacts) -> Void = { _ in }, oneTap: LogChange? = nil)
        -> [HomeBlock]
    {
        var facts = DebugFacts(scene, now: now)
        change(&facts)
        var phone = PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed, setUp: true)
        if scene == .notificationsOff { phone.notifications = .denied }
        return HomeBlock.of(
            why: facts.why, alerts: facts.alerts, phone: phone, treatments: facts.treatments.filter { !$0.del },
            oneTap: oneTap, logsInOneTap: facts.glucose.whose == .yours, now: now)
    }

    @Test func nothingToAnswerShowsNoBlock() { #expect(blocks(.ordinary).isEmpty) }

    @Test func aLowOffersCarbsInOneTapOnlyToTheWearer() {
        #expect(blocks(.low) == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: true)])
        #expect(blocks(.followingLow) == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: false)])
    }

    @Test func aHighOffersNoCarbs() {
        #expect(blocks(.high) == [.alert(.high, everyMin: 15, relaxed: false, quickCarbs: false)])
    }

    @Test func repeatingLessShowsItsOwnMinutes() {
        let shown = blocks(.low, change: { $0.alerts.relaxed[.low] = 30 })
        #expect(shown == [.alert(.low, everyMin: 30, relaxed: true, quickCarbs: true)])
    }

    @Test func afterCarbsOnlyWhatWasLoggedHereCanBeUndone() throws {
        let facts = DebugFacts(.afterCarbs, now: now)
        let carbs = try #require(facts.treatments.first)
        let until = now.addingTimeInterval(15 * 60)
        #expect(blocks(.afterCarbs, change: { $0 = facts }) == [.treated(.low, carbs, until: until, undo: nil)])
        let tap = LogChange(.added, [carbs])
        let shown = blocks(.afterCarbs, change: { $0 = facts }, oneTap: tap)
        #expect(shown == [.treated(.low, carbs, until: until, undo: tap)])
    }

    @Test func aVeryLowRingsBesideAQuietLow() {
        let shown = blocks(.afterCarbs, change: { $0.alerts.active = [.init(kind: .veryLow, firedAt: now)] })
        #expect(shown == [.alert(.veryLow, everyMin: 5, relaxed: false, quickCarbs: true)])
    }

    @Test func aMuteThatRanOutQuietsNothing() {
        let shown = blocks(
            .lowsMuted, change: { $0.alerts.quiets = [.init(kind: .low, reason: .muted(until: now))] })
        #expect(shown == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: true)])
    }

    @Test func aMutedSideShowsAlsoWhenNothingRings() {
        let until = now.addingTimeInterval(1800)
        #expect(blocks(.lowsMuted) == [.sideMuted(.low, until: until)])
        let shown = blocks(
            .ordinary, change: { $0.alerts.quiets = [.init(kind: .high, reason: .muted(until: until))] })
        #expect(shown == [.sideMuted(.high, until: until)])
    }

    @Test func mutingAllTakesTheAlertsPlace() {
        let until = now.addingTimeInterval(3600)
        #expect(blocks(.low, change: { $0.alerts.muteAll = .until(until) }) == [.muted(.until(until))])
    }

    @Test func noReadingsCanBeMutedOnlyOnce() {
        #expect(blocks(.noReadings) == [.noReadings(.sensorQuiet, canMute: true)])
        let until = now.addingTimeInterval(1800)
        let muted = blocks(
            .noReadings, change: { $0.alerts.quiets = [.init(kind: .noData, reason: .muted(until: until))] })
        #expect(muted == [.sideMuted(.noData, until: until), .noReadings(.sensorQuiet, canMute: false)])
    }

    @Test func offInIOSIsSaidUntilItIsOn() {
        #expect(blocks(.notificationsOff) == [.cantRing(notifications: true, alarms: false)])
        #expect(blocks(.notificationsOff, change: { $0.alerts.rules.on = false }).isEmpty)
    }

    @Test func aBuildWithoutLogicSaysOnlyThat() {
        let shown = HomeBlock.of(
            why: WhyFacts(state: .noLogic), alerts: AlertFacts(), phone: PhoneFacts(), treatments: [], oneTap: nil,
            logsInOneTap: true, now: now)
        #expect(shown == [.noLogic])
    }

    @Test(arguments: DebugScene.allCases) func noTwoBlocksShareAnIdentity(scene: DebugScene) {
        let ids = blocks(scene).map(\.id)
        #expect(Set(ids).count == ids.count)
    }

    @Test func thePageFollowsTheLink() {
        #expect(HomePage.of(isReady: false, link: LinkFacts()) == .starting)
        #expect(HomePage.of(isReady: true, link: LinkFacts()) == .glucose)
        let asked = LinkFacts(state: .requested(code: "4821"), name: "Ana")
        #expect(HomePage.of(isReady: true, link: asked) == .waiting(name: "Ana", code: "4821"))
        #expect(HomePage.of(isReady: true, link: LinkFacts(state: .declined)) == .ended(.declined, name: nil))
    }
}
