// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// Which page the app opens on, and where the first start goes on, for which facts.
struct StartTests {
    private let sensor = SourceFacts(person: .yours, kind: .sensor)
    private let paired = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
    private let theirs = SourceFacts(person: .theirs, kind: .sukrara)
    private let ownPhone = SourceFacts(person: .yours, kind: .sukrara)
    private let new = PhoneFacts()
    private let answered = PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed)
    private let setUp = PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed, setUp: true)

    private func page(
        _ source: SourceFacts, _ phone: PhoneFacts, link: LinkFacts.State = .none, why: WhyFacts.State = .live,
        isReady: Bool = true, before: AppPage = .start
    ) -> AppPage {
        AppPage.of(
            isReady: isReady, why: why, source: source, link: LinkFacts(state: link), phone: phone, before: before)
    }

    @Test func withoutASourceItIsTheFirstStart() {
        #expect(page(SourceFacts(), new) == .start)
        #expect(page(SourceFacts(), setUp) == .start)
        #expect(page(theirs, setUp, link: .following) == .home)
        #expect(page(paired, setUp) == .home)
    }

    @Test func howARequestEndedIsSaidFirst() { #expect(page(SourceFacts(), setUp, link: .declined) == .home) }

    /// iOS may take minutes to answer anything, and the files some time: a page shows all the same.
    @Test func aPageShowsBeforeAnythingIsKnown() {
        #expect(page(SourceFacts(), setUp, isReady: false) == .home)
        #expect(page(SourceFacts(), setUp, why: .noLogic) == .home)
        #expect(page(SourceFacts(), new, isReady: false) == .start)
        // set up, and iOS hasn't said what it allows
        #expect(page(paired, PhoneFacts(setUp: true)) == .home)
    }

    /// Set up as a follower before, now with a sensor: home comes when there is one.
    @Test func aSensorHasToBePairedBeforeHome() { #expect(page(sensor, setUp) == .start) }

    /// *Forget This Sensor* is in Settings, and leaves the person there; opened again, the app is home too.
    @Test func aForgottenSensorTakesNobodyOutOfSettings() {
        #expect(page(sensor, setUp, before: .home) == .home)
        #expect(page(SourceFacts(), setUp, before: .home) == .start)
        #expect(page(sensor, new, before: .home) == .start)
    }

    @Test func aFirstStartThatEndedGoesOnWhereItWas() {
        #expect(StartStep.resumed(SourceFacts(), new) == [])
        #expect(StartStep.resumed(theirs, new) == [.silentLow])
        #expect(StartStep.resumed(theirs, answered) == nil)
        var refused = answered
        refused.notifications = .denied
        #expect(StartStep.resumed(theirs, refused) == [.permissionsOff])
        #expect(StartStep.resumed(sensor, new) == [.silentLow])
        // iOS's scan sheet never opens by itself with the app
        #expect(StartStep.resumed(sensor, answered) == [.sensor(.scan)])
        #expect(StartStep.resumed(paired, answered) == [.levels])
        #expect(StartStep.resumed(paired, setUp) == nil)
    }

    /// This iPhone's own levels ring, wherever the glucose comes from; only another Sukrara brings its own.
    @Test func whoeverHasLevelsOfTheirOwnIsAskedForThem() {
        let account = SourceFacts(person: .theirs, kind: .libreLinkUp)
        #expect(StartStep.afterPermissions(account, answered) == .levels)
        #expect(StartStep.afterPermissions(theirs, answered) == nil)
        #expect(StartStep.afterPermissions(sensor, answered) == .sensor(.scan))
        #expect(StartStep.resumed(account, answered) == [.levels])
        var refused = answered
        refused.alarms = .denied
        #expect(StartStep.resumed(account, refused) == [.permissionsOff])
        #expect(StartStep.resumed(account, setUp) == nil)
        #expect(StartStep.afterSource(account, setUp) == nil)
    }

    /// The person was in Settings, turning off the Libre app's Bluetooth, when iOS ended Sukrara.
    @Test func theLibreAppsPagesAreFoundAgain() {
        var source = sensor
        source.pairing = .signedIn
        #expect(StartStep.resumed(source, answered)?.last == .sensor(.stopLibreApp))
        source.pairing = .libreAppHasIt
        #expect(StartStep.resumed(source, answered)?.last == .sensor(.libreAppHasIt))
    }

    @Test func whatWasAnsweredIsntAskedAgain() {
        #expect(StartStep.afterSource(theirs, new) == .silentLow)
        #expect(StartStep.afterSource(theirs, setUp) == nil)
        #expect(StartStep.afterSource(ownPhone, setUp) == nil)
        #expect(StartStep.afterSource(sensor, setUp) == .sensor(.scan))
        // someone who followed was never asked for Bluetooth
        var follower = setUp
        follower.bluetooth = .notAsked
        #expect(StartStep.afterSource(sensor, follower) == .permissions)
    }

    @Test func betaWarnsTwoWeeksBeforeExpiry() {
        let now = Date(timeIntervalSince1970: 1_800_000_000)
        #expect(!BetaBuild.needsUpdate(at: now, built: nil))
        #expect(!BetaBuild.needsUpdate(at: now, built: ""))
        let built = String(now.timeIntervalSince1970 - 76 * 86400)
        #expect(!BetaBuild.needsUpdate(at: now - 1, built: built))
        #expect(BetaBuild.needsUpdate(at: now, built: built))
    }

    /// iPhone permissions
    @Test func whatBecomesOfAnAlertIsSaidAsItIs() {
        let sensor = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
        let all = PhoneFacts(notifications: .allowed, alarms: .allowed, bluetooth: .allowed, setUp: true)
        func reach(_ source: SourceFacts, _ change: (inout PhoneFacts) -> Void = { _ in }) -> PhoneFacts.Reach {
            var phone = all
            change(&phone)
            return phone.reach(source)
        }
        #expect(reach(sensor) == .all)
        #expect(reach(sensor) { $0.isKnown = false } == .unknown)
        #expect(reach(sensor) { $0.sounds = false } == .mayNotRing)
        #expect(reach(sensor) { $0.throughFocus = false } == .mayNotRing)
        #expect(reach(sensor) { $0.alarms = .denied } == .mayNotRing)
        #expect(reach(sensor) { $0.bluetooth = .denied } == .mayNotRing)
        #expect(reach(sensor) { $0.banners = false } == .mayNotShow)
        // iOS decides when an account may be asked
        let account = SourceFacts(person: .theirs, kind: .libreLinkUp)
        #expect(reach(account) { $0.bluetooth = .notAsked } == .whileOpen)
        #expect(reach(account) { $0.sounds = false } == .mayNotRing)
    }

    @Test func onlyASensorNeedsBluetooth() {
        var phone = answered
        phone.bluetooth = .denied
        #expect(phone.canAlert(readsSensor: false))
        #expect(!phone.canAlert(readsSensor: true))
        phone.bluetooth = .notAsked
        #expect(phone.canAlert(readsSensor: true))
        #expect(!phone.hasEverything(readsSensor: true))
    }
}
