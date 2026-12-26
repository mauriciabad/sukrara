// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraGraph
import Testing

@testable import SukraraApp

/// The settings window's frame after the HIG (#181): a preference toolbar of panes in the title bar, the pane's name as
/// the title, minimize and zoom dimmed, the toolbar following the pane however it changes; and About Sukrara.
@Suite struct SettingsWindowTests {
    func model() -> SettingsModel {
        SettingsModel(
            store: scratchStore(), follow: FollowModel(status: .notFollowing, actions: nil, macName: "Mac"),
            version: "0")
    }

    @Test func everyPaneHasItsOwnNameAndASystemSymbol() {
        let panes = SettingsModel.Pane.allCases
        #expect(Set(panes.map(\.title)).count == panes.count)
        #expect(Set(panes.map(\.symbol)).count == panes.count)
        for pane in panes {
            #expect(NSImage(systemSymbolName: pane.symbol, accessibilityDescription: nil) != nil, "\(pane.symbol)")
            #expect(pane.image?.isTemplate == true, "\(pane)")
            #expect(!pane.help.isEmpty)
            #expect(pane.height >= 360 && pane.height <= 760)
        }
    }

    /// docs/35 §7: General first (HIG), Following second (where this Mac gets glucose), then Alerts, Readings, Graph,
    /// Metrics; the schema's `settings.pane` values are this order (SettingsSchemaTests).
    @Test func thePanesComeInTheirOrder() {
        #expect(
            SettingsModel.Pane.allCases == [
                .general, .source, .alerts, .readings, .graph, .metrics, .pump, .infusionSet, .assistants,
            ])
        #expect(SettingsModel.Pane.readings.symbol == "drop")
    }

    @Test func anUnknownStoredPaneOpensGeneral() {
        let store = scratchStore()
        store.set("ranges", for: MacSettings.settingsPane)  // a pane that no longer exists
        let m = SettingsModel(
            store: store, follow: FollowModel(status: .notFollowing, actions: nil, macName: "Mac"), version: "0")
        #expect(m.pane == .general)
        m.pane = .readings
        let again = SettingsModel(
            store: store, follow: FollowModel(status: .notFollowing, actions: nil, macName: "Mac"), version: "0")
        #expect(again.pane == .readings)  // the window reopens on the last pane
    }

    /// The links between panes (docs/35 §7) land where the setting is; the trend in Alerts is Readings' own setting.
    @Test func theTrendInAlertsIsReadingsSetting() {
        let m = model()
        m.settingsFrom = .custom
        m.trend = .smooth
        #expect(m.graph.trend == .smooth)
        #expect(m.store.value(MacSettings.trend) == TrendSetting.smooth.rawValue)
    }

    /// #315: *Same as your pump* is the parent of how the trend is calculated and how the arrow looks. On, both show the
    /// pump's; off, the person's own choices come back, also the ones made before a pump came.
    @Test func sameAsYourPumpIsTheParentOfBothChoices() {
        let m = model()
        m.settingsFrom = .custom
        #expect(!m.trendSame && m.trend == .balanced && m.arrows == .turning)
        m.trend = .quick
        m.arrows = .stepped
        m.pumpArrows = { true }
        // a pump that sends its arrow: on until the person chooses
        #expect(m.trendSame && m.usedTrend == .pump && m.trend == .sensor && m.arrows == .stacked)
        m.trendSame = false
        #expect(m.store.value(MacSettings.trendSame) == "off")
        #expect(m.usedTrend == .quick && m.trend == .quick && m.arrows == .stepped)
        // *By your pump* alone, with the person's own arrow
        m.trend = .sensor
        #expect(m.usedTrend == .pump && m.arrows == .stepped)
        // the pump goes: the same choice is the sensor's rate, and *Same as your sensor's app* its look
        m.pumpArrows = { false }
        #expect(m.usedTrend == .sensor)
        m.arrows = .turning
        m.trend = .smooth
        m.trendSame = true
        #expect(m.usedTrend == .sensor && m.trend == .sensor && m.arrows == .stepped)
        // no rate comes: what stands in shows as the one in use
        m.arrowArrives = { false }
        #expect(m.trend == .smooth)
        m.trendSame = false
        #expect(m.trend == .smooth && m.arrows == .turning)
    }

    /// A model in This Mac's own whose card settings all differ from the defaults, in every pane that has any.
    func everythingChanged() -> SettingsModel {
        let m = model()
        m.settingsFrom = .custom
        m.pumpShape = .cookie
        m.updateGraph { g in
            // Readings
            g.bands = Bands(veryLow: 50, low: 75, tight: 120, high: 160, veryHigh: 220, extremelyHigh: 350)
            g.trendSame = .off
            g.trend = .smooth
            g.arrows = .stepped
            // Metrics
            g.slots = [.insulin, RingSpec(window: 86400), RingSpec(window: 14 * 86400, kind: .gmi)]
            g.metricsShown = 2
            g.metricsSmaller = true
            g.mainLeft = true
            g.temporaryBefore = true
            g.pump.statuses = []
            g.ringRange = .tight
            g.ringOrder = DEFAULT_RING_ORDER.reversed()
            g.ringMarks = false
            g.lastOn = false
            g.lastShown = LastShown(rapid: 3600, carbs: 3600)
            // Pump
            g.pump.corrections = false
            g.pump.windowMin = 60
            g.pump.scale = PumpScale(auto: false, tipTimes: 0, tipExtra: 3)
            g.pump.reservoir = .time
            g.pump.battery = .units
            g.pump.modeNames = [.less: "Gym"]
            g.pump.line = [.stopped]
            g.pump.bands = [.stopped]
            g.iobGraph = false
            g.pumpLine = false
        }
        for change in Self.graphPane { change.make(m) }
        return m
    }

    /// Every setting the Graph pane shows, changed from its default.
    static let graphPane: [(name: String, make: (SettingsModel) -> Void)] = [
        ("time shown", { $0.setNumber(6, MacSettings.graphHours) }),
        ("time shown on widgets", { $0.setPlaceHours(3, .widget) }),
        ("distribution", { $0.updateGraph { $0.side = false } }),
        ("crown", { $0.updateGraph { $0.columnCrown = false } }),
        ("vertical lines", { $0.setNumber(3, MacSettings.gridHours) }),
        ("treatments", { $0.updateGraph { $0.marks = $0.marks.setting("rapid", "amount", false) } }),
        ("lines", { $0.addLine(150) }),
        ("sensor countdown", { $0.setNumber(12, MacSettings.countdownHours) }),
        ("sensor time left", { $0.show(.sensor, false) }),
        ("sensor time left on widgets", { $0.setWidgetsShow(.sensor, false) }),
        ("active insulin graph", { $0.show(.iob, false) }), ("pump status line", { $0.show(.line, false) }),
        ("the line's statuses", { $0.updatePump { $0.line = [.stopped] } }),
        ("the shading", { $0.updatePump { $0.bands = [.stopped] } }),
        ("set", { $0.show(.set, false) }), ("set on widgets", { $0.setWidgetsShow(.set, true) }),
        ("reservoir", { $0.show(.reservoir, false) }), ("battery", { $0.show(.battery, false) }),
        ("what the reservoir says", { $0.updatePump { $0.reservoir = .time } }),
        ("what the battery says", { $0.updatePump { $0.battery = .units } }),
    ]

    /// #315: *Reset Graph Settings…* also reset the ranges, the trend arrow, the metrics and the pump's display,
    /// which other panes show. It resets the Graph pane's rows only (Android `GraphSection.All`).
    @Test func resettingTheGraphKeepsTheOtherPanesSettings() {
        let m = everythingChanged()
        var expected = m.graph
        let d = GraphConfig()
        expected.hours = d.hours
        expected.side = d.side
        expected.columnCrown = d.columnCrown
        expected.gridHours = d.gridHours
        expected.marks = d.marks
        expected.lines = d.lines
        expected.countdownHours = d.countdownHours
        for part in GraphPart.allCases { expected[keyPath: part.path] = true }
        (expected.pump.line, expected.pump.bands) = (d.pump.line, d.pump.bands)
        (expected.pump.reservoir, expected.pump.battery) = (d.pump.reservoir, d.pump.battery)
        #expect(m.graphChanged)
        m.resetGraph()
        #expect(m.graph == expected)
        #expect(m.placeHours(.widget) == 0 && GraphPart.allCases.allSatisfy { m.widgetsShow($0) == nil })
        // the other panes' settings still differ from the defaults, and there's nothing left to reset here
        #expect(m.rangesChanged && m.metricsChanged)
        #expect(!m.graphChanged)
    }

    /// A pump user's treatments start without their mute lines: resetting the graph or the treatments keeps them so.
    @Test func resettingKeepsAPumpUsersMuteLinesOff() {
        let m = model()
        m.settingsFrom = .custom
        m.pumpUser = true
        #expect(!m.muteLines && !m.marksChanged && !m.graphChanged)
        m.updateGraph { $0.marks = $0.marks.setting("rapid", "amount", false) }
        #expect(m.marksChanged)
        m.resetMarks()
        #expect(!m.muteLines && !m.marksChanged)
        m.addLine(150)
        m.resetGraph()
        #expect(!m.muteLines && !m.graphChanged)
    }

    /// The button is dimmed until something the Graph pane shows differs, and one reset puts each back.
    @Test func eachGraphSettingAloneCanBeReset() {
        for change in Self.graphPane {
            let m = model()
            m.settingsFrom = .custom
            #expect(!m.graphChanged)
            change.make(m)
            #expect(m.graphChanged, "\(change.name)")
            m.resetGraph()
            #expect(!m.graphChanged, "\(change.name)")
            #expect(m.graph == GraphConfig(), "\(change.name)")
        }
    }

    /// The other resets touch only what their button stands under.
    @Test func everyOtherResetKeepsTheRest() {
        let d = GraphConfig()
        func check(_ name: String, _ reset: (SettingsModel) -> Void, _ expect: (inout GraphConfig) -> Void) {
            let m = everythingChanged()
            var expected = m.graph
            expect(&expected)
            reset(m)
            #expect(m.graph == expected, "\(name)")
            #expect(m.placeHours(.widget) == 3 && m.widgetsShow(.sensor) == false, "\(name)")
        }
        check("Reset Ranges", { $0.resetRanges() }) { $0.bands = d.bands }
        check("Reset Treatments", { $0.resetMarks() }) { $0.marks = d.marks }
        check("Reset Order", { $0.resetRingOrder() }) { $0.ringOrder = d.ringOrder }
        check("Reset Metrics", { $0.resetMetrics() }) {
            $0.slots = d.slots
            $0.ringRange = d.ringRange
            $0.ringOrder = d.ringOrder
            $0.ringMarks = d.ringMarks
            $0.lastOn = d.lastOn
            $0.lastShown = d.lastShown
            $0.metricsShown = d.metricsShown
            $0.metricsSmaller = d.metricsSmaller
            $0.mainLeft = d.mainLeft
            $0.temporaryBefore = d.temporaryBefore
            $0.pump.statuses = d.pump.statuses
        }
    }

    @Test func theWindowHasAPreferenceToolbarAndThePanesName() {
        let m = model()
        m.pane = .metrics
        _ = TestApp.shared
        let w = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 400, height: 300), styleMask: [], backing: .buffered, defer: true)
        let chrome = SettingsWindowChrome(window: w, model: m)
        #expect(w.toolbarStyle == .preference)
        #expect(w.toolbar?.allowsUserCustomization == false)
        #expect(w.toolbar?.items.map(\.itemIdentifier.rawValue) == SettingsModel.Pane.allCases.map(\.rawValue))
        #expect(w.toolbar?.selectedItemIdentifier?.rawValue == "metrics")
        #expect(w.title == SettingsModel.Pane.metrics.title)
        #expect(w.styleMask.contains(.closable))
        #expect(!w.styleMask.contains(.miniaturizable) && !w.styleMask.contains(.resizable))
        #expect(w.contentRect(forFrameRect: w.frame).width == SettingsWindowChrome.width)
        _ = chrome
    }

    @Test func theToolbarFollowsThePane() async {
        let m = model()
        m.pane = .general
        _ = TestApp.shared
        let w = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 400, height: 300), styleMask: [], backing: .buffered, defer: true)
        let chrome = SettingsWindowChrome(window: w, model: m)
        m.pane = .source  // a no-data reason's way out, a pane's Change…
        for _ in 0..<20 where w.title != SettingsModel.Pane.source.title { await Task.yield() }
        #expect(w.title == SettingsModel.Pane.source.title)
        #expect(w.toolbar?.selectedItemIdentifier?.rawValue == "source")
        // The pane's height, or less on a short screen (a CI runner's): the window keeps 80 pt free
        let area = (w.screen ?? NSScreen.main)?.visibleFrame.height ?? 900
        #expect(w.contentRect(forFrameRect: w.frame).height == min(SettingsModel.Pane.source.height, area - 80))
        _ = chrome
    }

    @Test func aboutWritesTheVersionLikeTheStandardPanel() {
        #expect(AboutView.versionLine("0.14.5", "14005") == L10n.t("Version \("0.14.5") (\("14005"))"))
        #expect(AboutView.versionLine("dev", "") == L10n.t("Version \("dev")"))
        #expect(AboutView.versionLine("0.14.5", "0.14.5") == L10n.t("Version \("0.14.5")"))
        #expect(AboutView.distributionName(.appStore) == L10n.t("App Store version"))
        #expect(AboutView.privacyURL.absoluteString == "https://sukrara.mauri.app/privacy")
    }

    @Test func theRightClickMenuOpensAbout() {
        let menu = ContextMenu()
        #expect(menu.menu.items.first { $0.title == L10n.t("About Sukrara") }?.isEnabled == false)
        menu.openAbout = {}
        #expect(menu.menu.items.first { $0.title == L10n.t("About Sukrara") }?.isEnabled == true)
    }

    /// #315 (Android `WithMetricTest`): always three metrics, active insulin one of them once: choosing it where another
    /// metric has it swaps the two; not chosen, they start from the pump's defaults.
    @Test func choosingActiveInsulinSwapsTheTwo() {
        func text(_ change: (inout GraphConfig) -> Void) -> String {
            var g = GraphConfig()
            change(&g)
            return g.slots.map(GraphConfig.slotsText) ?? ""
        }
        #expect(text { $0.setMetric(.second, .insulin, sendsIob: true) } == "TIR:604800:0,IOB:0:0,TIR:2592000:1")
        #expect(text { $0.setMetric(.third, .insulin, sendsIob: true) } == "TIR:2592000:1,TIR:604800:0,IOB:0:0")
        #expect(text { $0.setMetric(.main, .insulin, sendsIob: true) } == "IOB:0:0,TIR:604800:0,TIR:2592000:1")
        #expect(
            text { $0.setMetric(.main, GraphConfig.pumpSlots.showing(.gmi, at: .main), sendsIob: true) }
                == "GMI:1209600:0,TIR:604800:0,TIR:2592000:1")
    }

    /// Appendix G §4 (the owner's Q3; Android `MetricNeedTest`): a metric under the card's 25 % says why in Settings ›
    /// Metrics, in hours up to three days, then days; enough (or unknown) says nothing.
    @Test func aMetricHiddenForWantOfReadingsSaysWhy() throws {
        let week: TimeInterval = 7 * 86_400
        let now: TimeInterval = 1_790_000_000
        // 12 h of readings every 5 minutes: the 7-day metric is hidden, the 12-hour one isn't
        let twelve = stride(from: now - 12 * 3600 + 300, through: now, by: 300).map { GraphReading(t: $0, v: 120) }
        var config = GraphConfig()
        config.slots = [RingSpec(window: week), RingSpec(window: 43_200), RingSpec(window: 86_400)]
        let slots = SlotNumbers.of(twelve, now: now, configs: [config])
        let n = try #require(slots.need(week))
        #expect(abs(n.have - 12 * 3600) < 600 && n.need == 42 * 3600)
        #expect(slots.need(43_200) == nil)
        #expect(
            MetricNeed(have: n.have, window: week, need: n.need).text
                == "Needs more readings: 12 h of the last 7 days, 42 h needed")
        let month: TimeInterval = 30 * 86_400
        #expect(
            MetricNeed(have: 0.2 * month, window: month, need: 0.25 * month).text
                == "Needs more readings: 6 days of the last 30 days, 8 days needed")
        #expect(
            MetricNeed(have: 0, window: 43_200, need: 10_800).text
                == "Needs more readings: 0 min of the last 12 h, 3 h needed")
    }
}
