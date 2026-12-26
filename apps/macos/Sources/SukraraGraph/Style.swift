// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

// MARK: - Style

/// Colours (same hex values as GraphPalette.kt).
struct GraphPalette {
    var dark: Bool
    var bg, ink, inkSoft, grid, veryLow, low, tight, target, high, veryHigh, extremelyHigh: CGColor
    /// How strong the chart's decoration is (grid, dashed 54/250 lines, the in-range band): 1 normally. A tinted
    /// (accented / vibrant) macOS widget shows the card as one ink whose strength is each pixel's brightness × opacity
    /// (`GlucoseCard.tintedMask`), so a faint grey line would come out as strong as the value; `tinted()` lowers it.
    var decor: CGFloat = 1
    /// Tinted rendering: one ink, no hue, so dark text on a filled pill would come out as solid as the pill. With
    /// `knockout` the text and icons on filled shapes are cut out of them instead (transparent), and the
    /// "background-coloured" gaps are cut too.
    var knockout = false

    /// For the tinted widget rendering modes, on the dark palette (light inks on clear: `GlucoseCard.tintedMask`).
    func tinted() -> GraphPalette { var p = self; p.decor = 0.25; p.knockout = true; return p }

    func of(_ b: Band) -> CGColor {
        switch b {
        case .veryLow: veryLow
        case .low: low
        case .tight: tight
        case .target: target
        case .high: high
        case .veryHigh: veryHigh
        }
    }

    /// The colour of a glucose value: its band's, or `extremelyHigh` from `Bands.extremelyHigh` up.
    func at(_ b: Bands, _ mgdl: Double) -> CGColor { mgdl >= Double(b.extremelyHigh) ? extremelyHigh : of(b.of(mgdl)) }

    static func hex(_ v: UInt32) -> CGColor {
        CGColor(
            srgbRed: CGFloat((v >> 16) & 0xFF) / 255, green: CGFloat((v >> 8) & 0xFF) / 255,
            blue: CGFloat(v & 0xFF) / 255, alpha: 1)
    }
    static let darkPalette = GraphPalette(
        dark: true, bg: hex(0x1C1C1E), ink: hex(0xF2F2F2), inkSoft: hex(0xA3A3A8), grid: hex(0x3A3A3E),
        veryLow: hex(0xC2413B), low: hex(0xF0524F), tight: hex(0x3DD47A), target: hex(0x8CC63F),
        high: hex(0xF5A524), veryHigh: hex(0xFF7A45), extremelyHigh: hex(0xE35BD0))
    static let lightPalette = GraphPalette(
        dark: false, bg: hex(0xFFFFFF), ink: hex(0x1C1C1E), inkSoft: hex(0x6B6B70), grid: hex(0xDADADF),
        veryLow: hex(0xB3261E), low: hex(0xD92D2A), tight: hex(0x17A34A), target: hex(0x6E9E1E),
        high: hex(0xD97706), veryHigh: hex(0xC2410C), extremelyHigh: hex(0xA3238F))
    static func of(dark: Bool) -> GraphPalette { dark ? darkPalette : lightPalette }

    /// On the panel's recessed module (black 18 % / white 50 % over the menu material) the grid is one step stronger;
    /// with Increase Contrast the secondary ink and the grid are stronger again (the module gets an outline).
    func onModule(contrast: Bool) -> GraphPalette {
        var p = self
        switch (dark, contrast) {
        case (true, false): p.grid = Self.hex(0x4A4A4F)
        case (false, false): p.grid = Self.hex(0xC8C8CE)
        case (true, true): p.grid = Self.hex(0x7C7C82); p.inkSoft = Self.hex(0xD8D8DC)
        case (false, true): p.grid = Self.hex(0x8A8A90); p.inkSoft = Self.hex(0x3C3C40)
        }
        return p
    }
}

