// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import Testing

@testable import SukraraApp

/// Settings › Insulin Pump (#315): what its top says in every state, and what is left of each part.
@Suite struct PumpPaneTests {
    static let now: Int64 = 1_790_000_000

    /// The synthetic pump with `states`, `age` seconds after its last status.
    private func says(_ states: Set<String>, later age: Int64 = 0, user: Bool = true) -> PumpSays {
        var hub = PumpHub()
        let info = SyntheticPump.info(.pump)
        hub.attach(info)
        hub.apply(SyntheticPump.day(Self.now, kind: .pump, states: states), from: info.id, now: Self.now)
        let at = Self.now + age
        let pump = hub.state(at, glucose: nil, madeUp: [info.id])
        return .of(pump, card: PumpCard.of(pump, now: at), user: user, now: at)
    }

    @Test func thePumpFirstThenWhatItDoesNow() {
        if case .auto = says([]) {} else { Issue.record("auto mode on") }
        if case .doing(let state, _) = says(["stopped"]) {
            #expect(state.kind == .stopped)
        } else {
            Issue.record("insulin stopped")
        }
        // three days without data: what it does isn't known
        #expect(says([], later: 3 * 86_400) == .old(3 * 86_400))
        // a source that hasn't spoken
        var waiting = PumpState()
        waiting.source = SyntheticPump.info(.pump)
        #expect(PumpSays.of(waiting, card: nil, user: true, now: Self.now) == .waiting)
        // no source: one chosen here that doesn't show, one Sukrara can't read, one nothing has come from, none
        func none(_ user: Bool, _ chosen: PumpSystem?) -> PumpSays {
            .of(.none, card: nil, user: user, chosen: SourceNow(kind: .libreLinkUp, pump: chosen), now: Self.now)
        }
        #expect(none(true, .medtrum) == .held && none(true, .tandem) == .unread)
        #expect(none(true, nil) == .noSource)
        #expect(none(false, nil) == PumpSays.none)
    }

    @Test func thePumpsName() {
        #expect(PumpPaneText.name("minimed_780g", whose: nil) == "MiniMed 780G")
        #expect(PumpPaneText.name("minimed_780g", whose: "Ana") == "Ana's MiniMed 780G")
        #expect(PumpPaneText.name(nil, whose: nil) == "Your Pump")
        #expect(PumpPaneText.name(nil, whose: "") == "Their Pump")
        #expect(PumpPaneText.name(nil, whose: "Ana") == "Ana's Pump")
    }

    /// Her name for a mode, else the pump's own in full, else what it is called where it runs.
    @Test func aModeIsCalledAsHerPumpDoes() {
        var pump = PumpState()
        pump.source = SyntheticPump.info(.pump)
        let target = PumpCard.State(.less, name: "Temp Target")
        func name(_ look: PumpLook, _ model: String?) -> String {
            PumpPaneText.state(target, of: pump, model: model, look: look)
        }
        #expect(name(PumpLook(), "minimed_780g") == "Temp Target")
        var hers = PumpLook()
        hers.modeNames[.less] = "Gym"
        #expect(name(hers, "minimed_780g") == "Gym")
        #expect(
            PumpPaneText.state(.init(.stopped), of: pump, model: nil, look: hers) == "Insulin stopped")
    }

    @Test func whatIsLeft() {
        let day: Int64 = 86_400
        #expect(
            PumpPaneText.left(.init(kind: .insulin, units: 112.7, leftS: 2 * day + 3600)) == "112u · about 2 days left")
        #expect(PumpPaneText.left(.init(kind: .insulin, atLeast: 50, leftS: day)) == ">50u")
        #expect(PumpPaneText.left(.init(kind: .insulin, units: 8, leftS: 3700)) == "8u · about 1 hour left")
        #expect(PumpPaneText.left(.init(kind: .insulin, units: 0, leftS: 0)) == "0u")
        #expect(PumpPaneText.left(.init(kind: .battery, pct: 80, leftS: 4 * day)) == "80% · about 4 days left")
        #expect(PumpPaneText.left(.init(kind: .battery, pct: 40, charging: true)) == "40% · charging")
        #expect(PumpPaneText.left(nil) == nil)
    }

    /// The row *Mode Names* says the name in use, else what can be named.
    @Test func modeNamesRow() {
        let m = SettingsModel(
            store: scratchStore(), follow: FollowModel(status: .notFollowing, actions: nil, macName: "Mac"),
            version: "0")
        m.settingsFrom = .custom
        #expect(ModeNamesPage.summary(m) == "Your own names for Exercise, Activity, Sleep")
        var pump = PumpState()
        pump.source = SyntheticPump.info(.pump)
        m.pumpState = { pump }
        #expect(ModeNamesPage.summary(m) == "Your own name for Temp Target")
        m.updatePump { $0.modeNames[.less] = "Gym" }
        #expect(ModeNamesPage.summary(m) == "Temp Target shows as Gym")
    }
}
