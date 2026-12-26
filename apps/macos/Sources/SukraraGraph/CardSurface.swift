// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation

// The surfaces that show the card (contracts/graph/surfaces/surfaces.json, Mac entries) and what one draw laid out.

/// Which part of a card one `GlucoseCard.draw` call paints (CardPart in GlucoseCard.kt): a surface that puts parts of
/// the card in boxes of its own draws each part with the SAME whole-card style, so the decisions that depend on the
/// whole card are still made once, in `GlucoseCard`. `header` = value + slots, `value` = the value alone, `slots` = the
/// slots alone, `graph` = the chart alone.
public enum CardPart: String, Sendable { case all, header, value, slots, graph }

/// Every place on the Mac and the iPhone that shows the card or its value: the registry of contracts/graph/surfaces/surfaces.json
/// (CardSurface.kt is Android's). A card surface draws only through `GlucoseCard.draw` / `image` and names itself; a
/// glyph surface (the menubar title) takes its value from `GlucoseCard.face`. tools/check (card-surface, card-api) and
/// the layout tests (GraphTests/LayoutTests.swift) enforce it.
public enum CardSurface: String, CaseIterable, Sendable {
    case menubarCard = "menubar-card"
    case menubarTitle = "menubar-title"
    case widgetValue = "widget-value"
    case widgetGraph = "widget-graph"
    case widgetCombined = "widget-combined"
    /// An alert notification's body (#195): the newest reading's value and arrow, its time once late.
    case alertNotification = "alert-notification"
    /// Settings › Readings › Trend arrow's live preview (#204): the newest value and its arrow as the card shows them.
    case trendPreview = "trend-preview"
    /// The card guide (#303): each mark's example as the card draws it, one part per picture (`Guide`).
    case guide = "guide"
    /// The settings panes' preview (#315): the example day, or the person's own card, with their settings (`ExampleCard`).
    case settingsExample = "settings-example"
    /// The iPhone app's home (apps/ios). Its widgets and the card on its Lock Screen share the widgets' cases.
    case appPanel = "app-panel"
    /// The iPhone's Dynamic Island, opened: the combined widget's card in three boxes, the value and the slots beside the camera
    /// and the graph under them.
    case island = "island"
    /// The iPhone's Live Activity where it is small, CarPlay and the Apple Watch: the value and the graph side by side.
    case activitySmall = "activity-small"
    /// The Apple Watch app's first page: the whole card, on black, with one metric.
    case watchApp = "watch-app"
    /// The same page for who wants little data: the number large, three hours small under it, in boxes of their own. Its range and
    /// trend stand between them in words (`GlucoseCard.rangeAndTrend`).
    case watchNumber = "watch-number"
    /// The watch app's graph page, where the crown goes back in time: what was read stands alone over the graph.
    case watchLook = "watch-look"
    /// On a watch face and in the Smart Stack: the value and the graph in boxes of their own, three hours.
    case watchFace = "watch-face"
    /// In an alert's look on the watch: the face's graph, with the watch app's larger words.
    case watchAlert = "watch-alert"
    /// Snapshots and tests that draw the card outside any registered surface.
    case test = "test"

    var glyph: Bool { self == .menubarTitle || self == .alertNotification || self == .trendPreview }

    /// The Apple Watch: always black, and near to small, so its card has black under it and the chart's words at their largest.
    var onWatch: Bool {
        self == .watchApp || self == .watchNumber || self == .watchLook || self == .watchFace
            || self == .watchAlert
    }
    /// The chart's text scale here (`GlucoseGraph.textScale`). On a face the graph is too low for larger words.
    var textScale: CGFloat {
        self == .watchApp || self == .watchLook || self == .watchAlert ? GlucoseGraph.maxTextScale : 1
    }
    /// What is read of the past takes the value's own place: nothing of now stands beside it that it could be taken for.
    var readsAlone: Bool { self == .watchLook }
}

/// What one `GlucoseCard.draw` call laid out (CardLayout in CardSurface.kt): every element, its box (in the call's own
/// coordinates) and what it shows. Read by the layout tests; ignored by the app.
final class CardLayout {
    struct El { var name: String; var box: CGRect?; var info: String }
    let surface: CardSurface, part: CardPart, style: CardStyle, w: CGFloat, h: CGFloat, d: CGFloat
    var elements: [El] = []
    init(_ surface: CardSurface, _ part: CardPart, _ style: CardStyle, w: CGFloat, h: CGFloat, d: CGFloat) {
        self.surface = surface; self.part = part; self.style = style; self.w = w; self.h = h; self.d = d
    }
    func add(_ name: String, _ box: CGRect? = nil, _ info: String = "") {
        elements.append(El(name: name, box: box, info: info))
    }
    func first(_ name: String) -> El? { elements.first { $0.name == name } }
    func all(_ name: String) -> [El] { elements.filter { $0.name == name } }
    /// `px` in dp to the nearest 0.5, as the report writes it on both platforms ("33.5", "40").
    static func dp(_ px: CGFloat, _ d: CGFloat) -> String {
        let v = (Double(px / d) * 2).rounded(.toNearestOrAwayFromZero) / 2
        return v == v.rounded(.down) ? "\(Int64(v))" : "\(v)"
    }
}