extension GraphPalette {
    /// On the watch's black screen what the card fills in its own colour is black too.
    func onBlack() -> GraphPalette {
        var p = self
        p.bg = Self.hex(0x000000)
        return p
    }
}

/// A chart scrolled through time (the dropdown; Android's app panel; the other surfaces can't scroll): the window ends
/// at `end` (at most now) instead of now; `y` = the y range to draw while the surface animates it towards the window's
/// own (`GlucoseCard.yRange`; nil = the window's own); `now` = the "Now" pill's visibility 0…1 (0 = none). GlucoseGraph.kt `ChartView`.
public struct ChartView: Equatable, Sendable {
    public var end: TimeInterval
    public var y: ClosedRange<Double>? = nil
    public var now: CGFloat = 0
    /// The plot's bottom, pt above the chart's bottom, while the surface eases it (nil = the layout's, "chart.plot.natural").
    public var plotInset: CGFloat? = nil
    /// The window's length while the surface is zoomed (`minSpan`…`maxSpan`; nil = the place's "time shown", `GraphStyle.window`).
    public var span: TimeInterval? = nil
    /// How far past `end` the chart is pulled for a moment (a finger's rubber band at now, s; 0 = none): nothing is there.
    public var beyond: TimeInterval = 0
    /// Says in the plot which day it looks at and how long ago that ends, while `end` isn't now.
    public var saysDay = false
    /// The chart stays however old the newest reading is: somebody can go back in it (the value's place says how old;
    /// elsewhere it goes after 3 h, `Freshness.showGraph`).
    public var looksBack = false
    /// The moment a finger or VoiceOver reads (`GlucoseCard.drawMoment`); nil = none.
    public var reading: MomentLook? = nil
    /// The narrowest and widest window a pinch zooms to (GlucoseGraph.kt `ChartView.MIN_SPAN_S` / `MAX_SPAN_S`).
    public static let minSpan: TimeInterval = 2 * 3600, maxSpan: TimeInterval = 31 * 86400

    public init(
        end: TimeInterval, y: ClosedRange<Double>? = nil, now: CGFloat = 0, plotInset: CGFloat? = nil,
        span: TimeInterval? = nil, saysDay: Bool = false, reading: MomentLook? = nil
    ) {
        self.saysDay = saysDay
        self.reading = reading
        self.end = end
        self.y = y
        self.now = now
        self.plotInset = plotInset
        self.span = span
    }
}

struct GraphStyle {
    var window: TimeInterval = 12 * 3600
    var bands = Bands()
    /// The time in range beside the graph: the distribution dots and the % labels.
    var side = true
    /// The crown over a perfect 100 in the % column (`GraphConfig.columnCrown`).
    var crown = true
    var axisLabels = true
    var treatments = true
    /// Extra dashed lines, mg/dL (`GraphConfig.lines`).
    var lines = GraphConfig.defaultLines
    /// Hours between the vertical lines, at least (`GraphConfig.gridHours`); 0 = none (the time labels stay).
    var gridHours = 1
    /// Which parts of each treatment kind show: point, mute line, amount, time (`GraphConfig.marks`).
    var marks = MarkShow.defaults
    /// The unit the range labels on the right are written in (the card's `CardStyle.unit`; the lines stay at mg/dL).
    var unit: GlucoseUnit = .mgdl
    /// The language the chart's words are drawn in (the labels' times, the Now pill).
    var words: CardWords = .en
    /// A pump card's active insulin graph under the plot (`graph.iob`).
    var pumpArea = true
    /// The statuses on its pump status line (`pump.line`, `pump.lineKinds`); empty = no line.
    var pumpLine = PumpLook.lineDefaults
    /// Those that also shade the plot, while they are on the line (`pump.bands`). Android `GraphStyle.pumpBands`.
    var pumpBands = PumpBands.defaults
    /// The parts whose time left stands beside the graph (`graph.setTime`, `graph.reservoir`, `graph.battery`).
    var pumpParts: Set<PartKind> = [.site, .insulin, .battery, .controller]
    /// What the reservoir's and the battery's say (`pump.reservoirFormat`, `pump.batteryFormat`).
    var pumpReservoir = BadgeFormat.both
    var pumpBattery = BadgeFormat.both
}

