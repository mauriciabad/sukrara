// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import Testing

@testable import SukraraApp

/// *Your pump* rings the alarms is an answer about one pump (contracts/alerts/SPEC.md §2 "Alert sources"): with another one it is
/// gone and asked again, while its data stopped every alert rings as set.
@MainActor @Suite struct AlertSourcesTests {
    private let clock = FakeClock(Date(timeIntervalSince1970: 1_800_000_000))

    private func model(_ c: AlertController) -> AppModel {
        AppModel(
            plan: LaunchPlan(mode: .normal, services: .none, data: .user(home: URL(fileURLWithPath: "/Users/u"))),
            clock: clock,
            alerts: c)
    }

    private func controller(_ s: AlertSettings, _ n: RecordingNotifier = RecordingNotifier()) -> AlertController {
        AlertController(settings: s, clock: clock, store: MemoryAlertStore(), notifier: n, wake: RecordingWake())
    }

    private var pumpRings: AlertSettings {
        var s = AlertSettings()
        s.rings = [.pump]
        s.ringsPump = "miniMed"
        return s
    }

    @Test func anotherPumpTakesTheAnswerAway() {
        for next in [PumpSystem.nightscout, .other, nil] {
            let s = scratchSettings()
            var asked = 0
            s.onRingsForgotten = { asked += 1 }
            s.alerts.pumpNow = { s.store.value(MacSettings.sourcePump) }
            s.usePump(.miniMed)
            s.store.set(true, for: MacSettings.alertRingsTipClosed)
            s.alerts.update { $0.rings = [.pump] }
            #expect(s.alerts.settings.ringsPump == "miniMed")
            s.usePump(.miniMed)
            #expect(s.alerts.settings.rings == [.pump], "the same pump again")
            s.usePump(next)
            #expect(s.alerts.settings.rings.isEmpty && s.alerts.settings.ringsPump.isEmpty)
            #expect(asked == 1 && !s.store.value(MacSettings.alertRingsTipClosed), "asked again")
        }
    }

    /// Nobody chose another pump: it left with the source.
    @Test func theAnswerGoesWithTheSourceThatBroughtItsPump() {
        let m = model(controller(pumpRings))
        m.sourceKind = .miniMed
        var gone = 0
        m.onRingsStale = { gone += 1 }
        #expect(gone == 0 && m.alarmPump == .miniMed)
        m.sourceKind = .libreLinkUp
        #expect(gone > 0 && m.alarmPump == nil)
    }

    /// 0.22 stored the answer without its pump: at the first start it goes.
    @Test func anAnswerThatNamesNoPumpGoes() {
        var s = pumpRings
        s.ringsPump = ""
        let m = model(controller(s))
        m.sourceKind = .miniMed
        var gone = 0
        m.onRingsStale = { gone += 1 }
        #expect(gone == 1)
    }

    @Test func withThePumpsDataGoneALowRings() {
        let n = RecordingNotifier()
        let c = controller(pumpRings, n)
        var heard = true
        c.ringsHold = { s, _ in s.ringsPump == "miniMed" && heard }
        #expect(c.ringSettings.rings == [.pump])
        heard = false
        c.reading(Reading(t: clock.now, mgdl: 60, sensorRate: -0.5))
        #expect(n.posts.first.map { if case .post(.low, _, true, _) = $0 { true } else { false } } == true)
        #expect(c.settings.rings == [.pump], "it counts again with the next data")
    }

    /// The panel's *Choose your pump*: 0.22's switch was on, nobody said which, and no pump shows.
    @Test func anUpdateAsksForThePump() {
        let m = model(controller(AlertSettings()))
        m.sourceKind = .libreLinkUp
        #expect(!m.showsPumpTip)
        m.pumpAsked = true
        #expect(m.showsPumpTip)
        m.pumpChosen = PumpSystem.none
        #expect(!m.showsPumpTip)
    }

    /// An automatic pump nothing is heard of may be correcting the high: never *Take insulin* on top (#315).
    @Test func noInsulinAskedWhileAPumpIsUnheard() {
        let c = controller(AlertSettings())
        let m = model(c)
        m.sourceKind = .libreLinkUp
        c.reading(Reading(t: clock.now, mgdl: 202, sensorRate: 0))
        #expect(m.cardAlerts.status == .needed(.high), "no sign of a pump")
        m.pumpAsked = true
        #expect(m.cardAlerts.status == .none, "the panel asks which pump")
        m.pumpChosen = PumpSystem.omnipod5.rawValue
        #expect(m.cardAlerts.status == .none, "chosen, and only a phone reads it")
        m.pumpChosen = PumpSystem.none
        #expect(m.cardAlerts.status == .needed(.high), "No Pump")
        c.reading(Reading(t: clock.now, mgdl: 60, sensorRate: 0))
        m.pumpChosen = PumpSystem.omnipod5.rawValue
        #expect(m.cardAlerts.status == .needed(.low), "Eat carbs as always")
    }
}
