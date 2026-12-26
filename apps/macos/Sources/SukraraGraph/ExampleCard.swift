// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Synchronization

/// The settings panes' example (#315, docs/SETTINGS.md "Previews are real"): a made-up day drawn by the renderer itself
/// (surface `settings-example`) with the person's own settings, so a pane shows what each of its choices does whatever
/// their card has now: every pump status once in the last 12 h, a sensor, a set, the reservoir and the battery. The same
/// day as Android's `ExampleCard`.
public enum ExampleCard {
    /// How long a treatment of the example quiets the alerts (nil = it doesn't): the person's own rules, so no picture says
    /// a length they didn't set.
    public struct Quiet: Equatable, Sendable {
        public var rapid, carbs: TimeInterval?

        public init(rapid: TimeInterval? = nil, carbs: TimeInterval? = nil) {
            self.rapid = rapid
            self.carbs = carbs
        }

        func end(_ m: GraphMark) -> TimeInterval? {
            switch m.k {
            case "rapid": rapid.map { m.t + $0 }
            case "carbs": carbs.map { m.t + $0 }
            default: nil
            }
        }
    }

    /// What the day ends with.
    public enum Moment: Sendable {
        /// Nothing temporary.
        case calm
        /// The pump's insulin suspended 20 min ago.
        case suspended
        /// A treatment logged 38 min ago: insulin and carbs, or carbs alone for a pump user.
        case treated
        /// Every kind of treatment along the day (`marks`).
        case marks
    }

    /// One picture of the example. `pump`: with a pump that sends its active insulin.
    public enum Picture: Equatable, Sendable {
        /// The whole card, as the menu bar's panel shows it.
        case card(pump: Bool, Moment = .calm)
        /// The glucose and what stands beside it; `all`: with room for every metric, else as on the panel's card.
        case header(pump: Bool, Moment = .calm, all: Bool = true)
        /// One metric alone; `rank` (0 = the main one): drawn as dimmed as the card dims it there.
        case metric(RingSpec, rank: Int = 0)
        /// One of the pump's statuses alone; `name` = the pump's word for it.
        case status(OverrideKind, name: String? = nil)
        /// The last treatment alone; `pump`: carbs, else insulin and carbs.
        case lastLogged(pump: Bool)

        /// The picture's own size, pt: the pane draws it at the width it has, everything in proportion.
        public var size: CGSize {
            switch self {
            case .card: CGSize(width: 340, height: 196)
            case .header(_, _, let all): all ? CGSize(width: 500, height: 74) : CGSize(width: 340, height: 67)
            case .metric, .status, .lastLogged: CGSize(width: 64, height: 64)
            }
        }

        /// The room around it for what the card draws past its edges.
        var overflow: CGFloat {
            switch self {
            case .card, .header: GlucoseCard.overflowRoom
            case .metric, .status, .lastLogged: 0
            }
        }

        var part: CardPart {
            switch self {
            case .card: .all
            case .header: .header
            case .metric, .status, .lastLogged: .slots
            }
        }
    }