/// Which parts of each kind's marks the chart draws (Settings › Graph › Treatments on the graph; schema `graph.marks`,
/// mirrored): per kind (`kinds`) the point (marker), the mute line, the amount label and the time label (`allParts`),
/// only those the kind has (`parts`: long-acting mutes nothing, a note has only its marker). The defaults are the
/// schema's `markDefault.*` (carbs: the point only, the user 2026-10-21). Android `MarkShow` (TreatmentMarks.kt).
public struct MarkShow: Codable, Equatable, Sendable {
    static let point = "point", line = "line", amount = "amount", time = "time"
    static let kinds: [String] = MarkSchema.kinds
    static let allParts: [String] = MarkSchema.parts
    /// The parts kind `k` has, in `allParts` order.
    static func parts(_ k: String) -> [String] { MarkSchema.partsOf[k] ?? [] }
    private var on: [String: Set<String>]
    private init(_ m: [String: Set<String>]) {
        on = Dictionary(
            uniqueKeysWithValues: MarkShow.kinds.map { k in
                (k, Set(MarkShow.parts(k).filter { m[k]?.contains($0) == true }))
            })
    }
    public static let defaults = MarkShow(
        Dictionary(uniqueKeysWithValues: kinds.map { ($0, MarkSchema.defaultsOf[$0] ?? []) }))
    /// Every part of every kind (the look before the setting existed).
    public static let all = MarkShow(Dictionary(uniqueKeysWithValues: kinds.map { ($0, Set(parts($0))) }))

    func has(_ k: String, _ part: String) -> Bool { on[k]?.contains(part) == true }
    /// Anything of `k` shows.
    func any(_ k: String) -> Bool { !(on[k]?.isEmpty ?? true) }
    /// A label part (amount or time) of `k` shows.
    func label(_ k: String) -> Bool { has(k, MarkShow.amount) || has(k, MarkShow.time) }
    /// The same without any label (a chart too long for them: `GlucoseGraph.labelsMaxS`).
    func withoutLabels() -> MarkShow {
        MarkShow.kinds.reduce(self) { $0.with($1, MarkShow.amount, false).with($1, MarkShow.time, false) }
    }
    /// The same without how long ago each was: a picture that isn't drawn again would make them look new.
    func withoutTimes() -> MarkShow { MarkShow.kinds.reduce(self) { $0.with($1, MarkShow.time, false) } }
    func with(_ k: String, _ part: String, _ v: Bool) -> MarkShow {
        var m = on; var p = m[k] ?? []
        if v { p.insert(part) } else { p.remove(part) }
        m[k] = p
        return MarkShow(m)
    }
    /// "rapid:point+line+amount+time,long:point+amount+time,carbs:point,note:point" (the stored and wire form).
    var text: String {
        MarkShow.kinds.map { k in "\(k):" + MarkShow.parts(k).filter { has(k, $0) }.joined(separator: "+") }.joined(
            separator: ",")
    }
    /// `text` back; a kind missing from it (or nil) keeps its default, unknown parts are dropped.
    static func parse(_ text: String?) -> MarkShow {
        guard let text, !text.trimmingCharacters(in: .whitespaces).isEmpty else { return defaults }
        var got: [String: Set<String>] = [:]
        for e in text.split(separator: ",") {
            let kv = e.split(separator: ":", maxSplits: 1, omittingEmptySubsequences: false)
            guard kv.count == 2 else { continue }
            got[kv[0].trimmingCharacters(in: .whitespaces)] = Set(
                kv[1].split(separator: "+").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty })
        }
        return MarkShow(
            Dictionary(uniqueKeysWithValues: kinds.map { k in (k, got[k] ?? MarkSchema.defaultsOf[k] ?? []) }))
    }
    // stored as its text (the widget snapshot too)
    public init(from decoder: Decoder) throws {
        self = MarkShow.parse(try decoder.singleValueContainer().decode(String.self))
    }
    public func encode(to encoder: Encoder) throws { var c = encoder.singleValueContainer(); try c.encode(text) }
}

