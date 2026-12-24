// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import SukraraAlerts
@testable import SukraraApp

/// The card's treatment marks, the Taken pill and the last-treatment slot from the alert engine (`CardAlertsMapping`).
@Suite struct CardAlertsMappingTests {
    let clock = FakeClock()
    var now: Date { clock.now }
    var t: TimeInterval { now.timeIntervalSince1970 }

    func treatment(_ id: String, _ k: Treatment.Kind, _ a: Double, minutesAgo: Double, deleted: Bool = false)
        -> Treatment
    {
        Treatment(id: id, k: k, a: a, t: Int64(t - minutesAgo * 60), u: 1, del: deleted, o: .phone)
    }

    /// The engine after `inputs`, at `now`.
    func ui(_ inputs: [AlertInput], settings: AlertSettings = AlertSettings()) -> AlertUIState {
        var engine = AlertEngine(context: AlertContext())
        _ = engine.handle(.settings(settings), at: now)
        for i in inputs { _ = engine.handle(i, at: now) }
        return engine.uiState(at: now)
    }

    func alertTreatments(_ list: [Treatment]) -> AlertInput {
        .treatments(
            list.filter { !$0.del }.compactMap { tr in
                let k: TreatmentKind? = tr.k == .carbs ? .carbs : tr.k == .rapid ? .rapidInsulin : nil
                return k.map { AlertTreatment(kind: $0, at: Date(timeIntervalSince1970: TimeInterval(tr.t))) }
            })
    }

    @Test func marksAreTheLiveTreatmentsOldestFirst() {
        let list = [
            treatment("b", .carbs, 30, minutesAgo: 5), treatment("a", .rapid, 4, minutesAgo: 20),
            treatment("x", .note, 0, minutesAgo: 1, deleted: true),
        ]
        let marks = CardAlertsMapping.marks(list)
        #expect(marks.map(\.id) == ["a", "b"])
        #expect(marks[0].k == "rapid" && marks[0].a == 4 && marks[0].t == t - 1200)
    }

    @Test func carbsQuietALowAsTakenWithTheirMuteEnd() {
        let carbs = treatment("c1", .carbs, 20, minutesAgo: 5)
        let marks = CardAlertsMapping.marks([carbs])
        let state = ui([
            alertTreatments([carbs]), .reading(GlucoseSample(at: now, mgdl: 62, rate: 0)),
        ])
        let card = CardAlertsMapping.of(state, settings: AlertSettings(), marks: marks, now: now)
        #expect(card.status == .taken(.low, treatment: marks[0], until: marks[0].t + 15 * 60))
        #expect(card.muteEnds == ["c1": marks[0].t + 15 * 60])
        #expect(card.last?.tr == marks[0] && card.last?.until == marks[0].t + 15 * 60)
    }

    /// *Alert me anyway* ends the card's quiet at once: the pill asks for carbs again and the carbs' mute line and ring
    /// end at that moment; insulin's (the high side) keeps its window (#154).
    @Test func alertMeAnywayEndsTheCardsQuiet() {
        let list = [treatment("c1", .carbs, 20, minutesAgo: 5), treatment("i1", .rapid, 2, minutesAgo: 30)]
        let marks = CardAlertsMapping.marks(list)
        let state = ui([
            alertTreatments(list), .reading(GlucoseSample(at: now, mgdl: 62, rate: 0)), .unmute(.low),
        ])
        #expect(state.lifted == [.low: now])
        let card = CardAlertsMapping.of(state, settings: AlertSettings(), marks: marks, now: now)
        #expect(card.status == .needed(.low))
        #expect(card.muteEnds == ["c1": t, "i1": t - 30 * 60 + 3600])
        #expect(card.last?.tr.id == "i1")  // running insulin; the lifted carbs ride along with no time left
        #expect(card.last?.carbs?.until == t)
    }

    @Test func runningInsulinFillsTheSlotAndCarriesTheCarbs() {
        let list = [treatment("i1", .rapid, 4, minutesAgo: 10), treatment("c1", .carbs, 40, minutesAgo: 3)]
        let marks = CardAlertsMapping.marks(list)
        let card = CardAlertsMapping.of(.idle, settings: AlertSettings(), marks: marks, now: now)
        #expect(card.status == AlertStatus.none)
        #expect(card.last?.tr.id == "i1" && card.last?.until == t - 600 + 3600)
        #expect(card.last?.carbs?.tr.id == "c1")
    }

