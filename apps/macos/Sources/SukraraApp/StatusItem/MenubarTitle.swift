// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// The title's inks on the menu bar: a value out of range in its range's colour on the card (#257, the owner: the menu
/// bar's 276 wasn't the card's colour; Android's status bar takes the card's too), grey when stale or warming up, each
/// with at least `minContrast` (WCAG 4.5:1, 13 pt text) on the bar it's drawn on (#8). A card colour that reads at
/// that on every bar of its appearance is used as it is; one that doesn't is taken towards black on a light bar
/// (towards white on a dark one) just far enough: the same hue, a deeper or paler shade. The status item picks the ink
/// from the button's appearance when it draws (`StatusItemController.color`). `lightBars` / `darkBars` are the
/// lightest and darkest a bar of that appearance gets, plain or over a wallpaper (grey levels, 0–1).
enum MenubarInk {
    typealias RGB = (r: Double, g: Double, b: Double)
    static let minContrast = 4.5
    static let lightBars: [Double] = [1.0, 0.85]
    static let darkBars: [Double] = [0.0, 0.12, 0.2]

    /// The ink (sRGB, 0–1) of `tint` on a light or dark bar; nil = the bar's own ink (in range).
    static func rgb(_ tint: MenubarTitle.Tint, dark: Bool) -> RGB? {
        switch tint {
        case .plain: nil
        case .range(let r): readable(card(r, dark: dark), dark: dark)
        case .grey: dark ? (0.659, 0.659, 0.659) : (0.373, 0.373, 0.373)
        }
    }

    /// `r`'s colour on the card of that appearance (sRGB).
    static func card(_ r: RangeState, dark: Bool) -> RGB {
        let c =
            r.color(dark: dark).converted(
                to: CGColorSpace(name: CGColorSpace.sRGB)!, intent: .defaultIntent, options: nil)?
            .components ?? [0, 0, 0]
        return (Double(c[0]), Double(c[1]), Double(c[2]))
    }

    /// `c`, or the nearest shade of it towards black (light bars) / white (dark bars) in 1 % steps, that reads at
    /// `minContrast` on every bar of that appearance.
    static func readable(_ c: RGB, dark: Bool) -> RGB {
        let bars = dark ? darkBars : lightBars
        for step in 0...100 {
            let t = Double(step) / 100
            let m: RGB =
                dark
                ? (c.r + (1 - c.r) * t, c.g + (1 - c.g) * t, c.b + (1 - c.b) * t)
                : (c.r * (1 - t), c.g * (1 - t), c.b * (1 - t))
            if bars.allSatisfy({ contrast(m, ($0, $0, $0)) >= minContrast }) { return m }
        }
        return dark ? (1, 1, 1) : (0, 0, 0)
    }

