// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import SukraraApp

/// The rules behind the Metrics and Graph pages (#315; Android `MetricsPagesTest`).
@MainActor @Suite struct MetricsPagesTests {
    private func model(pump: String? = nil) -> SettingsModel {
        let m = SettingsModel(
            store: InMemorySettingsStore(), follow: FollowModel(status: .notFollowing, actions: nil), version: "1")
        m.settingsFrom = .custom
        if let pump {
            let info = PumpSourceInfo(
                id: pump, model: "minimed_780g", algorithm: .pump,
                caps: PumpCaps(
                    liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: false, sendsMax: false,
                    liveBolus: false), rank: .online, everyS: 300, delayS: 0)
            // its data has come
            var state = PumpState.none
            state.source = info
            let here = state
            m.pumpState = { here }
        }
        return m
    }

    /// A metric is never there twice: another one's period gives way to the first usual one that is free.
    @Test func aMetricIsNeverThereTwice() {
        let all = GraphConfig.defaultSlots  // in range over 7, 30 and 1 days
        #expect(all.showing(.iob, at: .second) == .insulin)
        #expect(all.showing(.gmi, at: .third).window == GraphConfig.windowSpec(.gmi).default)
        let mixed = [RingSpec.insulin, RingSpec(window: 7 * 86_400), RingSpec(window: 7 * 86_400, kind: .average)]
        let third = mixed.showing(.tir, at: .third)
        #expect(third.kind == .tir && third.window != 7 * 86_400)
        #expect(mixed.shows(.tir, 7 * 86_400, but: .third) == .second)
        #expect(mixed.shows(.tir, 7 * 86_400, but: .second) == nil)
    }

    /// The example's treatments mute as long as the rules in use (#342).
    @Test func theExampleMutesByTheRulesInUse() {
        let m = model()
        #expect(m.exampleQuiet == ExampleCard.Quiet(rapid: 60 * 60, carbs: 15 * 60))
        m.alerts.update {
            $0.muteAfterInsulin.min = 90
            $0.muteAfterCarbs.on = false
        }
        #expect(m.exampleQuiet == ExampleCard.Quiet(rapid: 90 * 60, carbs: nil))
    }

    /// contracts/pump/words.json: the pumps' own words, in both languages, and what each source sends.
    @Test func eachPumpsWordsAreItsOwn() throws {
        let json = try #require(
            JSONSerialization.jsonObject(with: Data(contentsOf: Contracts.url("pump/words.json"))) as? [String: Any])
        for m in try #require(json["models"] as? [[String: Any]]) {
            let words = PumpWords.of((m["id"] as? String ?? "") + "_x")
            #expect(words != .plain)
            let auto = (m["auto"] as? [String: String])?["en"] ?? "?"
            let less = (m["less"] as? [String: String])?["en"] ?? "?"
            #expect(words.status(.manual).detail.contains(auto) || L10n.locale.identifier != "en", "\(auto)")
            #expect(words.less == less || L10n.locale.identifier != "en", "\(less)")
        }
        #expect(PumpWords.of(nil) == .plain && PumpWords.of("dana_i") == .plain && PumpWords.plain.less == nil)
        for s in try #require(json["sources"] as? [[String: Any]]) {
            let info = PumpSourceInfo(
                id: s["id"] as? String ?? "", model: nil, algorithm: .pump,
                caps: PumpCaps(
                    liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: false, sendsMax: false,
                    liveBolus: true), rank: .online, everyS: 300, delayS: 0)
            #expect(PumpWords.sends(info).map(\.rawValue).sorted() == (s["sends"] as? [String] ?? []).sorted())
            #expect(PumpWords.line(info).contains(.holding))
        }
    }

    /// Without a pump everything of a pump's says what it needs, with the way there; with one, nothing does.
    @Test func whatNeedsAPumpSaysSo() {
        let pen = model()
        #expect(pen.pumpNeeds?.fix != nil && pen.insulinNeeds?.fix != nil)
        pen.pumpNeeds?.fix?.open()
        #expect(pen.chooser == .pump)
        pen.pumpUser = true
        #expect(pen.pumpNeeds != nil && pen.pumpNeeds?.fix == nil)
        let pump = model(pump: "minimed")
        #expect(pump.pumpNeeds == nil && pump.insulinNeeds == nil && pump.pumpName == "MiniMed 780G")
    }

    /// Pages stack: back goes to the one before, and choosing a pane closes them.
    @Test func pagesStack() {
        let m = model()
        m.pane = .metrics
        m.open(.metric(.main))
        m.open(.insulinShape)
        m.back()
        #expect(m.pages == [.metric(.main)])
        m.pane = .graph
        #expect(m.pages.isEmpty)
        m.back()
        #expect(m.pages.isEmpty)
    }
}