    @Test func aQuietRuleTurnedOffDrawsNoMuteLine() {
        var s = AlertSettings()
        s.muteAfterInsulin.on = false
        let marks = CardAlertsMapping.marks([treatment("i1", .rapid, 4, minutesAgo: 10)])
        let card = CardAlertsMapping.of(.idle, settings: s, marks: marks, now: now)
        #expect(card.muteEnds.isEmpty)
        #expect(card.last?.tr.id == "i1" && card.last?.until == nil)  // still the newest treatment, without a mute
    }

    @Test func noAlertEngineMeansNoMuteLines() {
        let marks = CardAlertsMapping.marks([treatment("i1", .rapid, 4, minutesAgo: 10)])
        let card = CardAlertsMapping.of(.idle, settings: nil, marks: marks, now: now)
        #expect(card.muteEnds.isEmpty && card.status == AlertStatus.none)
    }

    @Test func oldTreatmentsLeaveTheSlot() {
        let marks = CardAlertsMapping.marks([
            treatment("c1", .carbs, 10, minutesAgo: 31), treatment("l1", .long, 20, minutesAgo: 1),
        ])
        #expect(CardAlertsMapping.of(.idle, settings: AlertSettings(), marks: marks, now: now).last == nil)
    }

    @Test func fallingBackIsAPausedPill() {
        var high = AlertUIState.idle
        high.active[.level] = .init(kind: .high, quiet: .fallingBack(inMinutes: 12), firedAt: nil, n: 0)
        #expect(CardAlertsMapping.status(high, marks: [], now: now) == .paused(.high, until: t + 720))
    }

    @Test func risingBackIsAPausedPill() {
        var low = AlertUIState.idle
        low.active[.level] = .init(kind: .low, quiet: .risingBack(inMinutes: 6), firedAt: now, n: 1)
        #expect(CardAlertsMapping.status(low, marks: [], now: now) == .paused(.low, until: t + 360))
    }

    /// Between two readings the pill counts down; a Mute has an end of its own.
    @Test func aTrendsMinutesCountFromItsReading() {
        var high = AlertUIState.idle
        high.active[.level] = .init(
            kind: .high, quiet: .fallingBack(inMinutes: 12), firedAt: nil, n: 0, trendAt: now.addingTimeInterval(-60))
        let card = CardAlertsMapping.of(high, now: now)
        #expect(card.status == .paused(.high, until: t + 660) && card.byTrend)
        high.muteAllUntil = now.addingTimeInterval(1800)
        let muted = CardAlertsMapping.of(high, now: now)
        #expect(muted.status == .paused(.high, until: t + 1800) && !muted.byTrend)
    }

    @Test func mirroringShowsTakenNeededAndPaused() {
        let carbs = treatment("c1", .carbs, 20, minutesAgo: 5)
        let marks = CardAlertsMapping.marks([carbs])
        let low = GlucoseSample(at: now, mgdl: 62)
        func status(_ m: [GraphMark], mutes: [AlertSide: Date] = [:], all: Date? = nil, _ r: GlucoseSample? = nil)
            -> AlertStatus
        {
            CardAlertsMapping.mirroredStatus(
                recent: [r ?? low], settings: AlertSettings(), marks: m, sideMutes: mutes, muteAll: all, now: now)
        }
        #expect(status(marks) == .taken(.low, treatment: marks[0], until: marks[0].t + 900))
        #expect(status([]) == .needed(.low))
        #expect(status([], mutes: [.low: now.addingTimeInterval(600)]) == .paused(.low, until: t + 600))
        #expect(
            status([], all: now.addingTimeInterval(300), GlucoseSample(at: now, mgdl: 110)) == .muted(until: t + 300))
    }

    @Test func rulesInUseFollowSettingsFrom() throws {
        var own = AlertSettings()
        own[.low].threshold = 80
        let wearer = try #require(WearerSettings(json: #"{"alerts":{"alerts":{"high":{"mgdl":200}}}}"#, wearer: "Ana"))
        let w = own.inUse(from: .wearer, wearer: wearer)
        #expect(w[.high].threshold == 200 && w[.low].threshold == 70 && w.source == .wearer)  // not sent: default
        let c = own.inUse(from: .custom, wearer: wearer)
        #expect(c[.low].threshold == 80 && c.source == .own)
    }

    @Test func badgeFollowsMutes() {
        var low = AlertUIState.idle
        low.active[.level] = .init(kind: .low, quiet: nil, firedAt: now, n: 1)
        #expect(CardAlertsMapping.status(low, marks: [], now: now) == .needed(.low))
        low.active[.level]?.quiet = .sideMuted(until: now.addingTimeInterval(600))
        #expect(CardAlertsMapping.status(low, marks: [], now: now) == .paused(.low, until: t + 600))
        let all = AlertUIState(active: [:], quiets: [], muteAllUntil: now.addingTimeInterval(900))
        #expect(CardAlertsMapping.status(all, marks: [], now: now) == .muted(until: t + 900))
    }
}