/// What a metric beside the glucose shows (investigation 18): a pump's active insulin (`iob`: always now, its window 0), a
/// time-in-range ring or one of the report's numbers.
public enum SlotKind: String, Codable, CaseIterable, Sendable {
    case iob = "IOB"
    case tir = "TIR", gmi = "GMI", average = "AVERAGE", cv = "CV"
}

/// How long the last treatment shows after its time (`graph.lastRapidHours`, `graph.lastCarbsHours`), seconds: rapid
/// insulin, and carbs at most (a small amount shows for less). Slots.kt `LastShown`.
public struct LastShown: Codable, Equatable, Sendable {
    public var rapid: TimeInterval = SettingsSpec.rapidHours.default * 3600
    public var carbs: TimeInterval = SettingsSpec.carbsHours.default * 3600
    public init() {}
    public init(rapid: TimeInterval, carbs: TimeInterval) {
        self.rapid = rapid
        self.carbs = carbs
    }
}

/// One metric beside the glucose (Settings › Metrics): its kind, window and, for a ring, which range its centre counts.
/// `faded` = dimmed wherever it isn't the main one.
public struct RingSpec: Codable, Equatable, Sendable {
    public var window: TimeInterval
    public var range: TirRange = .inRange
    public var kind: SlotKind = .tir
    public var faded = true
    /// A ring's segment order (the app-wide `ringOrder`).
    public var order: [Band] = DEFAULT_RING_ORDER
    /// Whether the ring wears its `TirMark` (`GraphConfig.ringMarks`).
    public var marks = true
    public init(
        window: TimeInterval, range: TirRange = .inRange, kind: SlotKind = .tir, faded: Bool = true,
        order: [Band] = DEFAULT_RING_ORDER, marks: Bool = true
    ) {
        self.window = window
        self.range = range
        self.kind = kind
        self.faded = faded
        self.order = order
        self.marks = marks
    }
    /// Active insulin as a metric: always now, never dimmed.
    public static let insulin = RingSpec(window: 0, kind: .iob, faded: false)
}

/// The doctor's report numbers for one window (GlucoseMetrics.kt): time in the five ranges, time-weighted mean and
/// SD, CV, GMI.
struct GlucoseMetrics: Codable, Equatable, Sendable {
    var tir: TimeInRange
    var mean: Double
    var sd: Double
    var readings: Int
    var cv: Double { mean > 0 ? sd / mean * 100 : 0 }
    /// Glucose Management Indicator, % (Bergenstal 2018).
    var gmi: Double { 3.31 + 0.02392 * mean }
    var gmiMmolMol: Double { (gmi - 2.152) * 10.929 }
    var empty: Bool { readings == 0 }

    static func of(_ all: [GraphReading], from: TimeInterval, to: TimeInterval, bands b: Bands) -> GlucoseMetrics {
        let rs = GlucoseStats.window(all, from: from, to: to)
        let w = GlucoseStats.weights(rs, to: to)
        let total = w.reduce(0, +)
        let tir = GlucoseStats.timeInRange(all, from: from, to: to, bands: b)
        guard total > 0 else { return GlucoseMetrics(tir: tir, mean: 0, sd: 0, readings: 0) }
        let mean = rs.indices.reduce(0.0) { $0 + Double(rs[$1].sgv) * w[$1] } / total
        let variance =
            rs.indices.reduce(0.0) {
                let d = Double(rs[$1].sgv) - mean; return $0 + d * d * w[$1]
            } / total
        return GlucoseMetrics(tir: tir, mean: mean, sd: variance.squareRoot(), readings: rs.count)
    }
}

