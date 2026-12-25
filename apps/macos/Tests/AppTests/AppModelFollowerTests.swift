// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraShare
import SukraraTesting
import Testing

@testable import SukraraApp

@Suite struct AppModelFollowerTests {
    let clock = FakeClock()
    let notifier = RecordingNotifier()
    let wake = RecordingWake()

    @Test func followingFeedsTheAlertsAndUnfollowingDisarmsThem() {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        model.sourceKind = .sukrara
        var snapshot = FollowerSnapshot.empty
        model.apply(snapshot)
        #expect(model.notMonitoringReason == "Not monitoring: not following anyone yet" && wake.at == nil)
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        model.apply(snapshot)
        // #40: the follow is the source's start: no data rings 20 min later if no reading ever comes
        #expect(model.notMonitoringReason == StatusWords().titleSilent)
        #expect(wake.at == clock.now.addingTimeInterval(20 * 60))
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        model.apply(snapshot)
        #expect(model.notMonitoringReason == nil && model.statusTitle == "112 →" && wake.at != nil)
        #expect(alerts.mirroring)
        snapshot.link = .notFollowing
        model.apply(snapshot)
        #expect(model.statusTitle == "—" && alerts.nextWake == nil && !alerts.mirroring)
    }

    /// #395: the wearer's high was held back by a *Mute all* that ended while Sukrara was closed. As it opens it rings, but not with
    /// insulin that they logged since: the log comes before what may ring. Nor longer after the insulin, if they quiet for
    /// longer: their settings come before it too.
    @Test(arguments: [(30, false, 60, 1), (30, true, 60, 0), (100, true, 60, 1), (100, true, 120, 0)])
    func openingRingsNoHighThatInsulinQuiets(muted: Int, insulin: Bool, quiet: Int, rings: Int) throws {
        let store = MemoryAlertStore()
        let start = Int64(clock.now.timeIntervalSince1970)
        let before = controller(store)
        before.setMirroring(true)
        before.reading(Reading(t: clock.now, mgdl: 240))
        let high =
            #"{"v":5,"type":"alert","k":"high","state":"fire","id":"h","at":\#(start),"t":\#(start),"sgv":240,"th":180,"n":1}"#
        before.wearerAlert(try AlertPayload.decode(high))
        before.perform(.muteAll(until: clock.now.addingTimeInterval(Double(muted * 60))))
        clock.advance(by: Double(muted - 1) * 60)
        let last = Reading(t: clock.now, mgdl: 240)
        before.reading(last)
        before.stop()
        clock.advance(by: 120)
        notifier.calls = []

        let alerts = controller(store)
        let model = following(alerts)
        // as `AppServices.alertSettings`
        let own: AlertSettings = alerts.settings
        model.onWearerSettings = {
            alerts.settings(own.inUse(from: .wearer, wearer: WindowCoordinator.wearerSettings($0)))
        }
        var snapshot = follows(last)
        if insulin { snapshot.treatments = [Treatment(id: "i", k: .rapid, a: 4, t: start + 600, u: 1, o: .phone)] }
        snapshot.wearerSettings = MirroredSettings(
            u: 1, json: #"{"v":5,"type":"settings","u":1,"alerts":{"muteAfterInsulin":{"on":true,"min":\#(quiet)}}}"#)
        model.apply(snapshot)
        let rang = notifier.posts.filter { if case .post(.high, "h", true, _) = $0 { true } else { false } }
        #expect(alerts.mirroring && rang.count == rings)
    }

    /// SPEC §9: a Mac that follows someone never asks about "your bolus, your set", with their settings or its own. Nor as it opens,
    /// when their pump is back from the stores before their log comes (#395).
    @Test(arguments: [AlertSource.wearer, .own])
    func openingAsksNoFollowerAboutTheirSet(source: AlertSource) {
        let store = MemoryAlertStore()
        let start = Int64(clock.now.timeIntervalSince1970)
        let before = controller(store, source)
        before.setFollowsSomeoneElse(true)
        before.setMirroring(source == .wearer)
        clock.advance(by: 100 * 60)
        for _ in 0..<4 {
            clock.advance(by: 5 * 60)
            before.reading(Reading(t: clock.now, mgdl: 260, sensorRate: 0))
        }
        let last = Reading(t: clock.now, mgdl: 260, sensorRate: 0)
        before.stop()
        clock.advance(by: 60)

        let alerts = controller(store, source)
        alerts.setPumpSet(PumpSetNow(start: clock.now.addingTimeInterval(-3 * 86400)))
        var snapshot = follows(last)
        snapshot.treatments = [Treatment(id: "b", k: .rapid, a: 4, t: start, u: 1, o: .phone)]
        following(alerts).apply(snapshot)
        #expect(alerts.mirroring == (source == .wearer) && notifier.highCalls.isEmpty)
    }

    private func controller(_ store: MemoryAlertStore, _ source: AlertSource = .wearer) -> AlertController {
        var settings = AlertSettings()
        settings.source = source
        return AlertController(settings: settings, clock: clock, store: store, notifier: notifier, wake: wake)
    }

    private func following(_ alerts: AlertController) -> AppModel {
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        model.sourceKind = .sukrara
        return model
    }

    private func follows(_ last: Reading) -> FollowerSnapshot {
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [last]
        return snapshot
    }

    /// Every way to have no value names its reason and the way out the panel offers (#72), the same reason the
    /// widgets get.
    @Test func everyNoDataStateHasAReasonAndAWayOut() {
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        model.sourceKind = .sukrara
        var snapshot = FollowerSnapshot.empty
        let cases: [(LinkState, NoDataReason, NoDataReason.Action?)] = [
            (.notFollowing, .notFollowing, .follow), (.joining, .notFollowing, .follow),
            (.requested(code: "1234", wearer: "Ana", pairing: nil), .waitingApproval, .following),
            (.declined, .declined, .follow), (.inviteUsed, .inviteUsed, .follow), (.revoked, .revoked, .follow),
            (.broken(.stateDamaged), .broken(.stateDamaged), .following),
            (.following(wearer: "Ana", canWrite: false), .wearer(.silent(since: nil)), nil),
        ]
        for (link, reason, action) in cases {
            snapshot.link = link
            model.apply(snapshot)
            #expect(model.noDataReason == reason && reason.action == action, "\(link)")
            let text = NoDataText.of(reason, now: clock.now.timeIntervalSince1970)
            #expect(model.notMonitoringReason == text.title && (action == nil) == (text.action == nil), "\(link)")
        }
        // a value hidden after 20 min: the card stays, the reason goes under it with the last reading's time
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        let last = clock.now.addingTimeInterval(-45 * 60)
        snapshot.readings = [Reading(t: last, mgdl: 131, sensorRate: 0)]
        model.apply(snapshot)
        #expect(model.noDataReason == .wearer(.silent(since: last.timeIntervalSince1970)))
        // THE VERSION RULE: the wearer's readings of another version name the app to update, over a fresh value too
        snapshot.readings = [Reading(t: clock.now, mgdl: 131, sensorRate: 0)]
        snapshot.update = .thisApp
        model.apply(snapshot)
        #expect(model.noDataReason == .updateToFollow(thisApp: true) && model.noDataReason?.action == .update)
        #expect(NoDataText.of(.updateToFollow(thisApp: true), now: 0, wearer: "Ana").action == "Update…")
        snapshot.update = .wearer
        model.apply(snapshot)
        #expect(model.noDataReason == .updateToFollow(thisApp: false) && model.noDataReason?.action == nil)
        #expect(
            NoDataText.of(.updateToFollow(thisApp: false), now: 0, wearer: "Ana").title == "Ana needs to update Sukrara"
        )
        snapshot.update = nil
        snapshot.readings = [Reading(t: last, mgdl: 131, sensorRate: 0)]
        model.apply(snapshot)
        #expect(model.notMonitoringReason == nil)
        snapshot.readings = [Reading(t: clock.now, mgdl: 131, sensorRate: 0)]
        model.apply(snapshot)
        #expect(model.noDataReason == nil)
    }