/// `GraphConfig.load`: every card setting round-trips through the store, Settings from decides the mirrored ones, and
/// each place keeps its own time shown and sensor time left.
@Suite struct GraphSettingsTests {
    func custom() -> InMemorySettingsStore {
        let s = InMemorySettingsStore()
        s.set(SettingsFrom.custom.rawValue, for: MacSettings.settingsFrom)
        return s
    }

    @Test func storedDefaultsAreTheRenderersDefaults() {
        let c = GraphConfig.load(from: custom(), wearer: nil)
        #expect(c == GraphConfig())
        #expect(MacSettings.pumpStatus.defaultValue == PumpLook.statusesText(Set(PumpLook.statuses)))
        // the metrics not chosen are by the pump
        #expect(c.slots == nil)
        #expect(GraphConfig.slotsText(c.metrics(sendsIob: true)) == "IOB:0:0,TIR:604800:0,TIR:2592000:1")
        #expect(GraphConfig.slotsText(c.metrics(sendsIob: false)) == "TIR:604800:0,TIR:2592000:1,TIR:86400:1")
        #expect(MacSettings.ringOrder.defaultValue == GraphConfig.ringOrderText(DEFAULT_RING_ORDER))
        #expect(MacSettings.marks.defaultValue == MarkShow.defaults.settingsText)
        #expect(MacSettings.lines.defaultValue == GraphConfig.linesText([100]))
    }