/// The international consensus targets (Battelino 2019) LibreView prints as "Goals for type 1 and type 2 diabetes".
enum Goal: CaseIterable {
    case veryHigh, above, inRange, below, veryLow, average, gmi, cv
    static let minCoverage = 0.70
    var text: String {
        switch self {
        case .veryHigh: "< 5%"
        case .above: "< 25%"
        case .inRange: "> 70%"
        case .below: "< 4%"
        case .veryLow: "< 1%"
        case .average: "< 154 mg/dL"
        case .gmi: "< 7%"
        case .cv: "≤ 36%"
        }
    }
    func met(_ m: GlucoseMetrics) -> Bool {
        switch self {
        case .veryHigh: m.tir.veryHigh < 0.05
        case .above: m.tir.above < 0.25
        case .inRange: m.tir.inRange > 0.70
        case .below: m.tir.below < 0.04
        case .veryLow: m.tir.veryLow < 0.01
        case .average: m.mean < 154
        case .gmi: m.gmi < 7.0
        case .cv: m.cv <= 36.0
        }
    }
    /// For the time-in-range goals: whether a share (0...1) meets it; nil for the goals that aren't a share.
    func metShare(_ x: Double) -> Bool? {
        switch self {
        case .veryHigh: x < 0.05
        case .above: x < 0.25
        case .inRange: x > 0.70
        case .below: x < 0.04
        case .veryLow: x < 0.01
        default: nil
        }
    }
}

/// A time share as the number of a percentage, without the "%": "64", "5.2", "70.2" (ShareText in GlucoseMetrics.kt,
/// cases in spikes/graph-fixtures/share). Whole percent from 10 %, one decimal under 10 %, and more decimals (up to two)
/// whenever rounding would put the number on the other side of its goal than the value or show "100" for a share that
/// isn't all (100 is the crown's number, TirMark); a non-zero share too small to show is "<0.1", one too close to all ">99.9",
/// none at all "0" (never "0.0": a figure with a decimal beside the value can be read as a glucose value). [locale] nil =
/// "." (the Mac's texts are English, like its other numbers).
enum ShareText {
    private static func format(_ x: Double, _ met: ((Double) -> Bool)?, _ locale: Locale?) -> String {
        if x <= 0 { return "0" }
        func shown(_ d: Int) -> Double { let k = pow(10.0, Double(d + 2)); return (x * k).rounded() / k }
        var d = x < 0.095 ? 1 : 0
        // more decimals while rounding crosses the goal, or turns a share that isn't all into "100" (the crown's number)
        while d < 2, (met.map { $0(shown(d)) != $0(x) } ?? false) || (x < 1 && shown(d) >= 1) { d += 1 }
        if x > 0 && shown(d) == 0 { return "<" + String(format: "%.1f", locale: locale, 0.1) }
        if x < 1 && shown(d) >= 1 { return ">" + String(format: "%.1f", locale: locale, 99.9) }
        return String(format: "%.\(d)f", locale: locale, shown(d) * 100)
    }
    static func of(_ x: Double, _ goal: Goal? = nil, locale: Locale? = nil) -> String {
        format(x, goal.map { g in { g.metShare($0) ?? true } }, locale)
    }
    /// A time-in-range ring's number: whole percent only, never decimals (the owner, #297), with 100 only for all of
    /// it (the crown's number) and 0 only for none, so a share that rounds to either shows 99 or 1. The ring's mark
    /// rounds the same way (`TirMark`: 94.6 shows 95). contracts/graph/mark.
    static func whole(_ x: Double) -> String {
        x <= 0 ? "0" : x >= 1 ? "100" : String(min(99, max(1, Int((x * 100).rounded()))))
    }
    /// Coverage against the report's 70 % (the "only … % has data" note).
    static func coverage(_ x: Double, locale: Locale? = nil) -> String { format(x, { $0 >= Goal.minCoverage }, locale) }
}