    /// `p` drawn with `config`'s settings at `scale` px per point of its own size, `overflow` (returned) around it on
    /// every side. `own` = the person's data instead of the example's. `ground` = the colour it stands on. `contrast`:
    /// the Mac's *Increase contrast*.
    public static func image(
        _ p: Picture, surface: CardSurface, config: GraphConfig, own: CardData? = nil, unit: GlucoseUnit, dark: Bool,
        contrast: Bool = false, ground: CGColor? = nil, scale: CGFloat, quiet: Quiet, words: CardWords = .current
    ) -> (image: CGImage, overflow: CGFloat)? {
        let size = p.size, room = p.overflow
        let pw = Int(((size.width + 2 * room) * scale).rounded()),
            ph = Int(((size.height + 2 * room) * scale).rounded())
        guard
            let ctx = CGContext(
                data: nil, width: max(pw, 1), height: max(ph, 1), bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.translateBy(x: 0, y: CGFloat(ph))
        ctx.scaleBy(x: scale, y: -scale)
        ctx.translateBy(x: room, y: room)
        _ = draw(
            ctx, p, surface: surface, config: config, own: own, unit: unit, dark: dark, contrast: contrast,
            ground: ground, quiet: quiet, words: words)
        return ctx.makeImage().map { ($0, room) }
    }

    /// `p` into `ctx` (y-down, points), with what it laid out.
    static func draw(
        _ ctx: CGContext, _ p: Picture, surface: CardSurface, config: GraphConfig, own: CardData? = nil,
        unit: GlucoseUnit = .mgdl, dark: Bool = false, contrast: Bool = false, ground: CGColor? = nil,
        quiet: Quiet, words: CardWords = .en
    ) -> CardLayout {
        let data = own ?? data(p, quiet: quiet, words: words)
        var st = style(p, surface: surface, config: config, data: data, unit: unit, words: words)
        st.ground = ground
        let pal = palette(dark: dark, contrast: contrast)
        let dim: CGFloat =
            if case .metric(let spec, let rank) = p { Slots.emphasis(rank, spec) } else { 1 }
        ctx.saveGState()
        defer { ctx.restoreGState() }
        if dim < 1 {
            ctx.setAlpha(dim)
            ctx.beginTransparencyLayer(auxiliaryInfo: nil)
        }
        defer { if dim < 1 { ctx.endTransparencyLayer() } }
        return GlucoseCard.draw(
            ctx, size: p.size, readings: own == nil ? shown(config) : data.readings, marks: data.marks, now: data.now,
            st, pal, surface: surface, part: p.part, metricsOf: own == nil ? metrics : data.metrics,
            alerts: data.alerts)
    }

    /// The readings the example's graph draws; the metrics count the rest (`metrics`).
    private static func shown(_ config: GraphConfig) -> [GraphReading] {
        Array(readings.suffix((config.hours + 1) * 12))
    }

    /// The example's numbers by window and ranges: a page draws the same few again and again.
    private static func metrics(_ spec: RingSpec, _ bands: Bands) -> GlucoseMetrics {
        let key = MetricsKey(
            window: spec.window, bands: [bands.veryLow, bands.low, bands.tight, bands.high, bands.veryHigh])
        if let known = counted.withLock({ $0[key] }) { return known }
        let end = TimeInterval(now)
        let m = GlucoseMetrics.of(readings, from: end - spec.window, to: end, bands: bands)
        counted.withLock { $0[key] = m }
        return m
    }

    private struct MetricsKey: Hashable {
        let window: TimeInterval
        let bands: [Int]
    }

    private static let counted = Mutex<[MetricsKey: GlucoseMetrics]>([:])

    /// The card's own inks on white; on the window's dark grey the panel's, whose grid is stronger.
    private static func palette(dark: Bool, contrast: Bool) -> GraphPalette {
        let p = GraphPalette.of(dark: dark)
        return dark || contrast ? p.onModule(contrast: contrast) : p
    }

    /// What VoiceOver says of `p`'s card.
    public static func describe(
        _ p: Picture, surface: CardSurface, config: GraphConfig, own: CardData? = nil, unit: GlucoseUnit,
        quiet: Quiet, words: CardWords = .current
    ) -> String {
        let data = own ?? data(p, quiet: quiet, words: words)
        return A11y.card(
            data, unit: unit, surface: surface,
            style: style(p, surface: surface, config: config, data: data, unit: unit, words: words), words: words)
    }

    /// How many of the three metrics the panel's card has room for with `config`, *Metrics shown* aside.
    public static func fits(_ config: GraphConfig, pump: Bool, surface: CardSurface) -> Int {
        var all = config
        all.metricsShown = Slots.maxCount
        guard
            let ctx = CGContext(
                data: nil, width: 1, height: 1, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return Slots.maxCount }
        // no treatment shows here
        return draw(ctx, .header(pump: pump, all: false), surface: surface, config: all, quiet: Quiet())
            .all("slot").count
    }

    private static func style(
        _ p: Picture, surface: CardSurface, config: GraphConfig, data: CardData, unit: GlucoseUnit, words: CardWords
    ) -> CardStyle {
        var st = surface.style(config, sensor: data.sensor, pause: data.pause, pump: data.pump, words: words)
        st.unit = unit
        func one(_ rings: [RingSpec]) {
            st.graph = nil
            st.rings = rings
            st.byPump = false
            st.last = false
            st.maxSlots = 1
            st.pumpStatuses = Set(PumpLook.statuses)
        }
        switch p {
        case .card: break
        case .header(_, let moment, let all):
            // in a picture about order and number the rewards only take room
            for i in st.rings.indices { st.rings[i].marks = false }
            guard all else { break }
            st.pumpStatuses = Set(PumpLook.statuses)
            st.last = true
            st.slotShare = allShare
            // a place more, for the temporary one
            if moment != .calm { st.maxSlots += 1 }
        case .metric(var spec, _):
            spec.range = config.ringRange
            spec.order = config.ringOrder
            spec.marks = false
            one([spec])
        case .status: one([])
        case .lastLogged:
            one([])
            st.last = true
        }
        return st
    }

    /// The metrics' share of the row in a picture with room for every one.
    private static let allShare: CGFloat = 0.7

    // MARK: the made-up day

    /// The example's clock: 2025-10-27 19:00 UTC.
    static let now: Int64 = 1_761_591_600
    private static let min: Int64 = 60, hour: Int64 = 3600, day: Int64 = 86_400
    private static let midnight = now - 19 * hour

    static func data(_ p: Picture, quiet: Quiet, words: CardWords) -> CardData {
        let pump: PumpCard?
        var treated = false, marked = false, withPump = false
        switch p {
        case .card(let has, let moment), .header(let has, let moment, _):
            pump = has ? (moment == .suspended ? suspendedCard : pumpCard) : nil
            (treated, marked, withPump) = (moment == .treated, moment == .marks, has)
        case .metric(let spec, _): pump = spec.kind == .iob ? pumpCard : nil
        case .status(let kind, let name): pump = status(kind, name)
        case .lastLogged(let has): (pump, treated, withPump) = (nil, true, has)
        }
        var log = [dose("a", "rapid", 6.5, 5 * hour + 5 * min), dose("b", "carbs", 60, 5 * hour + 5 * min)]
        if treated {
            if !withPump { log.append(dose("c", "rapid", 4, 38 * min)) }
            log.append(dose("d", "carbs", 35, 38 * min))
        }
        if marked {
            log = marks.map { dose($0.kind, $0.kind, $0.amount, $0.agoS, $0.kind == "note" ? note(words) : "") }
        }
        var alerts = CardAlerts(
            muteEnds: Dictionary(uniqueKeysWithValues: log.compactMap { m in quiet.end(m).map { (m.id, $0) } }))
        if treated, let main = log.first(where: { $0.id == (withPump ? "d" : "c") }) {
            let carbs = withPump ? nil : log.first { $0.id == "d" }
            alerts.last = LastTreatment.Info(
                tr: main, until: quiet.end(main),
                carbs: carbs.map { LastTreatment.Companion(tr: $0, until: quiet.end($0)) })
        }
        return CardData(
            readings: readings, marks: log,
            sensor: SensorInfo(
                start: TimeInterval(now - 6 * day), end: TimeInterval(now + 9 * day),
                warmupEnd: TimeInterval(now - 6 * day + hour)),
            alerts: alerts, now: TimeInterval(now), pump: pump)
    }

    /// The example's day as a place of its own takes it (the Apple Watch's page on the iPhone).
    public static func snapshot(
        pump: Bool, config: GraphConfig, unit: GlucoseUnit, quiet: Quiet, words: CardWords = .current
    ) -> WidgetSnapshot {
        WidgetSnapshot(
            writtenAt: TimeInterval(now), data: data(.card(pump: pump), quiet: quiet, words: words), config: config,
            unit: unit
        ).light()
    }

    private static func dose(_ id: String, _ k: String, _ a: Double, _ ago: Int64, _ n: String = "") -> GraphMark {
        GraphMark(t: TimeInterval(now - ago), k: k, a: a, n: n, id: id)
    }

    /// A treatment of the example: its amount (0 for a note) and how long ago, s.
    public struct Mark: Sendable {
        public let kind: String
        public let amount: Double
        public let agoS: Int64
    }

    /// `Moment.marks`: one of each kind (`MarkShow.kindIds`).
    public static let marks = [
        Mark(kind: "rapid", amount: 6.5, agoS: 5 * hour + 5 * min),
        Mark(kind: "long", amount: 14, agoS: 10 * hour + 10 * min),
        Mark(kind: "carbs", amount: 35, agoS: hour + 20 * min),
        Mark(kind: "note", amount: 0, agoS: 2 * hour + 15 * min),
    ]

    /// What the example's note says.
    public static func note(_ words: CardWords = .current) -> String { words.language == "es" ? "Paseo" : "Walk" }

    /// How long ago `m` was, as the graph's label says it: "5h 5m".
    public static func ago(_ m: Mark, _ words: CardWords = .current) -> String {
        words.duration(TimeInterval(m.agoS))
    }

    private static func glucose(_ s: Double) -> Double {
        let t = s / 60
        func b(_ h: Double, _ m: Double, _ w: Double, _ a: Double) -> Double {
            a * exp(-pow((t - (h * 60 + m)) / w, 2))
        }
        return 112 + b(9, 5, 40, 82) + b(9, 50, 30, 20) - b(11, 30, 22, 46) + b(14, 55, 45, 92) + b(16, 0, 30, 18)
            - b(18, 10, 35, 14) + 3 * sin(t / 7) + 2 * sin(t / 13)
    }

    private static let today: [GraphReading] = (0...(19 * 12)).map { i in
        let s = Double(i) * 300
        return GraphReading(
            t: TimeInterval(midnight) + s, v: glucose(s).rounded(), rate: i == 19 * 12 ? 0.4 : nil)
    }

    /// 91 made-up days (the longest period a metric counts): today's curve, each earlier day stretched a little
    /// differently.
    private static let readings: [GraphReading] = {
        var out: [GraphReading] = []
        out.reserveCapacity(92 * 288)
        for k in stride(from: 91, through: 1, by: -1) {
            for i in 0..<288 {
                let x = Double(i)
                let base = i < today.count ? today[i].v : (112 + 10 * sin(x / 20)).rounded()
                let stretch = 1 + 0.22 * sin(Double(k) * 1.7) + 0.08 * sin(x / 31 + Double(k))
                let v = (110 + (base - 110) * (1 + stretch) * 0.75).rounded()
                out.append(
                    GraphReading(
                        t: TimeInterval(midnight - Int64(k) * day) + x * 300, v: Swift.min(Swift.max(v, 52), 290)))
            }
        }
        return out + today
    }()

    /// What the example's shape says: active insulin, what goes in (her average too), u/h, and her typical daily peak.
    public static let iob = PumpPreview.exampleIob
    public static let rate = PumpPreview.exampleRate
    public static let peak = PumpPreview.examplePeak

    /// The share of a dose still working `m` minutes after it (the exponential model: 150 min, its peak at 45).
    private static func left(_ m: Double) -> Double {
        let td = 150.0, tp = 45.0
        guard m > 0 else { return 1 }
        guard m < td else { return 0 }
        let tau = tp * (1 - tp / td) / (1 - 2 * tp / td)
        let a = 2 * tau / td
        let s = 1 / (1 - a + (1 + a) * exp(-td / tau))
        return 1 - s * (1 - a) * ((m * m / (tau * td * (1 - a)) - m / tau - 1) * exp(-m / tau) + 1)
    }

    /// The day's active insulin, every 5 min from 3 h before midnight: three meals' boluses over the automatic insulin
    /// the glucose asks for (Android `PumpDayScene`).
    private static let insulin: [IobPoint] = {
        func round(_ x: Double, _ step: Double) -> Double { (x / step).rounded() * step }
        let meals = [(8 * hour + 5 * min, 5.2), (13 * hour + 55 * min, 6.5), (18 * hour + 52 * min, 6.0)]
        let first = -3 * hour, times = Array(stride(from: first, through: 19 * hour, by: 300))
        var doses = meals
        for s in times {
            let ahead = glucose(Double(s + 25 * min))
            let off =
                (s >= 16 * hour + 40 * min && s < 17 * hour + 15 * min)
                || (s >= 12 * hour + 26 * min && s < 12 * hour + 34 * min)
            let target = s >= 16 * hour && s < 17 * hour + 45 * min
            let since = meals.filter { $0.0 <= s }.map { (s - $0.0) / min }.min() ?? 999
            let basal =
                off || ahead < 100
                ? 0 : Swift.min(Swift.max(0.45 + (ahead - 120) * 0.006, 0.3), 0.9) * (target ? 0.6 : 1)
            let more = since < 30 || off || target ? 0 : Swift.min(Swift.max((ahead - 150) * 0.0065, 0), 0.45)
            let bolus = round(more, 0.025)
            doses.append((s, round(basal / 12, 0.025) + (bolus >= 0.05 ? bolus : 0)))
        }
        return times.map { t in
            let sum = doses.reduce(0.0) { $1.0 <= t ? $0 + $1.1 * left(Double(t - $1.0) / 60) : $0 }
            return IobPoint(t: midnight + t, units: round(sum, 0.01))
        }
    }()

    /// The day's statuses, hours of the day: each once, well apart (*Basal at 0* shows once it is on the line).
    private static let statuses: [(FloorKind, Double, Double)] = [
        (.less, 9.3, 10.8), (.paused, 11.7, 12.4), (.stopped, 13.1, 13.6), (.holding, 13.85, 14.9),
        (.limited, 15.1, 16.3), (.manual, 17.0, 18.2),
    ]

    /// The example's set, reservoir and battery.
    static let parts = [
        PumpCard.Part(kind: .site, look: .set, days: 5),
        PumpCard.Part(kind: .insulin, units: 112, leftS: 2 * day + hour),
        PumpCard.Part(kind: .battery, pct: 80, leftS: 4 * day),
    ]

    private static let pumpCard: PumpCard = {
        func at(_ h: Double) -> Int64 { midnight + Int64(h * 3600) }
        return PumpCard(
            t: now, iob: insulin.last?.units, rate: rate, usual: rate,
            chart: PumpChart(
                iob: insulin,
                floor: statuses.map { FloorSegment(kind: $0.0, start: at($0.1), end: at($0.2), icon: true) },
                states: statuses.map { StateSpan(kind: $0.0, start: at($0.1), end: at($0.2)) }),
            parts: parts)
    }()

    /// A 780G suspends until a person resumes: no end, so a square with the time since.
    private static let suspended = PumpCard.State(.paused, since: now - 20 * min)

    // nothing goes in while it is suspended: the rate says 0 too
    private static let suspendedCard: PumpCard = {
        var c = pumpCard
        (c.states, c.rate, c.flow) = ([suspended], 0, .paused)
        return c
    }()

    private static func status(_ kind: OverrideKind, _ name: String?) -> PumpCard {
        var c = pumpCard
        c.sendsIob = false
        let state: PumpCard.State =
            switch kind {
            case .paused: suspended
            case .stopped: PumpCard.State(kind, since: now - 15 * min)
            case .limited: PumpCard.State(kind, since: now - 40 * min, end: now + 200 * min)
            case .manual: PumpCard.State(kind, since: now - 130 * min)
            case .less: PumpCard.State(kind, since: now - 90 * min, end: now + 75 * min, name: name, target: 150)
            case .more, .sleep: PumpCard.State(kind, since: now - 30 * min, end: now + 90 * min, name: name)
            default: PumpCard.State(kind)
            }
        c.states = [state]
        if kind == .bolus { c.bolus = PumpCard.Bolus(delivered: 3, programmed: 6.5) }
        if kind == .extended { c.extended = PumpCard.Extended(end: now + 80 * min, length: 2 * hour, units: 2.4) }
        return c
    }

    // MARK: the time left's pictures

    /// The example's reservoir or battery (`kind`) as the card writes it with `format`, `height` tall: the picture of that
    /// choice.
    public static func badge(
        _ kind: PartKind, _ format: BadgeFormat, height: CGFloat, scale: CGFloat, dark: Bool,
        words: CardWords = .current
    ) -> CGImage? {
        PumpBadges.items(parts.filter { $0.kind == kind }, words: words, reservoir: format, battery: format).first
            .flatMap {
                PumpPartLine(kind: $0.kind, text: $0.text, spoken: $0.spoken, level: $0.level, item: $0)
                    .image(height: height, scale: scale, dark: dark)
            }
    }
}