    /// Settings › Pump (`pump.*`): every key lands in `GraphConfig.pump`; the shape stays this Mac's while the rest
    /// follows Settings from.
    @Test func thePumpKeysRoundTrip() {
        let s = custom()
        #expect(GraphConfig.load(from: s, wearer: nil).pump == PumpLook())
        s.set("cookie", for: MacSettings.pumpShape)
        s.set(false, for: MacSettings.pumpCorrections)
        s.setNumber(60, for: MacSettings.pumpWindow)
        s.set(false, for: MacSettings.pumpScaleAuto)
        s.setNumber(0, for: MacSettings.tipTimes)
        s.setNumber(1.5, for: MacSettings.tipExtra)
        s.set("timeFirst", for: MacSettings.reservoirFormat)
        s.set("units", for: MacSettings.batteryFormat)
        s.set(#"{"less":"Gym"}"#, for: MacSettings.pumpModeNames)
        s.set("paused,less", for: MacSettings.pumpLineKinds)
        s.set("paused,sleep", for: MacSettings.pumpBands)
        let l = GraphConfig.load(from: s, wearer: nil).pump
        #expect(l.shape == .cookie && !l.corrections && l.windowMin == 60)
        #expect(l.scale == PumpScale(auto: false, tipTimes: 0, tipExtra: 1.5))
        #expect(l.reservoir == .timeFirst && l.battery == .units && l.modeNames == [.less: "Gym"])
        #expect(
            l.line == [.paused, .less, .stopped] && l.bands == [.paused, .sleep, .stopped], "stopped always shows")
        // a part of the graph: the menu bar's, the widgets' own over it
        s.set(false, for: MacSettings.pumpLine)
        s.set("on", for: MacSettings.widgetPumpLine)
        #expect(!GraphConfig.load(from: s, wearer: nil).pumpLine)
        #expect(GraphConfig.load(from: s, wearer: nil, place: .widget).pumpLine)
        // a follower on Their settings: the wearer's mirrored rows, this Mac's own shape
        let f = InMemorySettingsStore()
        f.set("cookie", for: MacSettings.pumpShape)
        let w = WearerSettings(
            json: #"{"graph":{"pumpWindow":15,"reservoirFormat":"units","pumpLine":false}}"#, wearer: "Ana")
        let fc = GraphConfig.load(from: f, wearer: w), fl = fc.pump
        #expect(fl.shape == .cookie && fl.windowMin == 15 && fl.reservoir == .units && !fc.pumpLine)
    }

    @Test func everyKeyRoundTrips() {
        let s = custom()
        s.setNumber(160, for: MacSettings.bandTight)
        s.setNumber(6, for: MacSettings.graphHours)
        s.setNumber(3, for: MacSettings.gridHours)
        s.setNumber(4, for: MacSettings.countdownHours)
        s.set("CV:259200:0,GMI:86400:1,IOB:0:0", for: MacSettings.slots)
        s.set("TIGHT", for: MacSettings.ringRange)
        s.set("VERY_LOW,LOW,TIGHT,TARGET,HIGH,VERY_HIGH", for: MacSettings.ringOrder)
        s.set(false, for: MacSettings.ringMarks)
        s.set(false, for: MacSettings.side)
        s.set(false, for: MacSettings.columnCrown)
        s.set("80,250", for: MacSettings.lines)
        s.set(false, for: MacSettings.lastTreatment)
        s.setNumber(2.5, for: MacSettings.lastRapidHours)
        s.setNumber(0.5, for: MacSettings.lastCarbsHours)
        s.set("2", for: MacSettings.metricsCount)
        s.set("smaller", for: MacSettings.metricsFit)
        s.set("left", for: MacSettings.metricsSide)
        s.set("before", for: MacSettings.temporaryPlace)
        s.set("limited,sleep,stopped", for: MacSettings.pumpStatus)
        s.set("rapid:point,long:point,carbs:point+amount,note:point", for: MacSettings.marks)
        let c = GraphConfig.load(from: s, wearer: nil)
        #expect(c.bands.tight == 160 && c.hours == 6 && c.gridHours == 3 && c.countdownHours == 4)
        // a GMI covers a week at least
        #expect(
            c.slots == [
                RingSpec(window: 259200, kind: .cv, faded: false), RingSpec(window: 7 * 86400, kind: .gmi), .insulin,
            ])
        #expect(c.metricsShown == 2 && c.metricsSmaller && c.mainLeft && c.temporaryBefore)
        #expect(c.pump.statuses == [.limited, .sleep])  // insulin stopped isn't a choice
        #expect(c.ringRange == .tight && c.ringOrder.first == .veryLow)
        #expect(!c.ringMarks && !c.side && !c.columnCrown && c.lines == [80, 250])
        #expect(!c.lastOn && c.lastShown == LastShown(rapid: 9000, carbs: 1800))
        #expect(c.marks.shows("carbs", "amount") && !c.marks.shows("rapid", "line"))
    }

    @Test func badValuesLoadAsValidOnes() {
        let s = custom()
        s.set("TIR:604800:1:1,TIR:2592000:1:1,GMI:1209600:1:0", for: MacSettings.slots)  // an older version's
        s.set("TIGHT,TIGHT", for: MacSettings.ringOrder)
        s.set("5,100,100,999", for: MacSettings.lines)
        s.set("SOMEWHERE", for: MacSettings.metricsSide)
        let c = GraphConfig.load(from: s, wearer: nil)
        #expect(c.slots == nil && !c.mainLeft && c.ringOrder == DEFAULT_RING_ORDER)
        #expect(c.lines == [100])
    }

