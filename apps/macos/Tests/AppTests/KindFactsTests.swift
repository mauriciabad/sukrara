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

/// THE kinds' order's facts on this Mac (`AppModel.kindFacts`): the newest reading while fresh, the low alert's
/// threshold in force, what rings; never a pen read (a Mac reads no pens). The rule itself: `KindOrderTests`.
@Suite struct KindFactsTests {
    let clock = FakeClock()

    func model(_ settings: AlertSettings = AlertSettings()) -> (AppModel, FollowerSnapshot) {
        let alerts = AlertController(
            settings: settings, clock: clock, store: MemoryAlertStore(), notifier: RecordingNotifier(),
            wake: RecordingWake())
        let plan = LaunchPlan(mode: .normal, services: .all, data: .user(home: URL(fileURLWithPath: "/Users/u")))
        let model = AppModel(plan: plan, clock: clock, alerts: alerts)
        model.sourceKind = .sukrara
        var snapshot = FollowerSnapshot.empty
        snapshot.link = .following(wearer: "Ana", canWrite: true)
        return (model, snapshot)
    }

    @Test func theFreshReadingAgainstTheLowThreshold() {
        let (model, base) = model()
        var snapshot = base
        snapshot.readings = [Reading(t: clock.now.addingTimeInterval(-60), mgdl: 62, sensorRate: 0)]
        model.apply(snapshot)
        let facts = model.kindFacts
        #expect(facts.reading == 62 && facts.lowBelow == 70 && facts.pen == nil)
        #expect(KindOrder.focus(facts, now: Int64(clock.now.timeIntervalSince1970)) == .carbs)
        // 30 min old: nothing is known now, the usual order (no alert rings on it either)
        snapshot.readings = [Reading(t: clock.now.addingTimeInterval(-1800), mgdl: 62, sensorRate: 0)]
        model.apply(snapshot)
        #expect(model.kindFacts.reading == nil)
        #expect(KindOrder.of(model.kindFacts, now: Int64(clock.now.timeIntervalSince1970)) == KindOrder.usual)
    }

    /// A pump linked: its boluses come in by themselves, so carbs first. *I use an insulin pump* alone isn't one.
    @Test func aPumpLinked() {
        let (model, _) = model()
        model.pumpUser = true
        #expect(!model.kindFacts.pump)
        let now = Int64(clock.now.timeIntervalSince1970)
        model.sourceKind = .libreLinkUp
        model.showPump(SyntheticPump.info(.pump), SyntheticPump.day(now, kind: .pump, states: ["set-late"]))
        #expect(model.kindFacts.pump && model.logsSetChanges)
        #expect(KindOrder.focus(model.kindFacts, now: now) == .carbs)
        #expect(model.setBadge?.level == .error)
    }

    /// Following someone on a Mac that reads a pump of its own: a treatment here is the other person's, so that pump
    /// changes nothing in it, nor *I use an insulin pump*; only the one they share does.
    @Test func aPumpOfThisMacIsNotTheFollowedPersons() {
        let now = Int64(clock.now.timeIntervalSince1970)
        func mac(_ id: String) -> AppModel {
            let (model, _) = model()
            model.pumpUser = true
            let i = SyntheticPump.info(.pump)
            model.showPump(
                PumpSourceInfo(
                    id: id, model: i.model, algorithm: i.algorithm, caps: i.caps, rank: i.rank, everyS: i.everyS,
                    delayS: i.delayS), SyntheticPump.day(now, kind: .pump, states: ["set-late"]))
            return model
        }
        for id in ["omnipod5", "medtrum", "minimed"] {
            let own = mac(id)
            #expect(!own.kindFacts.pump && !own.logsSetChanges && own.setBadge == nil, "\(id)")
            #expect(KindOrder.focus(own.kindFacts, now: now) == .rapid, "\(id)")
        }
        let theirs = mac(PumpPerson.followed)
        #expect(theirs.kindFacts.pump && theirs.logsSetChanges && theirs.setBadge?.level == .error)
        #expect(KindOrder.focus(theirs.kindFacts, now: now) == .carbs)
    }

    @Test func thePersonsOwnLowThreshold() {
        var settings = AlertSettings()
        settings[.low].threshold = 80
        let (model, base) = model(settings)
        var snapshot = base
        snapshot.readings = [Reading(t: clock.now.addingTimeInterval(-60), mgdl: 75, sensorRate: 0)]
        model.apply(snapshot)
        #expect(model.kindFacts.lowBelow == 80)
        #expect(KindOrder.focus(model.kindFacts, now: Int64(clock.now.timeIntervalSince1970)) == .carbs)
    }
}