    /// WCAG relative luminance of an sRGB colour.
    static func luminance(_ c: (r: Double, g: Double, b: Double)) -> Double {
        func lin(_ v: Double) -> Double { v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(c.r) + 0.7152 * lin(c.g) + 0.0722 * lin(c.b)
    }

    /// WCAG contrast ratio of two sRGB colours (1…21).
    static func contrast(_ a: (r: Double, g: Double, b: Double), _ b: (r: Double, g: Double, b: Double)) -> Double {
        let (la, lb) = (luminance(a), luminance(b))
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
}

/// How the status item looks (Settings › General › Menu bar; schema `statusbar.macValue`, `statusbar.macColor`,
/// `statusbar.macTrend`): the value as text or a pill, coloured by range or not, the trend as the arrow or a sparkline.
struct MenubarStyle: Equatable, Sendable {
    enum Value: String, CaseIterable, Sendable {
        /// Text, and a pill when very low or very high (#258, the owner: urgent low and very high; low and high stay
        /// text).
        case mixed
        case text
        case pill
    }

    /// The pill's corners (#258, the owner: "none, like now and fully round. by default fully round").
    enum Corners: String, CaseIterable, Sendable {
        case square, rounded
        /// A capsule: the ends are half circles.
        case round
    }

    /// What goes beside the value, in the Settings order (the default first). The arrow is the value's companion, always
    /// right after it (the owner: "when there's an arrow and a value, they should always go side to side"); the
    /// sparkline (Sukrara Aura's, #219) goes to the left or the right of the value and its arrow (the owner: "choose if
    /// the sparkline is at the left of the value or at the right"). Every layout is a valid one: no builder to get wrong.
    enum Trend: String, CaseIterable, Sendable {
        /// Value, arrow, sparkline (the default: "arrow and trendline by default").
        case arrowSparkRight
        /// Sparkline, value, arrow.
        case arrowSparkLeft
        case arrow
        /// Value, sparkline (with its ray: the trend's angle).
        case sparkRight
        /// Sparkline, value.
        case sparkLeft

        enum Side { case left, right }

        var arrow: Bool { self == .arrowSparkRight || self == .arrowSparkLeft || self == .arrow }

        var spark: Side? {
            switch self {
            case .arrowSparkRight, .sparkRight: .right
            case .arrowSparkLeft, .sparkLeft: .left
            case .arrow: nil
            }
        }
    }

    var value = Value.mixed
    var corners = Corners.round
    var color = true
    var trend = Trend.arrowSparkRight
    /// Active insulin after the value and its trend (`pump.iobBeside`, "124 2.4u"; docs/50 "the Mac menu bar").
    var pumpIob = false

    init(
        value: Value = .mixed, corners: Corners = .round, color: Bool = true, trend: Trend = .arrowSparkRight,
        pumpIob: Bool = false
    ) {
        self.value = value
        self.corners = corners
        self.color = color
        self.trend = trend
        self.pumpIob = pumpIob
    }

    /// The stored choices (unknown values read as the default).
    init(store: SettingsStoring) {
        value = Value(rawValue: store.value(MacSettings.menubarValue)) ?? .mixed
        corners = Corners(rawValue: store.value(MacSettings.menubarPillCorners)) ?? .round
        color = store.value(MacSettings.menubarColor)
        trend = Trend(rawValue: store.value(MacSettings.menubarTrend)) ?? .arrowSparkRight
        pumpIob = BarText(stored: store.value(MacSettings.menubarPumpIob)).insulin
    }

    /// The ranges the mixed style shows as a pill: the urgent ones.
    static let pillRanges: Set<RangeState> = [.veryLow, .veryHigh, .extremelyHigh]

    /// Whether a current value in `range` (nil = in range) is a pill.
    func pill(_ range: RangeState?) -> Bool {
        switch value {
        case .text: false
        case .pill: true
        case .mixed: range.map(Self.pillRanges.contains) ?? false
        }
    }
}

/// What the status item shows: the value's decision from the one renderer (`GlucoseCard.face`, surface
/// `.menubarTitle`: value, strike when stale, the trend, warm-up / ended / no readings), its range colour
/// (`GlucoseCard.range`), the mute bell and the tooltip. It adds no freshness or value logic of its own.
struct MenubarTitle: Equatable {
    /// The picture beside (or instead of) the value.
    enum Mark: Equatable {
        /// THE card arrow in the *Arrow style* (`GlucoseCard.trendImage`): at the trend's angle, doubled with its band,
        /// or the band's stacked arrows (none when steady; the mark keeps its room so the title doesn't shift).
        case arrow(rate: Double, band: Int, arrows: ArrowStyle = .turning)
        /// The "no trend" ring (a value without a rate).
        case ring
        /// An SF Symbol instead of a value (no readings for 20 min, the sensor ended), or beside the warm-up's time left.
        case symbol(String)
        case none
    }

    /// The value's ink (its colours on each bar: `MenubarInk`).
    enum Tint: Equatable {
        /// The menu bar's own ink (in range).
        case plain
        /// Out of range: that range's colour on the card.
        case range(RangeState)
        /// Secondary: a stale value, the warm-up's time left.
        case grey
    }

    /// The whole title as text ("112 ↘", "Warming up 42m", "—"): tests and places that can only write text.
    var text: String
    /// What the status item writes beside the mark: "112", "42m", or "" when a symbol stands alone.
    var value: String
    var mark: Mark
    var tint: Tint
    /// Struck through and dimmed: the reading is stale (5–20 min old).
    var strike: Bool
    /// The value cut out of a filled pill (`MenubarStyle.pill`): a current value only, never a struck one.
    var pill = false
    /// The pill's corners.
    var corners = MenubarStyle.Corners.round
    /// The sparkline of the last hours (`GlucoseCard.sparkline`; without its ray beside the arrow, which says it).
    var spark: MenubarSpark?
    /// The sparkline goes before the value (`Trend.Side.left`), else after the value and its arrow.
    var sparkLeft = false
    /// Active insulin after the value, its arrow and sparkline (`MenubarStyle.pumpIob`, `GlucoseCard.pumpGlance`):
    /// "2.4u" in the bar's own ink, struck while the pump data is old, nil with none (off, no pump, lost data).
    var iob: String?
    /// `iob` is old: struck through.
    var iobStruck = false
    /// The bell with a slash: Mute all or a side's mute is on (the panel says which and until when).
    var muted: Bool
    /// The VoiceOver sentence: the renderer's value sentence, then the mute.
    var accessibilityLabel: String
    /// The hover text: when the reading is from (or since when none came), the warm-up's end, the sensor's end, the
    /// Mute all countdown, and how long the sensor is past its end.
    var tooltip: String

    /// The range in the Mac's language ("Low", "Baja").
    static func word(_ r: RangeState) -> String {
        switch r {
        case .veryLow: L10n.t("Very low")
        case .low: L10n.t("Low")
        case .high: L10n.t("High")
        case .veryHigh: L10n.t("Very high")
        case .extremelyHigh: L10n.t("Extremely high")
        }
    }

    static let endedSymbol = "flag.checkered"
    /// Beside a warming-up sensor's time left, so "42m" never reads as a value (#27).
    static let warmupSymbol = "hourglass"

    static func of(
        look: GlucoseLook, data: CardData? = nil, config: GraphConfig = GraphConfig(), style: MenubarStyle = .init(),
        spoken: String, alerts: AlertUIState, reason: String?
    ) -> MenubarTitle {
        let muted =
            alerts.muteAllUntil != nil
            || alerts.quiets.contains { q in
                if case .sideMuted = q.quiet { return true }
                return false
            }
        let now = data.map { Date(timeIntervalSince1970: $0.now) } ?? Date()
        let latest = data?.readings.max { $0.t < $1.t }
        let readAt = latest.map { Clock.time(Date(timeIntervalSince1970: $0.t)) }
        var text: String
        var value: String
        var mark = Mark.none
        var tint = Tint.plain
        var pill = false
        var spark: MenubarSpark?
        var sparkLeft = false
        var tooltip = "Sukrara"
        var iob: String?
        var iobStruck = false
        var label = reason.map { look.state == .value ? spoken : $0 } ?? spoken
        switch look.state {
        case .value:
            value = look.text ?? GlucoseCard.noValueText
            text = [value, look.arrowText].compactMap { $0 }.joined(separator: " ")
            switch look.trend {
            case .arrow:
                if let rate = look.rate, let band = look.band {
                    mark = .arrow(rate: rate, band: band, arrows: config.drawnArrows)
                } else {
                    mark = .ring
                }
            case .noTrend: mark = .ring
            case nil: mark = .none
            }
            if !style.trend.arrow { mark = .none }
            if let side = style.trend.spark, let data, look.trend != nil {
                spark = MenubarSpark(data, config: config, rate: look.trend == .arrow ? look.rate : nil)
                spark?.ray = !style.trend.arrow
                sparkLeft = side == .left
            }
            // the range in words in the tooltip (#26: never by colour alone; VoiceOver's sentence says it too)
            let range = look.strike ? nil : data.flatMap { GlucoseCard.range($0, config: config) }
            if look.strike {
                tint = .grey
            } else if let range, style.color {
                tint = .range(range)
            }
            pill = !look.strike && style.pill(range)
            if let readAt {
                tooltip =
                    if let range {
                        L10n.t("Sukrara · \(Self.word(range)) · reading at \(readAt)")
                    } else {
                        L10n.t("Sukrara · reading at \(readAt)")
                    }
            }
            // its last value once the sensor has ended (#3): the tooltip says so, as the card's pill
            if look.ended { tooltip = L10n.t("Sensor ended — replace sensor") }
            // active insulin beside it when chosen: as the card's pump has it, struck when old, gone when lost
            if style.pumpIob, let g = GlucoseCard.pumpGlance(data?.pump, now: Int64(now.timeIntervalSince1970)),
                let beside = g.beside
            {
                iob = beside
                iobStruck = g.struck
                text += " " + beside
                label += ". " + g.spoken
            }
        case .warmingUp:
            let waiting = data?.sensor.map { now.timeIntervalSince1970 >= $0.warmupEnd } ?? false
            value = waiting ? L10n.t("Almost ready") : look.warmup ?? ""
            text = L10n.t("Warming up") + (look.warmup.map { " \($0)" } ?? "")
            mark = .symbol(warmupSymbol)
            tint = .grey
            if let s = data?.sensor {
                tooltip =
                    now.timeIntervalSince1970 >= s.warmupEnd
                    ? L10n.t("Sukrara · waiting for the first reading")
                    : L10n.t("Sukrara · ready at \(Clock.time(Date(timeIntervalSince1970: s.warmupEnd)))")
            }
        case .ended:
            value = ""
            text = L10n.t("Sensor ended")
            mark = .symbol(endedSymbol)
            tooltip = L10n.t("Sensor ended — replace sensor")
            label = tooltip
        case .noReadings:
            value = ""
            text = GlucoseCard.noValueText
            mark = .symbol(GlucoseCard.noReadingsSymbol)
            if let readAt, data?.sameNumber == true {
                // the source shows its number still: the sentence is the card's (`spoken`)
                tooltip = L10n.t("Sukrara · same number since \(readAt)")
            } else if let readAt {
                tooltip = L10n.t("Sukrara · no reading since \(readAt)")
                if reason == nil { label = L10n.t("Glucose: no reading since \(readAt)") }
            }
        case .none:
            value = GlucoseCard.noValueText
            text = GlucoseCard.noValueText
            if let reason { tooltip = reason }
        }
        if let until = alerts.muteAllUntil, let line = MuteCopy.allLine(until: until, now: now) {
            tooltip += " · " + line
            label += ". " + line
        } else if muted {
            label += ". " + L10n.t("Alerts muted")
        }
        // past its end and still sending (#343): the value as any other, and a line of the tooltip of its own
        if look.pastEnd, let data, let since = data.sensor?.pastEnd(latest: data.latest?.t, now: data.now) {
            tooltip += "\n" + L10n.t("Sensor \(since) past its end. Readings can stop at any moment.")
        }
        return MenubarTitle(
            text: text, value: value, mark: mark, tint: tint, strike: look.strike, pill: pill,
            corners: style.corners, spark: spark, sparkLeft: sparkLeft, iob: iob, iobStruck: iobStruck, muted: muted,
            accessibilityLabel: label, tooltip: tooltip)
    }
}

/// What the menu bar's sparkline draws: the last 3 hours of readings (and 5 min more), the moment it's drawn for, the
/// range's limits and the trend's rate (nil = no trend: no ray, a hollow dot). Only what the line shows, so the title
/// changes only when the line does.
struct MenubarSpark: Equatable {
    var readings: [GraphReading]
    var now: TimeInterval
    var bands: Bands
    var rate: Double?
    /// The short ray at the trend's angle (off beside the arrow).
    var ray = true

    init(readings: [GraphReading], now: TimeInterval, bands: Bands, rate: Double?) {
        self.readings = readings
        self.now = now
        self.bands = bands
        self.rate = rate
    }

    init(_ data: CardData, config: GraphConfig, rate: Double?) {
        let newest = data.latest?.t ?? data.now
        self.init(
            readings: data.readings.filter { newest - $0.t <= 185 * 60 }, now: data.now, bands: config.bands,
            rate: rate)
    }
}

extension MenubarTitle {
    /// A made-up reading of `mgdl` a minute ago with the last 3 hours leading to it (Sukrara Aura's made-up hours,
    /// SPEC §3), as the status item would show it in `style`: Settings › General › Menu bar's previews.
    static func sample(
        _ mgdl: Int, rate: Double, unit: GlucoseUnit, style: MenubarStyle, config: GraphConfig = GraphConfig(),
        now: Date = Date()
    ) -> MenubarTitle {
        let t = now.timeIntervalSince1970 - 60
        let g = Double(mgdl)
        let band = TrendRate.plainBand(rate)
        let readings = stride(from: 180.0, through: 0, by: -5).map { k in
            let v = g - 40 * rate * (1 - exp(-k / 40)) + 24 * pow(1 - exp(-k / 45), 2) * sin(k / 28 + 0.6)
            return GraphReading(t: t - k * 60, v: k == 0 ? g : min(400, max(40, v)), rate: rate, band: band)
        }
        let data = CardData(readings: readings, now: now.timeIntervalSince1970)
        return of(
            look: GlucoseCard.face(data, unit: unit, surface: .menubarTitle), data: data, config: config,
            style: style, spoken: "", alerts: .idle, reason: nil)
    }
}