/// The panel card's pump motion (docs/54 G7; Android `CardMotion`'s pump part), paint only: the card is drawn as it is
/// now, with what changed moving there from `from` (the pump card before the change) as `t` goes 0 → 1 (the panel's
/// spring, `Glide`): the active-insulin number counts and the fill and the point ease with it; a state slot whose end
/// appeared or went morphs between ring and square; a slot entering grows in, one leaving shrinks away where it was,
/// the slots that stay slide to their new place. The renderer decides the layout of both ends exactly as it always
/// does; `t` only blends them.
public struct CardMotion: Sendable, Equatable {
    public var from: PumpCard?
    public var t: Double

    public init(from: PumpCard?, t: Double) {
        self.from = from
        self.t = min(max(t, 0), 1)
    }

    /// `a` → `b` at `t` (either missing: `b`).
    func mix(_ a: Double?, _ b: Double?) -> Double? {
        guard let a, let b else { return b }
        return a + (b - a) * t
    }
}

/// What a whole glucose card shows: value header and/or chart, the metrics beside the glucose (main first) with the
/// temporary ones (`MetricPlaces`) and the status badge under the value (`badge`).
struct CardStyle {
    var graph: GraphStyle? = GraphStyle()
    /// The person's metrics by rank, at most three; with `byPump` the ones for a card without active insulin.
    var rings: [RingSpec] = [RingSpec(window: 86400), RingSpec(window: 7 * 86400)]
    /// The person chose no metrics: with a pump that sends active insulin it goes first (`metrics`).
    var byPump = false
    var value = true
    /// The last treatment shows beside the glucose while it is recent (`graph.last`; how long: `CardAlerts.last`).
    var last = false
    /// *Metrics shown*: at most this many beside the glucose, temporary ones included; room decides the rest.
    var maxSlots = Slots.maxCount
    /// *Make them smaller* when they don't fit (`graph.metricsFit`, `MetricRoom`); false = fewer.
    var smaller = false
    /// *Main metric* on the left, beside the glucose, the others to its right (`graph.metricsSide`).
    var mainLeft = false
    /// *Temporary metrics* before the main one (`graph.temporaryPlace`).
    var temporaryBefore = false
    /// The pump's statuses that show beside the glucose (`pump.statusMetrics`); insulin stopped always does.
    var pumpStatuses = Set(PumpLook.statuses)
    /// The metrics' share of the row beside the glucose (the settings' pictures give them more).
    var slotShare = MetricRoom.share
    var badge = true
    /// The sensor life badge beside the arrow and the countdown ring over the main ring (nil = nothing known).
    var sensor: SensorInfo? = nil
    /// LibreView's maintenance (`CardData.pause`): the value's place and the age pill say it once no reading has come
    /// for 20 min.
    var pause: CardPause? = nil
    /// The countdown window: the ring shows in the sensor's last N hours (`countdownHours`, 1–24, default 8).
    var countdownHours = SensorLife.defaultCountdownHours
    /// The sensor's time left on this card (`GraphConfig.sensorTime`); warm-up and ended show regardless. No default:
    /// every place passes its own setting.
    var sensorTime: Bool
    /// The ranges the value's colour and the slots count in: the user's (`GraphConfig.cardStyle` sets them), also on a
    /// card without a chart (the value widget used the built-in 180 after the high bound moved, 2026-10-21). No
    /// default, like `sensorTime`: every place passes the user's (#83).
    var bands: Bands
    /// The unit every number of the card is written in (the user's setting): the value, the chart's range labels,
    /// the spoken sentence (contracts/settings/units.json).
    var unit: GlucoseUnit = .mgdl
    /// The colour the card is drawn on when its surface paints it itself (Android's colourised glucose notification: its
    /// range colour); nil = the palette's own surface. Every pill keeps its contrast there (`PillContrast`).
    var ground: CGColor? = nil
    /// The place around the card already says the value's range in words (a title that names the level alert): no
    /// range word under the value (#26 is met there), the status pill stays.
    var rangeSaid = false
    /// What to do now is said in words even where the number gives a little of its size for them (never under `GlucoseCard.pillKeep`):
    /// the watch's small first page.
    var pillSays = false
    /// How the trend arrow is drawn (`GraphConfig.arrows`).
    var arrows: ArrowStyle = .turning
    /// The language the card's words are drawn in (the pill, the slots' periods, the value's place); the chart's are
    /// `graph.words`, set together by `speaking`.
    var words: CardWords = .en
    /// A pump card's active insulin and state (`CardData.pump`): the shape takes the main slot; nil = no pump.
    var pump: PumpCard? = nil
    /// The shape's body (`pump.shape`, Settings › Pump › Shape).
    var pumpShape: PumpShapeKind = .drop
    /// *Scale*: what the shape's darkest colour and longest tip mean (`pump.scaleAuto`).
    var pumpScale = PumpScale()
    /// Her names for the modes (`pump.modeNames`): a slot shows hers instead of her system's word.
    var pumpModeNames: [OverrideKind: String] = [:]
    /// The panel's pump motion while it runs (`CardMotion`, paint only); nil = drawn still (every other surface,
    /// reduced motion).
    var motion: CardMotion? = nil

