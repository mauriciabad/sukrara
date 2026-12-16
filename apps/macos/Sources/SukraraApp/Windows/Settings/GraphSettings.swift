// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph

/// A place that can show the card with settings of its own, differing from the menu bar's (schema `graph.hours.place`,
/// `graph.sensorTime.place`, `graph.metricsCount.place` "places"): the widgets. The menu bar uses the shared value.
public enum GraphPlace: String, CaseIterable, Sendable {
    case widget

    var hours: MacSettings.Number { MacSettings.widgetHours }
    var sensorTime: SettingSpec<String> { MacSettings.widgetSensorTime }
    var metrics: SettingSpec<String> { MacSettings.widgetMetricsCount }
}

/// Where the mirrored card settings come from now (Settings from): this Mac's own values (Custom), Sukrara's defaults
/// (Wearer before the wearer's settings arrive), or the wearer's values (a key they didn't send = its
/// default, PROTOCOL-v2 "Settings").
struct GraphSource {
    let store: any SettingsStoring
    /// The wearer's settings while "Settings from: Wearer" and they arrived; nil otherwise.
    let wearer: WearerSettings?
    let own: Bool

    init(store: any SettingsStoring, wearer: WearerSettings?) {
        self.store = store
        own = store.settingsFrom == .custom
        self.wearer = store.settingsFrom == .wearer ? wearer : nil
    }

    func number(_ n: MacSettings.Number) -> Double {
        if own { return store.number(n) }
        return wearer?.number(n.id) ?? n.format.default
    }

    func bool(_ id: String, _ spec: SettingSpec<Bool>) -> Bool {
        if own { return store.value(spec) }
        return wearer?.bool(id) ?? spec.defaultValue
    }

    func string(_ id: String, _ spec: SettingSpec<String>) -> String {
        if own { return store.value(spec) }
        return wearer?.string(id) ?? spec.defaultValue
    }
}

extension GraphConfig {
    /// The card's settings for `place` (nil = the menu bar's, which every place follows unless it has its own). The
    /// mirrored ones follow Settings from (`GraphSource`); a place's own time shown, metrics shown and sensor time left are always
    /// this Mac's. Every value goes
    /// through its schema format, so whatever is stored or received loads as a value the settings accept.
    public static func load(from store: some SettingsStoring, wearer: WearerSettings?, place: GraphPlace? = nil)
        -> GraphConfig
    {
        let src = GraphSource(store: store, wearer: wearer)
        func n(_ s: MacSettings.Number) -> Int { Int(src.number(s).rounded()) }
        var c = GraphConfig()
        c.bands = Bands(
            veryLow: n(MacSettings.bandVeryLow), low: n(MacSettings.bandLow), tight: n(MacSettings.bandTight),
            high: n(MacSettings.bandHigh), veryHigh: n(MacSettings.bandVeryHigh),
            extremelyHigh: n(MacSettings.bandExtremelyHigh))
        c.hours = n(MacSettings.graphHours)
        c.sensorTime = store.value(MacSettings.sensorTime)
        c.metricsShown = Int(src.string("graph.metricsCount", MacSettings.metricsCount)) ?? c.metricsShown
        if let place {
            if let own = Int(store.value(place.metrics)) { c.metricsShown = own }
            let own = store.number(place.hours)
            if own > 0 { c.hours = Int(own) }
            if let on = PlaceOverride(stored: store.value(place.sensorTime)).own { c.sensorTime = on }
        }
        c.slots = parseSlots(src.string("graph.slots", MacSettings.slots))
        c.metricsSmaller = store.value(MacSettings.metricsFit) == "smaller"
        c.mainLeft = src.string("graph.metricsSide", MacSettings.metricsSide) == "left"
        c.temporaryBefore = src.string("graph.temporaryPlace", MacSettings.temporaryPlace) == "before"
        c.ringRange = TirRange(rawValue: src.string("graph.ringRange", MacSettings.ringRange)) ?? .inRange
        c.ringOrder = parseRingOrder(src.string("graph.ringOrder", MacSettings.ringOrder)) ?? c.ringOrder
        c.ringMarks = src.bool("graph.ringMarks", MacSettings.ringMarks)
        c.side = src.bool("graph.side", MacSettings.side)
        c.columnCrown = src.bool("graph.columnCrown", MacSettings.columnCrown)
        c.marks = MarkShow.parseSettings(src.string("graph.marks", MacSettings.marks))
        let lines = src.string("graph.lines", MacSettings.lines)
        c.lines = lines.trimmingCharacters(in: .whitespaces).isEmpty ? [] : parseLines(lines)
        c.gridHours = n(MacSettings.gridHours)
        c.lastOn = src.bool("graph.last", MacSettings.lastTreatment)
        c.lastShown = LastShown(
            rapid: src.number(MacSettings.lastRapidHours) * 3600, carbs: src.number(MacSettings.lastCarbsHours) * 3600)
        c.countdownHours = n(MacSettings.countdownHours)
        c.trend = TrendSetting(stored: src.string("glucose.trend", MacSettings.trend))
        c.arrows = ArrowStyle(stored: src.string("graph.arrowStyle", MacSettings.arrowStyle))
        c.pump = PumpLook.load(src)
        return c
    }
}

extension PumpLook {
    /// Settings › Pump as stored (`pump.*`): the shape is this Mac's own; the rest follows Settings from like the
    /// card's other mirrored rows.
    static func load(_ src: GraphSource) -> PumpLook {
        var l = PumpLook()
        l.shape = PumpShapeKind(rawValue: src.store.value(MacSettings.pumpShape)) ?? .drop
        l.corrections = src.bool("pump.rateCorrections", MacSettings.pumpCorrections)
        l.windowMin = Int(src.number(MacSettings.pumpWindow).rounded())
        l.fullFixed =
            src.string("pump.rateFull", MacSettings.pumpFull) == "fixed" ? src.number(MacSettings.pumpFixed) : nil
        l.badges = BadgeFormat(stored: src.string("pump.badgeFormat", MacSettings.pumpBadges))
        l.modeNames = PumpLook.modeNames(src.string("pump.modeNames", MacSettings.pumpModeNames))
        l.icons =
            src.bool("pump.lineIcons", MacSettings.pumpIcons)
            ? PumpLook.kinds(src.string("pump.lineIconKinds", MacSettings.pumpIconKinds)) : []
        l.bands = PumpLook.bands(src.string("pump.bands", MacSettings.pumpBands))
        l.flow = src.bool("pump.flow", MacSettings.pumpFlow)
        l.statuses = PumpLook.statuses(src.string("pump.statusMetrics", MacSettings.pumpStatus))
        return l
    }
}