    /// r-code-mac H2: a Keychain that won't read (the runtime retries) never disarms the no-data alarm.
    @Test func anUnreadableKeychainKeepsTheNoDataAlarmArmed() {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        model.apply(snapshot)
        #expect(alerts.nextWake != nil)
        snapshot.link = .broken(.keyUnreadable)
        snapshot.keychainUnreadable = true
        model.apply(snapshot)
        #expect(alerts.nextWake != nil)  // still armed: fires if the readings stop
        // #109: the panel says what is going on, not "Not monitoring"
        #expect(
            model.notMonitoringReason
                == "Can't read the key to follow them from the Keychain. Retrying; alerting on the last data.")
        #expect(notifier.monitoring == [nil])  // still monitoring: no "stopped" note
        #expect(model.alertingOnLastData)  // the card stays under the line
        #expect(AddTreatmentAvailability(model) == .keyUnreadable)
        #expect(
            AddTreatmentAvailability(model).reason == "Can't add treatments until the key to follow them can be read")
    }

    @Test func anUnreadableKeychainWithNothingStoredIsNotMonitoringAndRetrying() {
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .broken(.keyUnreadable)
        snapshot.keychainUnreadable = true
        model.apply(snapshot)
        #expect(
            model.notMonitoringReason
                == "Not monitoring: can't read the key to follow them from the Keychain. Retrying…")
    }

    /// #161: a wearer who replaces their identity tells this Mac first (the revoked notice): the panel says the wearer
    /// stopped sharing, with *Follow* as its way out, and no No data alarm is armed for a stream that won't come back.
    @Test func aWearerWhoStoppedSharingRingsNoNoDataAlarm() {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        model.apply(snapshot)
        #expect(alerts.nextWake != nil)  // armed: no data would ring if the readings stopped
        snapshot.link = .revoked
        model.apply(snapshot)
        #expect(alerts.nextWake == nil && !alerts.mirroring)
        #expect(model.noDataReason == .revoked && NoDataReason.revoked.action == .follow)
        #expect(notifier.monitoring.last == .some("Not monitoring: they stopped sharing"))
        clock.advance(by: 3 * 3600)
        alerts.tick()
        model.apply(snapshot)
        #expect(notifier.posts.isEmpty)
    }

    /// #109: a monitoring Mac that drops out (not by the person) posts a passive note with why; it goes when
    /// monitoring is back. The person's own Stop following posts nothing.
    @Test func droppingOutPostsANoteThatGoesWhenMonitoringIsBack() {
        let alerts = AlertController(
            settings: AlertSettings(), clock: clock, store: MemoryAlertStore(), notifier: notifier, wake: wake)
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        snapshot.readings = [Reading(t: clock.now, mgdl: 112, sensorRate: 0)]
        model.apply(snapshot)
        #expect(notifier.monitoring == [nil])  // monitoring started: nothing to show (a stale note goes)
        snapshot.link = .revoked
        model.apply(snapshot)
        #expect(notifier.monitoring == [nil, "Not monitoring: they stopped sharing"])
        model.apply(snapshot)  // the same state again: no second note
        #expect(notifier.monitoring.count == 2)
        snapshot.link = .following(wearer: "Ana", canWrite: false)
        model.apply(snapshot)
        #expect(notifier.monitoring.count == 3 && notifier.monitoring.last == .some(nil))  // back: the note goes
        snapshot.link = .notFollowing  // Stop following: the person's own choice, no note
        model.apply(snapshot)
        #expect(notifier.monitoring.count == 4 && notifier.monitoring.last == .some(nil))
    }
}