    /// The card's metrics by rank for its pump: the person's, or the defaults by the pump (`byPump`).
    var metrics: [RingSpec] {
        Array(((byPump && pump?.sendsIob == true ? [.insulin] : []) + rings).prefix(Slots.metricCount))
    }

    /// This style drawing its words (the card's and its chart's) in `w`.
    func speaking(_ w: CardWords) -> CardStyle {
        var s = self
        s.words = w
        s.graph?.words = w
        return s
    }
}

/// Everything the graph settings decide (UserDefaults on the Mac; the widget gets it in its snapshot).
public struct GraphConfig: Codable, Equatable, Sendable {
    public var bands = Bands()
    public var hours = 12
    /// The main, second and third metric (`graph.slots`); nil = not chosen: by the pump (`metrics`).
    public var slots: [RingSpec]? = nil
    /// *Metrics shown* on this place's cards, 0 to 3 (`metricsCount`; the widgets' own: `placeMetricsWidget`).
    public var metricsShown = 3
    /// *Make them smaller* when the metrics don't fit (`graph.metricsFit`): this Mac's own.
    public var metricsSmaller = false
    /// The main metric beside the glucose, the others to its right (`graph.metricsSide`).
    public var mainLeft = false
    /// The temporary metrics before the main one (`graph.temporaryPlace`).
    public var temporaryBefore = false
    public var ringRange: TirRange = .inRange
    public var ringOrder: [Band] = DEFAULT_RING_ORDER
    public var side = true
    /// The crown over the 100 % beside the chart; the rings' rewards (laurel, flowers, crown).
    public var columnCrown = true, ringMarks = true
    /// Extra horizontal lines on the chart, mg/dL (100 by default; the user adds and removes them).
    public var lines = GraphConfig.defaultLines
    /// Hours between the vertical lines at least (`SettingsSpec.gridHours`; small charts space them further apart), 0 = none.
    public var gridHours = 1
    /// The last treatment beside the glucose (on by default) and how long it shows.
    public var lastOn = true
    public var lastShown = LastShown()
    /// The sensor countdown ring's window, hours (`SettingsSpec.countdownHours`; Android: the Sensor settings).
    public var countdownHours = SensorLife.defaultCountdownHours
    /// The sensor's time left on this place's cards (`sensorTime`; the widgets' own: `widgetSensorTime`).
    public var sensorTime = true
    /// The graph's other parts on this place's cards, each with its switch (`graph.iob`, `pump.line`, `graph.setTime`,
    /// `graph.reservoir`, `graph.battery`).
    public var iobGraph = true, pumpLine = true, setTime = true, reservoir = true, battery = true
    /// Per treatment kind: the point, the mute line, the amount and the time label on the chart (carbs: the point only).
    public var marks = MarkShow.defaults
    /// *Same as your pump* / *Same as your sensor's app* (`glucose.trendSame`, mirrored): while on, the two below wait.
    public var trendSame = TrendSame.auto
    /// *How the trend is calculated* (`glucose.trend`, mirrored), the person's choice; every arrow uses `usedTrend`.
    public var trend = TrendSetting.ownStandard
    /// *How the arrow looks* (`graph.arrowStyle`, mirrored, #295), the person's choice; every surface draws `drawnArrows`.
    public var arrows = ArrowStyle.standard
    /// The readings come from a pump that sends its own arrow (`PumpArrows`, #289): not a setting, the source's; set by
    /// `AppModel`.
    public var pumpArrows = false
    /// Where every arrow takes the trend from (contracts/trend). Read by the one place that works the trend out
    /// (`AppModel`), not by the renderer.
    public var usedTrend: TrendUse { trendSame.use(trend, pump: pumpArrows) }
    /// The look every surface draws.
    public var drawnArrows: ArrowStyle { trendSame.isOn(pump: pumpArrows) ? .same(pump: pumpArrows) : arrows }
    /// The pump's settings (`pump.*`): the shape, the rate and its scale, the time left's formats, the mode names, the line.
    public var pump = PumpLook()