    @Test func theWidgetKeepsItsOwnHoursAndSensorTime() {
        let s = custom()
        s.setNumber(24, for: MacSettings.widgetHours)
        s.set("off", for: MacSettings.widgetSensorTime)
        s.set("0", for: MacSettings.widgetMetricsCount)
        let menubar = GraphConfig.load(from: s, wearer: nil)
        let widget = GraphConfig.load(from: s, wearer: nil, place: .widget)
        #expect(menubar.hours == 12 && menubar.sensorTime && menubar.metricsShown == 3)
        #expect(widget.hours == 24 && !widget.sensorTime && widget.metricsShown == 0)
    }

    /// #209 (docs/38): the menu bar uses the shared value; the widgets follow it (Same) unless they have their own.
    @Test func theWidgetFollowsTheMenuBarUnlessItHasItsOwn() {
        let s = custom()
        s.setNumber(6, for: MacSettings.graphHours)
        s.set(false, for: MacSettings.sensorTime)
        var menubar = GraphConfig.load(from: s, wearer: nil)
        var widget = GraphConfig.load(from: s, wearer: nil, place: .widget)
        #expect(menubar.hours == 6 && !menubar.sensorTime)
        #expect(widget.hours == 6 && !widget.sensorTime)  // Same as the menu bar
        s.setNumber(3, for: MacSettings.widgetHours)
        s.set("on", for: MacSettings.widgetSensorTime)
        menubar = GraphConfig.load(from: s, wearer: nil)
        widget = GraphConfig.load(from: s, wearer: nil, place: .widget)
        #expect(menubar.hours == 6 && !menubar.sensorTime)  // the widgets' own never changes the menu bar
        #expect(widget.hours == 3 && widget.sensorTime)
        s.setNumber(0, for: MacSettings.widgetHours)
        s.set("maybe", for: MacSettings.widgetSensorTime)  // unknown = Same
        widget = GraphConfig.load(from: s, wearer: nil, place: .widget)
        #expect(widget.hours == 6 && !widget.sensorTime)
    }

    /// The line under a setting's row on the Graph pane names the widgets' value only where it differs.
    @Test func placeSummarySaysOnlyWhatDiffers() {
        let hours = { (h: Int) in "\(h) h" }
        #expect(PlaceSummary.line(menuBar: 12, widgets: nil, word: hours) == nil)  // nothing differs
        #expect(PlaceSummary.line(menuBar: 12, widgets: 6, word: hours) == "6 h on widgets")
        #expect(PlaceSummary.line(menuBar: 12, widgets: 12, word: hours) == nil)  // its own, the same value
        #expect(PlaceSummary.line(menuBar: true, widgets: nil, word: ReadOnlyValue.onOff) == nil)  // a switch
        #expect(PlaceSummary.line(menuBar: true, widgets: false, word: ReadOnlyValue.onOff) == "Off on widgets")
        #expect(PlaceSummary.line(menuBar: false, widgets: false, word: ReadOnlyValue.onOff) == nil)
        #expect(PlaceSummary.sameAsMenuBar("12 h") == "Same as the menu bar (12 h)")
    }

    @Test func settingsFromDecidesTheMirroredValues() throws {
        let s = InMemorySettingsStore()
        s.setNumber(160, for: MacSettings.bandTight)
        s.set("left", for: MacSettings.metricsSide)
        s.setNumber(6, for: MacSettings.widgetHours)
        let wearer = try #require(
            WearerSettings(
                json: #"{"graph":{"tight":120,"last":false,"slots":"GMI:604800:1,TIR:86400:1,CV:86400:0"}}"#,
                wearer: "Ana"))
        s.set(SettingsFrom.wearer.rawValue, for: MacSettings.settingsFrom)
        var c = GraphConfig.load(from: s, wearer: wearer, place: .widget)
        #expect(c.bands.tight == 120 && !c.lastOn && !c.mainLeft && c.slots?[0].kind == .gmi)
        #expect(c.bands.high == 180 && c.hours == 6)  // not sent: the default; the place's own hours stay
        c = GraphConfig.load(from: s, wearer: nil)  // nothing received yet: the defaults
        #expect(c.bands.tight == 140 && c.lastOn && !c.mainLeft)
        s.set(SettingsFrom.custom.rawValue, for: MacSettings.settingsFrom)
        c = GraphConfig.load(from: s, wearer: wearer)
        #expect(c.bands.tight == 160 && c.mainLeft)  // their settings never overwrote this Mac's own
    }
}