/// Where the sensor's time left goes on a card (`GlucoseCard.sensorSpot`; SensorSpot in GlucoseCard.kt).
enum SensorSpot: String { case graph, none }

/// One placement's own choices over the app's graph settings (a widget's "Edit Widget" options, the iPhone's Live
/// Activity); nil = follow the app.
public struct PlaceOverrides: Codable, Equatable, Hashable, Sendable {
    public var hours: Int?
    /// Its own *Metrics shown*: at most this many beside the glucose, temporary ones included (0 = none).
    public var slots: Int?
    public var ringRange: TirRange?
    public var side: Bool?
    public var sensor: Bool?
    /// The other times left beside the graph: the infusion set's, the reservoir's and the pump battery's.
    public var set: Bool?, reservoir: Bool?, battery: Bool?
    public init(
        hours: Int? = nil, slots: Int? = nil, ringRange: TirRange? = nil, side: Bool? = nil, sensor: Bool? = nil,
        set: Bool? = nil, reservoir: Bool? = nil, battery: Bool? = nil
    ) {
        self.hours = hours
        self.slots = slots
        self.ringRange = ringRange
        self.side = side
        self.sensor = sensor
        (self.set, self.reservoir, self.battery) = (set, reservoir, battery)
    }
}

extension CardSurface {
    /// The graph of a watch face, and of the watch's number page, shows this long.
    static let faceHours = 3

    /// What this surface's card shows with the app's graph settings `cfg` and the placement's `overrides`; `sensor` =
    /// the sensor's state. The ONE place a surface's style is decided: the app, the widget and the layout tests ask it,
    /// so the tests render exactly what the surfaces show. A glyph surface has no card (its text is `GlucoseCard.face`).
    /// `words` = the language the card draws in (the app and the widget: the person's; the tests: each case's).
    func style(
        _ cfg: GraphConfig, _ overrides: PlaceOverrides = PlaceOverrides(), sensor: SensorInfo?,
        pause: CardPause? = nil, pump: PumpCard? = nil, words: CardWords = .en
    ) -> CardStyle {
        var rc = cfg
        rc.setTime = overrides.set ?? cfg.setTime
        rc.reservoir = overrides.reservoir ?? cfg.reservoir
        rc.battery = overrides.battery ?? cfg.battery
        var g = rc.graphStyle(hours: overrides.hours)
        g.side = overrides.side ?? cfg.side
        rc.ringRange = overrides.ringRange ?? cfg.ringRange
        rc.sensorTime = overrides.sensor ?? cfg.sensorTime
        var st: CardStyle
        switch self {
        case .menubarCard, .menubarTitle, .alertNotification, .trendPreview, .guide, .settingsExample, .appPanel, .test:
            st = cfg.cardStyle(graph: cfg.graphStyle())
        case .widgetValue: st = rc.cardStyle(graph: nil)
        case .widgetGraph:
            st = CardStyle(graph: g, rings: [], value: false, sensorTime: rc.sensorTime, bands: cfg.bands)
        case .widgetCombined, .island, .activitySmall: st = rc.cardStyle(graph: g)
        case .watchApp, .watchLook:
            st = rc.cardStyle(graph: g)
            st.maxSlots = min(st.maxSlots, self == .watchApp ? 1 : 0)
        case .watchNumber:
            g = cfg.graphStyle(hours: overrides.hours ?? Self.faceHours)
            (g.side, g.treatments, g.axisLabels, g.pumpArea, g.pumpLine) = (false, false, false, false, [])
            rc.sensorTime = false
            st = rc.cardStyle(graph: g)
            st.maxSlots = 0
            st.rangeSaid = true
        case .watchFace, .watchAlert:
            g = cfg.graphStyle(hours: overrides.hours ?? Self.faceHours)
            g.side = false
            g.treatments = false
            rc.sensorTime = false
            st = rc.cardStyle(graph: g)
            st.maxSlots = 0
            // an alert's look writes the value and its time itself, over the graph
            if self == .watchAlert { st.value = false }
        }
        if let n = overrides.slots { st.maxSlots = Swift.max(0, Swift.min(Slots.maxCount, n)) }
        st.sensor = sensor
        st.pause = pause
        st.pump = pump
        st.arrows = cfg.drawnArrows
        return st.speaking(words)
    }
}