    /// The three metrics by rank: the person's, else the defaults with or without a pump that sends active insulin.
    public func metrics(sendsIob: Bool) -> [RingSpec] {
        slots ?? (sendsIob ? GraphConfig.pumpSlots : GraphConfig.defaultSlots)
    }
    /// The card style of a surface with a value: the metrics (the ring settings applied) and the pump's look.
    func cardStyle(graph g: GraphStyle?) -> CardStyle {
        var st = CardStyle(
            graph: g,
            rings: (slots ?? GraphConfig.defaultSlots).map {
                var r = $0
                r.range = ringRange
                r.order = ringOrder
                r.marks = ringMarks
                return r
            },
            byPump: slots == nil, value: true, last: lastOn, maxSlots: min(max(metricsShown, 0), Slots.maxCount),
            smaller: metricsSmaller, mainLeft: mainLeft, temporaryBefore: temporaryBefore, pumpStatuses: pump.statuses,
            countdownHours: countdownHours, sensorTime: sensorTime, bands: bands)
        st.pumpShape = pump.shape
        st.pumpScale = pump.scale
        st.pumpModeNames = pump.modeNames
        return st
    }

    static let defaultLines = [100]

    /// Without a pump that sends active insulin: the last week, month and day as time in range (#282, #315).
    public static let defaultSlots = [
        RingSpec(window: 7 * 86400, faded: false), RingSpec(window: 30 * 86400), RingSpec(window: 86400),
    ]
    /// With one: active insulin, the last week and month (`CardStyle.metrics` makes the same list).
    public static let pumpSlots = [RingSpec.insulin] + defaultSlots.prefix(2)

    func graphStyle(hours h: Int? = nil) -> GraphStyle {
        // the controller phone shows only when low: with the battery it belongs to
        let parts: [(Bool, Set<PartKind>)] = [
            (setTime, [.site]), (reservoir, [.insulin]), (battery, [.battery, .controller]),
        ]
        return GraphStyle(
            window: TimeInterval((h ?? hours) * 3600), bands: bands, side: side, crown: columnCrown, lines: lines,
            gridHours: gridHours, marks: marks, pumpArea: iobGraph, pumpLine: pumpLine ? pump.line : [],
            pumpBands: pump.bands, pumpParts: parts.reduce(into: []) { if $1.0 { $0.formUnion($1.1) } },
            pumpReservoir: pump.reservoir, pumpBattery: pump.battery)
    }
    public init() {}
}
