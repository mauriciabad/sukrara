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
        if scene == .bluetoothRefused { phone.bluetooth = .denied }
        return HomeBlock.of(
            why: facts.why, alerts: facts.alerts, phone: phone, source: facts.source,
            treatments: facts.treatments.filter { !$0.del }, oneTap: oneTap,
            logsInOneTap: facts.glucose.whose == .yours, now: now)
    }

    @Test func nothingToAnswerShowsNoBlock() { #expect(blocks(.ordinary).isEmpty) }

    @Test func aLowOffersCarbsInOneTapOnlyToTheWearer() {
        #expect(blocks(.low) == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: .offered)])
        #expect(blocks(.followingLow) == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: .none)])
    }

    /// Turned off for good, home says it for as long as it is so, and offers no mute that would change nothing.
    @Test func alertsTurnedOffAreSaid() {
        let off: (inout DebugFacts) -> Void = { $0.alerts.rules.on = false }
        #expect(blocks(.ordinary, change: off) == [.alertsOff])
        #expect(blocks(.low, change: off) == [.alertsOff])
        #expect(
            blocks(
                .ordinary,
                change: {
                    off(&$0)
                    $0.alerts.muteAll = .untilTurnedOff
                }) == [.alertsOff])
        #expect(
            blocks(
                .ordinary,
                change: {
                    off(&$0)
                    $0.why.state = .sensorQuiet
                }) == [.alertsOff, .noReadings(.sensorQuiet, canMute: false)])
    }

    /// No reading comes at all then: that is said first, and it says too that nothing rings.
    @Test func withoutASensorOnlyThatIsSaid() {
        #expect(
            blocks(
                .ordinary,
                change: {
                    $0.alerts.rules.on = false
                    $0.source.pairing = .none
                }) == [.noSensor])
    }

    @Test func aHighOffersNoCarbs() {
        #expect(blocks(.high) == [.alert(.high, everyMin: 15, relaxed: false, quickCarbs: .none)])
    }

    @Test func repeatingLessShowsItsOwnMinutes() {
        let shown = blocks(.low, change: { $0.alerts.relaxed[.low] = 30 })
        #expect(shown == [.alert(.low, everyMin: 30, relaxed: true, quickCarbs: .offered)])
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

    /// With *mute lows after carbs* off the alert goes on: the carbs stand in the buttons' place, with their *Undo*.
    @Test func theSameCarbsArentOfferedAgainWhileTheyWork() {
        let tap = LogChange(.added, [DebugFacts.entry(.carbs, 15, minutesAgo: 0, now)])
        #expect(
            blocks(.carbsAndStillLow, oneTap: tap)
                == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: .logged(tap))])
        let old = LogChange(.added, [DebugFacts.entry(.carbs, 15, minutesAgo: 15, now)])
        #expect(
            blocks(.carbsAndStillLow, oneTap: old) == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: .offered)])
        // quiet for 10 min only: the alert that comes back asks for more
        let shorter = blocks(
            .low, change: { $0.alerts.rules.muteAfterCarbs.min = 10 },
            oneTap: LogChange(.added, [DebugFacts.entry(.carbs, 15, minutesAgo: 11, now)]))
        #expect(shorter == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: .offered)])
    }

    /// Where no block has the *Undo*, the line under the log's title does.
    @Test func aBlockSaysWhetherItHasTheUndo() {
        let tap = LogChange(.added, [DebugFacts.entry(.carbs, 15, minutesAgo: 1, now)])
        #expect(blocks(.low, oneTap: tap).compactMap(\.undo) == [tap])
        #expect(blocks(.ordinary, oneTap: tap).compactMap(\.undo).isEmpty)
        #expect(blocks(.high, oneTap: tap).compactMap(\.undo).isEmpty)
        #expect(
            blocks(.low, change: { $0.alerts.muteAll = .untilTurnedOff }, oneTap: tap).compactMap(\.undo).isEmpty)
    }

    /// What decides whether a second tap is ignored: other buttons, never only another minute.
    @Test func otherButtonsAreToldFromAnotherMinute() throws {
        let offered = try #require(blocks(.low).first)
        let tap = LogChange(.added, [DebugFacts.entry(.carbs, 15, minutesAgo: 0, now)])
        let logged = try #require(blocks(.low, oneTap: tap).first)
        let less = try #require(blocks(.low, change: { $0.alerts.relaxed[.low] = 30 }).first)
        #expect(Set([offered, logged, less].map(\.buttons)).count == 3)
        #expect(
            HomeBlock.sideMuted(.low, until: now).buttons
                == HomeBlock.sideMuted(.low, until: now.addingTimeInterval(60)).buttons)
    }

    @Test func refusedBluetoothIsSaidInsteadOfOffOrQuiet() {
        #expect(blocks(.bluetoothRefused) == [.noReadings(.bluetoothRefused, canMute: true)])
        var phone = PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .denied, setUp: true)
        func shown(_ source: SourceFacts) -> [HomeBlock] {
            HomeBlock.of(
                why: WhyFacts(), alerts: AlertFacts(), phone: phone, source: source, treatments: [], oneTap: nil,
                logsInOneTap: true, now: now)
        }
        // also before the readings stop; nobody else needs it
        let sensor = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
        #expect(shown(sensor).first == .noReadings(.bluetoothRefused, canMute: AlertFacts().rules[.noData].on))
        #expect(shown(SourceFacts(person: .theirs, kind: .sukrara)).isEmpty)
        phone.bluetooth = .allowed
        #expect(shown(sensor).isEmpty)
    }

    /// *Forget This Sensor*: nothing rings and nothing comes, so only that is said, with the way to a sensor.
    @Test func aForgottenSensorIsTheOnlyThingSaid() {
        #expect(blocks(.ordinary, change: { $0.source.pairing = .none }) == [.noSensor])
        #expect(blocks(.bluetoothRefused, change: { $0.source.pairing = .none }) == [.noSensor])
    }

    @Test func aVeryLowRingsBesideAQuietLow() {
        let shown = blocks(.afterCarbs, change: { $0.alerts.active = [.init(kind: .veryLow, firedAt: now)] })
        #expect(shown == [.alert(.veryLow, everyMin: 5, relaxed: false, quickCarbs: .offered)])
    }

    @Test func aMuteThatRanOutQuietsNothing() {
        let shown = blocks(
            .lowsMuted, change: { $0.alerts.quiets = [.init(kind: .low, reason: .muted(until: now))] })
        #expect(shown == [.alert(.low, everyMin: 5, relaxed: false, quickCarbs: .offered)])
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

    /// *It reconnects by itself* isn't said for ever: another phone may have taken the sensor without a word.
    @Test func silentForAnHourTheSensorMayBeElsewhere() {
        func home(_ seconds: TimeInterval, _ state: WhyFacts.State = .sensorQuiet) -> [HomeBlock] {
            blocks(
                .noReadings, change: { $0.why = WhyFacts(state: state, since: self.now.addingTimeInterval(-seconds)) })
        }
        #expect(home(3599) == [.noReadings(.sensorQuiet, canMute: true)])
        #expect(home(3600) == [.noReadings(.sensorSilent, canMute: true)])
        #expect(home(9000, .bluetoothOff) == [.noReadings(.bluetoothOff, canMute: true)])
    }

    /// Sukrara was closed, or Bluetooth off, for hours: nobody listened, and the sensor calls once a minute. So home doesn't ask
    /// whether another phone has it, with the button that ends all alerts, before it had time to answer.
    @Test func silentCountsOnlyOnceItWasListenedFor() {
        func home(_ last: TimeInterval, listened: TimeInterval) -> [HomeBlock] {
            blocks(
                .noReadings,
                change: {
                    $0.why = WhyFacts(
                        state: .sensorQuiet, since: self.now.addingTimeInterval(-last),
                        listensSince: self.now.addingTimeInterval(-listened))
                })
        }
        let quiet = [HomeBlock.noReadings(.sensorQuiet, canMute: true)]
        #expect(home(9000, listened: 20) == quiet && home(9000, listened: 149) == quiet)
        #expect(home(9000, listened: 150) == [.noReadings(.sensorSilent, canMute: true)])
        // listened for all the time, only the hour counts
        #expect(home(3599, listened: 3599) == quiet)
        #expect(home(3600, listened: 3600) == [.noReadings(.sensorSilent, canMute: true)])
    }

    @Test func offInIOSIsSaidUntilItIsOn() {
        #expect(blocks(.notificationsOff) == [.cantRing(notifications: true, alarms: false, asks: false)])
        #expect(blocks(.notificationsOff, change: { $0.alerts.rules.on = false }) == [.alertsOff])
    }

    @Test func aBuildWithoutLogicSaysOnlyThat() {
        let shown = HomeBlock.of(
            why: WhyFacts(state: .noLogic), alerts: AlertFacts(), phone: PhoneFacts(), source: SourceFacts(),
            treatments: [], oneTap: nil, logsInOneTap: true, now: now)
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

    /// From the scan to the first reading: calm at first, then with what helps; nothing to mute before it is late.
    @Test(arguments: [false, true], [false, true]) func theWaitForTheFirstReading(isConnected: Bool, isLate: Bool) {
        let link = FirstLink(isConnected: isConnected, isLate: isLate)
        let why = WhyFacts(state: .connecting(link), isFirst: true)
        let home = HomeBlock.of(
            why: why, alerts: AlertFacts(), phone: PhoneFacts(notifications: .allowed, alarms: .allowed, setUp: true),
            source: SourceFacts(person: .yours, kind: .sensor, pairing: .paired), treatments: [], oneTap: nil,
            logsInOneTap: true, now: .now)
        #expect(home == [.noReadings(.connecting(link), canMute: isLate, isFirst: true)])
        #expect(why.needsOpenApp == !isConnected)
    }

    /// Whatever holds the first reading up, home says that no low is heard meanwhile.
    @Test(arguments: [WhyFacts.State.bluetoothOff, .bluetoothRefused, .sensorElsewhere, .sensorTaken])
    func whatHoldsTheFirstReadingUp(
        state: WhyFacts.State
    ) {
        let home = HomeBlock.of(
            why: WhyFacts(state: state, isFirst: true), alerts: AlertFacts(),
            phone: PhoneFacts(notifications: .allowed, alarms: .allowed, setUp: true),
            source: SourceFacts(person: .yours, kind: .sensor, pairing: .paired), treatments: [], oneTap: nil,
            logsInOneTap: true, now: .now)
        #expect(home == [.noReadings(state, canMute: true, isFirst: true)])
    }
}
