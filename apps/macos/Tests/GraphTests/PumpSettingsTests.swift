// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// Settings › Pump (`GraphConfig.pump`, schema section `pump`): changing each setting changes the drawn card or the rate
/// the pump logic computes (docs/54 S1). The made-up day of `PumpDayScene`; Android's PumpSettingsTest the same.
@Suite struct PumpSettingsTests {
    let now = PumpDayScene.now

    func pixels(_ cfg: GraphConfig) -> [UInt8] {
        var card = PumpDayScene.card(["less", "temp"])
        card.states = [PumpCard.State(.less, since: now - 1800, end: now + 3600)]
        card.parts = [PumpCard.Part(kind: .insulin, units: 112, leftS: 180_000)]
        var c = cfg
        c.hours = 4
        let marks = PumpDayScene.marks()
        // each bolus quiets highs for 3 h: its mute line, while her settings draw it
        let alerts = CardAlerts(muteEnds: Dictionary(uniqueKeysWithValues: marks.map { ($0.id, $0.t + 3 * 3600) }))
        let data = CardData(
            readings: PumpDayScene.readings(), marks: marks, alerts: alerts, now: TimeInterval(now), pump: card)
        guard
            let img = GlucoseCard.image(
                surface: .menubarCard, size: CGSize(width: 380, height: 300), config: c, data: data, unit: .mgdl,
                dark: false, scale: 2, words: .en),
            let bytes = img.dataProvider?.data as Data?
        else { return [] }
        return [UInt8](bytes)
    }

    func changes(_ name: String, _ edit: (inout GraphConfig) -> Void) {
        var base = GraphConfig()
        base.pump.line.insert(.holding)
        let before = pixels(base)
        var c = base
        edit(&c)
        #expect(!before.isEmpty && before != pixels(c), "\(name) changes the card")
    }

    @Test func eachLookSettingChangesTheCard() {
        changes("shape") { $0.pump.shape = .cookie }
        changes("the longest tip") { $0.pump.scale = PumpScale(auto: false, tipTimes: 0, tipExtra: 0.6) }
        changes("the darkest colour") { $0.pump.scale = PumpScale(auto: false, colourTimes: 0, colourExtra: 40) }
        changes("the reservoir's text") { $0.pump.reservoir = .units }
        changes("no reservoir") { $0.reservoir = false }
        changes("no active insulin graph") { $0.iobGraph = false }
        changes("no status line") { $0.pumpLine = false }
        changes("mode names") { $0.pump.modeNames = [.less: "Gym"] }
        changes("one status on the line") { $0.pump.line = [.stopped, .paused] }
        changes("bands") { $0.pump.bands = [] }
        changes("mute lines") { $0.marks = PumpLook.marks($0.marks, pump: true) }
    }

    @Test func theStoredFormsGoBothWays() {
        #expect(PumpLook.kinds(PumpLook.bandsText(PumpBands.defaults)) == PumpBands.defaults)
        #expect(PumpLook.bandsText(PumpBands.defaults) == "less,more,paused,limited,manual,holding")
        #expect(PumpLook.kinds(PumpLook.kindsText(PumpLook.lineDefaults)) == PumpLook.lineDefaults)
        let names: [OverrideKind: String] = [.less: "Gym \"A\"", .sleep: "Night"]
        #expect(PumpLook.modeNames(PumpLook.modeNamesText(names)) == names)
        #expect(PumpLook.modeNamesText([:]) == "")
        #expect(PumpLook.modeNames("not json") == [:])
        #expect(PumpLook.modeNames(#"{"less":"Gym","more":" ","nope":"x"}"#) == [.less: "Gym"])
        // a number beside the glucose reads as a glucose, a goal or insulin: never a name, also from a wearer's phone
        #expect(PumpLook.modeNames(#"{"less":"120","more":"5.5","sleep":"2nd shift"}"#) == [.sleep: "2nd shift"])
        #expect(PumpLook.modeNamesText([.less: "120"]) == "")
        let m = PumpLook.marks(.defaults, pump: true)
        #expect(MarkShow.kinds.allSatisfy { !m.has($0, MarkShow.line) } && m.has("rapid", MarkShow.point))
        #expect(PumpLook.marks(m, pump: false) == .defaults)
    }

    /// Two days of 0.05u auto basal every 5 min (0.6 u/h) and an automatic 0.3u correction every 3 h, the last one 20
    /// min ago: in 30 min it counts, in 15 it doesn't; with corrections off nothing of it does.
    var state: PumpState {
        var doses: [AutoDose] = []
        var t = now - 2 * 86_400
        while t <= now {
            doses.append(AutoDose(t: t, units: 0.05, bolus: false))
            if (now - 20 * 60 - t) % (3 * 3600) == 0 { doses.append(AutoDose(t: t, units: 0.3, bolus: true)) }
            t += 300
        }
        var s = PumpDayScene.state()
        s.source = PumpSourceInfo(
            id: "test", model: "minimed_780g", algorithm: .pump,
            caps: PumpCaps(
                liveRate: false, separatesAutoBoluses: true, sendsIob: true, sendsMinus: false, sendsMax: false,
                liveBolus: false),
            rank: .pump, everyS: 300, delayS: 60)
        s.doses = doses
        s.slots = PumpRate.slots(doses)
        s.intervals = []
        s.modes = []
        return s
    }

    func rate(_ l: PumpLook) -> PumpNow {
        state.now(now, params: l.params(dayStartMin: 420, zone: TimeZone(identifier: "UTC")!))!
    }

    @Test func eachRateSettingChangesTheRate() throws {
        let base = rate(PumpLook())
        var l = PumpLook()
        l.corrections = false
        #expect(base.usual != rate(l).usual && base.rate.uh != rate(l).rate.uh, "corrections")
        l = PumpLook()
        l.windowMin = 15
        #expect(base.rate.uh != rate(l).rate.uh, "the time averaged")
        l = PumpLook()
        l.scale = PumpScale(auto: false, tipTimes: 0, tipExtra: 3)
        #expect(rate(l).full == 3, "the longest tip")
        let usual = try #require(base.usual)
        #expect(abs((base.full ?? 0) - 2 * usual) < 1e-9, "twice her usual otherwise")
        // the card the app builds reads the same params
        let card = try #require(
            PumpCard.of(state, now: now, params: l.params(dayStartMin: 420, zone: TimeZone(identifier: "UTC")!)))
        #expect(card.rate == rate(l).rate.uh)
    }

    /// A place's own choice (the iPhone's Live Activity) stands over the app's, one by one.
    @Test func aPlaceHasItsOwnTimesLeft() {
        var config = GraphConfig()
        config.reservoir = false
        let own = CardSurface.island.style(config, PlaceOverrides(set: false, reservoir: true), sensor: nil)
        #expect(own.graph?.pumpParts == [.insulin, .battery, .controller])
        #expect(CardSurface.island.style(config, sensor: nil).graph?.pumpParts == [.site, .battery, .controller])
    }
}
