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
    var metrics: SettingSpec<String> { MacSettings.widgetMetricsCount }
}

/// A part of the graph with a switch of its own, which the widgets follow unless they have theirs (docs/38; Android
/// `GraphPart`): what stands under the plot, and the time left beside it.
public enum GraphPart: String, CaseIterable, Sendable {
    /// *Active insulin graph*: the blue area under the plot.
    case iob
    /// *Pump status line*, with its shading.
    case line
    case sensor, set, reservoir, battery

    /// Its switch among the card's settings.
    var path: WritableKeyPath<GraphConfig, Bool> {
        switch self {
        case .iob: \.iobGraph
        case .line: \.pumpLine
        case .sensor: \.sensorTime
        case .set: \.setTime
        case .reservoir: \.reservoir
        case .battery: \.battery
        }
    }

    /// The setting when it's this Mac's own; nil = mirrored, like the card's other looks.
    var own: SettingSpec<Bool>? {
        switch self {
        case .iob, .line: nil
        case .sensor: MacSettings.sensorTime
        case .set: MacSettings.setTime
        case .reservoir: MacSettings.reservoir
        case .battery: MacSettings.battery
        }
    }

    /// The widgets' own (`PlaceOverride`).
    var widgets: SettingSpec<String> {
        switch self {
        case .iob: MacSettings.widgetIobGraph
        case .line: MacSettings.widgetPumpLine
        case .sensor: MacSettings.widgetSensorTime
        case .set: MacSettings.widgetSetTime
        case .reservoir: MacSettings.widgetReservoir
        case .battery: MacSettings.widgetBattery
        }
    }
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
        c.iobGraph = src.bool("graph.iob", MacSettings.iobGraph)
        c.pumpLine = src.bool("pump.line", MacSettings.pumpLine)
        c.setTime = store.value(MacSettings.setTime)
        c.reservoir = store.value(MacSettings.reservoir)
        c.battery = store.value(MacSettings.battery)
        c.metricsShown = Int(src.string("graph.metricsCount", MacSettings.metricsCount)) ?? c.metricsShown
        if let place {
            if let own = Int(store.value(place.metrics)) { c.metricsShown = own }
            let own = store.number(place.hours)
            if own > 0 { c.hours = Int(own) }
            for part in GraphPart.allCases {
                if let on = PlaceOverride(stored: store.value(part.widgets)).own { c[keyPath: part.path] = on }
            }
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
        c.trendSame = TrendSame(stored: src.string("glucose.trendSame", MacSettings.trendSame))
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
        l.scale = PumpScale(
            auto: src.bool("pump.scaleAuto", MacSettings.pumpScaleAuto),
            colourTimes: src.number(MacSettings.colourTimes), colourDays: Int(src.number(MacSettings.colourDays)),
            colourExtra: src.number(MacSettings.colourExtra), tipTimes: src.number(MacSettings.tipTimes),
            tipDays: Int(src.number(MacSettings.tipDays)), tipExtra: src.number(MacSettings.tipExtra))
        l.reservoir = BadgeFormat(stored: src.string("pump.reservoirFormat", MacSettings.reservoirFormat))
        l.battery = BadgeFormat(stored: src.string("pump.batteryFormat", MacSettings.batteryFormat))
        l.modeNames = PumpLook.modeNames(src.string("pump.modeNames", MacSettings.pumpModeNames))
        l.line = PumpLook.kinds(src.string("pump.lineKinds", MacSettings.pumpLineKinds))
        l.bands = PumpLook.kinds(src.string("pump.bands", MacSettings.pumpBands))
        l.statuses = PumpLook.statuses(src.string("pump.statusMetrics", MacSettings.pumpStatus))
        return l
    }
}
