// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// The card guide (#303, contracts/guide/guide.json): every mark of the card and the chart, each drawn by the renderer
/// itself (surface `guide`) from a made-up example, in the person's unit, ranges, arrow style and pump shape, so the
/// picture is exactly what their card draws: a part of the card, or one symbol alone (`Part.symbol`). The sections and items are guide.json's (GuideContractTests); the words
/// are the window's. Android's `Guide` the same.
public enum Guide {
    /// What a picture draws: a card part, or one symbol alone, which has a name and a row of its own: a metric beside the
    /// glucose, a pump status's tile (its icon, its shading and its line), a treatment's mark, a pump alarm's icon or a
    /// time left beside the graph.
    public enum Part: String, Sendable {
        case value, slots, graph, metric, status, mark, alarm, left

        public var symbol: Bool { ![.value, .slots, .graph].contains(self) }

        /// The card part it is drawn from; nil = the renderer draws it without a card.
        var card: CardPart? {
            switch self {
            case .value: .value
            case .slots, .metric: .slots
            case .graph: .graph
            default: nil
            }
        }
    }

    /// One picture and its words: `id` is guide.json's, `part` what it draws, `slots` how many slots the picture holds
    /// (its width; 0 = the part's own), `pump` = about a pump.
    public struct Item: Sendable, Equatable, Identifiable {
        public let id: String
        public let part: Part
        public let slots: Int
        public let pump: Bool

        init(_ id: String, _ part: Part, slots: Int = 0, pump: Bool = false) {
            self.id = id
            self.part = part
            self.slots = slots
            self.pump = pump
        }

        /// A symbol of several examples in a row, under its words (the rewards).
        public var row: Bool { part.symbol && slots > 0 }

        /// Which symbol: what its id says after its part ("status-paused": *paused*).
        var key: String { String(id.drop { $0 != "-" }.dropFirst()) }
    }

    public struct Section: Sendable, Equatable, Identifiable {
        public let id: String
        public let items: [Item]
        /// Every item is about a pump.
        public var pump: Bool { items.allSatisfy(\.pump) }
    }

    /// The guide, in reading order: the rules first, then what the person sees from the value down.
    public static let sections: [Section] = [
        Section(
            id: "rules",
            items: [
                Item("rule-pill", .value),
                Item("rule-colour", .value),
                Item("rule-ring", .slots, slots: 3, pump: true),
                Item("rule-fill", .slots, slots: 1, pump: true),
                Item("rule-octagon", .slots, slots: 2, pump: true),
            ]),
        Section(
            id: "value",
            items: [
                Item("value", .value),
                Item("arrow", .value),
                Item("late", .value),
                Item("old", .value),
                Item("no-readings", .value),
            ]),
        Section(
            id: "slots",
            items: [
                Item("metric-tir", .metric),
                Item("metric-rewards", .metric, slots: rewardShares.count),
                Item("metric-gmi", .metric),
                Item("metric-average", .metric),
                Item("metric-cv", .metric),
                Item("metric-iob", .metric, pump: true),
                Item("metric-last", .metric),
            ]),
        Section(
            id: "shape",
            items: [
                Item("shape-rate", .slots, slots: 1, pump: true),
                Item("shape-holding", .slots, slots: 1, pump: true),
                Item("shape-stopped", .value, pump: true),
                Item("shape-old", .slots, slots: 1, pump: true),
            ]),
        Section(
            id: "chart",
            items: [
                Item("chart-readings", .graph),
                Item("chart-column", .graph),
                Item("chart-treatments", .graph),
            ]),
        Section(
            id: "marks",
            items: [
                Item("mark-rapid", .mark),
                Item("mark-long", .mark),
                Item("mark-carbs", .mark),
                Item("mark-note", .mark),
            ]),
        Section(
            id: "pump-chart",
            items: [
                Item("chart-insulin", .graph, pump: true),
                Item("chart-floor", .graph, pump: true),
                Item("chart-bands", .graph, pump: true),
            ]),
        Section(
            id: "states",
            items: [
                Item("status-stopped", .status, pump: true),
                Item("status-paused", .status, pump: true),
                Item("status-holding", .status, pump: true),
                Item("status-limited", .status, pump: true),
                Item("status-manual", .status, pump: true),
                Item("status-less", .status, pump: true),
                Item("status-more", .status, pump: true),
                Item("status-sleep", .status, pump: true),
                Item("metric-bolus", .metric, pump: true),
                Item("metric-extended", .metric, pump: true),
            ]),
        Section(
            id: "pump-marks",
            items: [
                Item("mark-unconfirmed", .mark, pump: true),
                Item("mark-meal-usual", .mark, pump: true),
                Item("alarm-stopped", .alarm, pump: true),
                Item("alarm-signal", .alarm, pump: true),
                Item("alarm-automation", .alarm, pump: true),
            ]),
        Section(
            id: "left",
            items: [
                Item("left-sensor", .left),
                Item("left-set", .left, pump: true),
                Item("left-reservoir", .left, pump: true),
                Item("left-battery", .left, pump: true),
            ]),
    ]

    /// Every item, in order.
    public static var items: [Item] { sections.flatMap(\.items) }

    /// The sections a build shows: the pump's only where it offers the pump.
    public static func sections(pump: Bool) -> [Section] {
        sections.compactMap { s in
            let items = s.items.filter { pump || !$0.pump }
            return items.isEmpty ? nil : Section(id: s.id, items: items)
        }
    }

    public static let valueSize = CGSize(width: 176, height: 64)
    public static let slotsHeight: CGFloat = 64
    public static let slotWidth: CGFloat = 64
    public static let slotGap: CGFloat = 9
    public static let laurelRoom: CGFloat = 30
    public static let graphSize = CGSize(width: 328, height: 132)
    public static let symbolSide: CGFloat = 40
    /// The shares of the rewards' rings: no reward yet, the laurel, the flowers, the crown (`TirMark`).
    public static let rewardShares = [70, 90, 95, 100]
    /// A ring of the rewards with its laurel's room, and the arrow between two, points.
    private static let rewardW: CGFloat = 60, rewardH: CGFloat = 50, rewardGap: CGFloat = 12
    /// A mark's half-size, an alarm's icon and a time left's height in a symbol, points.
    private static let markR: CGFloat = 8, alarmSide: CGFloat = 18, leftH: CGFloat = 14

    /// `n` slots side by side: 64 pt each, 9 pt apart (the renderer's slot and gap at `slotsHeight`).
    public static func slotsWidth(_ n: Int) -> CGFloat { slotWidth * CGFloat(n) + slotGap * CGFloat(max(n - 1, 0)) }

    /// A picture's size in points (surfaces.json `guide`): the value, the slots (as wide as its slots), the chart; a symbol
    /// is a square, the rewards a row of rings.
    public static func size(_ item: Item) -> CGSize {
        switch item.part {
        case .value: valueSize
        case .slots: CGSize(width: slotsWidth(item.slots), height: slotsHeight)
        case .graph: graphSize
        case _ where item.row:
            CGSize(width: rewardW * CGFloat(item.slots) + rewardGap * CGFloat(item.slots - 1), height: rewardH)
        default: CGSize(width: symbolSide, height: symbolSide)
        }
    }

    /// The card's ground behind a picture (the palette's own surface), for the room around it.
    public static func ground(dark: Bool) -> CGColor { GraphPalette.of(dark: dark).bg }

    /// The clock of every example: 2027-01-15 08:00 UTC.
    public static let now: Int64 = 1_800_000_000

    /// `item`'s example as an image at `scale` on the card's ground (the palette's own surface: the picture is
    /// opaque), with `config`'s ranges, arrow style and pump shape in `unit`, for `surface` (the guide's, `.guide`;
    /// the surface names itself, as every registered surface does); nil when it can't be drawn.
    public static func image(
        _ item: Item, config: GraphConfig, unit: GlucoseUnit, dark: Bool, surface: CardSurface, scale: CGFloat = 2,
        words: CardWords = .current
    ) -> CGImage? {
        let pal = GraphPalette.of(dark: dark)
        let size = size(item)
        let pw = max(1, Int(size.width * scale)), ph = max(1, Int(size.height * scale))
        guard
            let ctx = CGContext(
                data: nil, width: pw, height: ph, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.translateBy(x: 0, y: CGFloat(ph))
        ctx.scaleBy(x: scale, y: -scale)
        ctx.setFillColor(pal.bg)
        ctx.fill(CGRect(origin: .zero, size: size))
        draw(ctx, item, size, config: config, unit: unit, words: words, pal, surface: surface)
        return ctx.makeImage()
    }

    /// `item`'s example on `ctx`, `size` big: the card's layout, nil for a symbol the renderer draws without a card.
    @discardableResult
    private static func draw(
        _ ctx: CGContext, _ item: Item, _ size: CGSize, config: GraphConfig, unit: GlucoseUnit, words: CardWords,
        _ pal: GraphPalette, surface: CardSurface
    ) -> CardLayout? {
        guard let part = item.part.card else {
            symbol(ctx, item, size, words: words, pal)
            return nil
        }
        if item.row { return rewards(ctx, size, config: config, unit: unit, words: words, pal, surface: surface) }
        let (data, st) = prepared(example(item.id), config: config, unit: unit, words: words)
        // a metric is the card's own slot, all of it in the symbol's square
        let slot = CGSize(width: slotWidth, height: slotsHeight)
        let box = item.part.symbol ? slot : size
        let k = item.part.symbol ? size.width / slot.width : 1
        ctx.saveGState()
        defer { ctx.restoreGState() }
        ctx.translateBy(x: 0, y: (size.height - box.height * k) / 2)
        ctx.scaleBy(x: k, y: k)
        return GlucoseCard.draw(
            ctx, size: box, readings: data.readings, marks: data.marks, now: data.now, st, pal, surface: surface,
            part: part, metricsOf: data.metrics, alerts: data.alerts)
    }

    /// `rewardShares`, each a time in range ring as the card draws it, an arrow from one to the next; the last one's
    /// layout.
    private static func rewards(
        _ ctx: CGContext, _ size: CGSize, config: GraphConfig, unit: GlucoseUnit, words: CardWords,
        _ pal: GraphPalette, surface: CardSurface
    ) -> CardLayout? {
        let k = rewardW / (slotWidth + laurelRoom)
        var laid: CardLayout?
        for (i, share) in rewardShares.enumerated() {
            let example = Example(
                readings: shared(share, bands: config.bands), style: slotsOnly([RingSpec(window: 86_400)]))
            let (data, st) = prepared(example, config: config, unit: unit, words: words)
            // a ring without a laurel needs no room for one: in the middle of its place
            let room = slotWidth + (share >= 90 ? laurelRoom : 0)
            // one with a laurel stands right of the middle of its room
            let shift: CGFloat = share >= 90 ? 7 : 0
            let x = (rewardW + rewardGap) * CGFloat(i)
            ctx.saveGState()
            ctx.translateBy(x: x + (rewardW - room * k) / 2 - shift * k, y: (size.height - slotsHeight * k) / 2)
            ctx.scaleBy(x: k, y: k)
            laid = GlucoseCard.draw(
                ctx, size: CGSize(width: room, height: slotsHeight), readings: data.readings, marks: data.marks,
                now: data.now, st, pal, surface: surface, part: .slots, metricsOf: data.metrics, alerts: data.alerts)
            ctx.restoreGState()
            guard i > 0 else { continue }
            let cx = x - rewardGap / 2, cy = size.height / 2
            ctx.saveGState()
            ctx.setStrokeColor(pal.inkSoft)
            ctx.setLineWidth(1.5)
            ctx.setLineCap(.round)
            ctx.setLineJoin(.round)
            ctx.addLines(between: [
                CGPoint(x: cx - 2, y: cy - 4), CGPoint(x: cx + 2, y: cy), CGPoint(x: cx - 2, y: cy + 4),
            ])
            ctx.strokePath()
            ctx.restoreGState()
        }
        return laid
    }

    /// Readings every 5 min for 8 days, `share` % of each day in `bands`' range, the rest above it but for a few below.
    private static func shared(_ share: Int, bands: Bands) -> [GraphReading] {
        let day = 288, out = day * (100 - share) / 100
        let mid = Double(bands.low + bands.high) / 2, amp = Double(bands.high - bands.low) * 0.4
        return (0...(8 * day)).reversed().map { back in
            let v: Double =
                switch back % day - 40 {
                case 0..<(out / 6): Double(bands.low) - 4
                case (out / 6)..<out: Double(bands.high) + 20
                default: mid + amp * sin(2 * Double.pi * Double(back) / 72)
                }
            return GraphReading(
                t: TimeInterval(ago(60 + Int64(back) * 300)), v: v.rounded(), rate: back == 0 ? 0.2 : nil)
        }
    }

    /// A symbol drawn as its row in Settings › Pump draws it, or as the graph does: centred in `size`.
    private static func symbol(
        _ ctx: CGContext, _ item: Item, _ size: CGSize, words: CardWords, _ pal: GraphPalette
    ) {
        let box = CGRect(origin: .zero, size: size)
        switch item.part {
        case .status:
            guard let kind = FloorKind(rawValue: item.key),
                let tile = PumpPreview.tile(
                    kind, shade: true, side: size.width, scale: 4, ground: pal.bg, dark: pal.dark)
            else { return }
            // an image stands on its head in the card's y-down context
            ctx.saveGState()
            ctx.translateBy(x: 0, y: size.height)
            ctx.scaleBy(x: 1, y: -1)
            ctx.draw(tile, in: box)
            ctx.restoreGState()
        case .mark:
            TreatmentMarks.marker(
                ctx, item.key, x: box.midX, y: box.midY, r: markR, color: TreatmentMarks.color(item.key, dark: pal.dark)
            )
        // an icon cuts what is under it: in a layer of its own
        case .alarm:
            guard let icon = AlarmIcon(rawValue: item.key) else { return }
            ctx.beginTransparencyLayer(auxiliaryInfo: nil)
            PumpMarks.draw(ctx, [(x: box.midX, icon: icon)], cy: box.midY, pal, d: alarmSide / PumpMarks.iconDp)
            ctx.endTransparencyLayer()
        default:
            left(ctx, item.key, box, words: words, pal)
        }
    }

    /// A time left as the card's bottom left writes it, the amount alone for the reservoir and the battery; smaller when
    /// its words are longer than `box`.
    private static func left(_ ctx: CGContext, _ key: String, _ box: CGRect, words: CardWords, _ pal: GraphPalette) {
        func place(_ width: (CGFloat) -> CGFloat) -> (CGPoint, CGFloat) {
            let h = min(leftH, leftH * box.width / width(leftH))
            return (CGPoint(x: box.midX - width(h) / 2, y: box.midY - h / 2), h)
        }
        if key == "sensor" {
            let sensor = SensorInfo(
                start: TimeInterval(ago(2 * 86_400)), end: TimeInterval(now + 12 * 86_400 + 3600),
                warmupEnd: TimeInterval(ago(2 * 86_400) + 3600))
            let at = TimeInterval(now)
            guard let look = SensorBadge.look(sensor, now: at, latest: at, words: words) else { return }
            let (p, h) = place { SensorBadge.width(look, h: $0) }
            SensorBadge.draw(ctx, x: p.x, y: p.y, h: h, look, pal)
            return
        }
        let part: PumpCard.Part? =
            switch key {
            case "set": PumpCard.Part(kind: .site, look: .set, days: 5)
            case "reservoir": PumpCard.Part(kind: .insulin, units: 112, leftS: 176_400)
            case "battery": PumpCard.Part(kind: .battery, pct: 80, leftS: 345_600)
            default: nil
            }
        guard let part,
            let item = PumpBadges.items([part], words: words, reservoir: .units, battery: .units).first
        else { return }
        let (p, h) = place { PumpBadges.width(item, h: $0) }
        PumpBadges.draw(ctx, item, x: p.x, y: p.y, h: h, pal, ground: PumpRgb(pal.bg))
    }

    /// What `item` lays out (tests): the elements of its picture; nil for a symbol without a card.
    static func layout(_ item: Item, config: GraphConfig = GraphConfig(), ctx: CGContext) -> CardLayout? {
        draw(
            ctx, item, size(item), config: config, unit: .mgdl, words: .en, GraphPalette.of(dark: false),
            surface: .guide)
    }

    /// The example's data and its style: the app panel's with the person's ranges, arrows, pump shape and unit.
    private static func prepared(_ ex: Example, config: GraphConfig, unit: GlucoseUnit, words: CardWords) -> (
        CardData, CardStyle
    ) {
        var base = GraphConfig()
        base.bands = config.bands
        base.arrows = config.drawnArrows
        var st = base.cardStyle(graph: base.graphStyle())
        st.pumpShape = config.pump.shape
        st.arrows = config.drawnArrows
        st.unit = unit
        st.sensor = ex.sensor
        st.pump = ex.pump
        ex.style(&st, base)
        st.graph?.unit = unit
        let data = CardData(
            readings: ex.readings, marks: ex.marks, sensor: ex.sensor, alerts: ex.alerts, now: TimeInterval(now),
            pump: ex.pump)
        return (data, st.speaking(words))
    }

    // MARK: - The examples (Android's Guide.example, the same made-up data)

    private struct Example {
        var readings: [GraphReading]
        var marks: [GraphMark] = []
        var alerts: CardAlerts = .none
        var sensor: SensorInfo? = nil
        var pump: PumpCard? = nil
        var style: (inout CardStyle, GraphConfig) -> Void = { _, _ in }
    }

    private static func ago(_ s: Int64) -> Int64 { now - s }

    /// Rapid insulin quiets highs for 3 h (the default); the other kinds' mutes aren't shown.
    private static func mark(_ id: String, _ k: String, _ a: Double, agoS: Int64) -> GraphMark {
        GraphMark(t: TimeInterval(ago(agoS)), k: k, a: a, id: id)
    }

    private static func mutes(_ marks: [GraphMark]) -> CardAlerts {
        CardAlerts(
            muteEnds: Dictionary(
                uniqueKeysWithValues: marks.filter { $0.k == "rapid" }.map { ($0.id, $0.t + 3 * 3600) }))
    }

    /// Readings every 5 min for `days`, a wave between `lo` and `hi` over `periodH` hours that meets `last` at now −
    /// `ageS` (rising when `rate` > 0), the newest one with `rate` (mg/dL per min).
    private static func readings(
        _ last: Int, _ rate: Double? = 0.2, ageS: Int64 = 60, days: Int = 8, lo: Int = 85, hi: Int = 175,
        periodH: Double = 6
    ) -> [GraphReading] {
        let mid = Double(lo + hi) / 2, amp = Double(hi - lo) / 2
        let s = min(max((Double(last) - mid) / amp, -1), 1)
        let phase = (rate ?? 0) >= 0 ? asin(s) : Double.pi - asin(s)
        let period = periodH * 3600
        let end = ago(ageS)
        let n = days * 288
        return (0...n).map { i in
            let t = end - Int64(n - i) * 300
            if i == n { return GraphReading(t: TimeInterval(t), v: Double(last), rate: rate) }
            let v = mid + amp * sin(phase + 2 * Double.pi * Double(t - end) / period)
            return GraphReading(t: TimeInterval(t), v: v.rounded())
        }
    }

    private static let usual = 0.6

    /// A pump at `iob` u giving `rate` u/h against her usual 0.6 u/h, with `states`.
    private static func pump(
        iob: Double? = 2.4, rate: Double? = 0.8, flow: PumpFlow = .flowing, states: [PumpCard.State] = [],
        ageS: Int64 = 60, bolus: PumpCard.Bolus? = nil, extended: PumpCard.Extended? = nil, alarm: AlarmKind? = nil,
        chart: PumpChart? = nil, parts: [PumpCard.Part] = []
    ) -> PumpCard {
        PumpCard(
            t: ago(ageS), iob: iob, rate: rate, flow: flow, usual: usual, bolus: bolus, extended: extended,
            states: states, alarm: alarm, chart: chart, automation: .automatic, parts: parts)
    }

    /// `pump`'s status without its active insulin: a symbol is one thing.
    private static func alone(_ pump: PumpCard) -> PumpCard {
        var p = pump
        p.sendsIob = false
        return p
    }

    private static func state(
        _ kind: OverrideKind, since: Int64? = nil, end: Int64? = nil, name: String? = nil, target: Double? = nil
    ) -> PumpCard.State {
        PumpCard.State(kind, since: since.map(ago), end: end.map { now + $0 }, name: name, target: target)
    }

    /// The slots only: a pump's active insulin and statuses, no last treatment, no other metric unless `rings`.
    private static func slotsOnly(_ rings: [RingSpec] = []) -> (inout CardStyle, GraphConfig) -> Void {
        { st, _ in
            st.rings = rings
            st.last = false
        }
    }

    /// A chart of `hours` with the % column only when `side`; a `pump` user's treatments without their mute lines.
    private static func chart(_ hours: Int, side: Bool = false, pump: Bool = false) -> (inout CardStyle, GraphConfig)
        -> Void
    {
        { st, c in
            // the guide shows what the graph can say, also what her settings leave out
            var all = c
            (all.iobGraph, all.pumpLine, all.setTime, all.reservoir, all.battery) = (true, true, true, true, true)
            all.pump.line = PumpLook.lineDefaults.union([.holding])
            all.pump.bands = PumpBands.defaults
            var g = all.graphStyle(hours: hours)
            g.side = side
            g.marks = PumpLook.marks(g.marks, pump: pump)
            st.graph = g
        }
    }

    /// Active insulin every 5 min over the last `hours`: a bolus's rise and fall over a low automatic floor.
    private static func iob(_ hours: Int) -> [IobPoint] {
        (0...(hours * 12)).map { i in
            let t = ago(Int64(hours * 12 - i) * 300)
            let since = Double(max(t - ago(150 * 60), 0)) / 3600
            let bolus = t >= ago(150 * 60) ? 4 * since * exp(1 - since * 1.4) * 0.9 : 0
            return IobPoint(t: t, units: 0.6 + 0.3 * sin(Double(i) / 7) + bolus)
        }
    }

    private static func example(_ id: String) -> Example {
        switch id {
        // the rules
        case "rule-pill":
            return Example(readings: readings(64, -1.2), alerts: CardAlerts(status: .needed(.low)))
        case "rule-colour":
            return Example(readings: readings(212, 1.1))
        case "rule-ring":
            return Example(
                readings: readings(124),
                pump: pump(states: [
                    state(.less, since: 1800, end: 3600, name: "Exercise"), state(.limited, since: 2100),
                ]),
                style: slotsOnly())
        case "rule-fill":
            return Example(readings: readings(124), pump: pump(iob: 6.2, rate: 1.1), style: slotsOnly())
        case "rule-octagon":
            return Example(
                readings: readings(124),
                pump: pump(iob: 0.9, rate: 0, flow: .paused, states: [state(.paused, since: 900, end: 2700)]),
                style: slotsOnly())

        // the value and its arrow
        case "value": return Example(readings: readings(118, 0.1))
        case "arrow": return Example(readings: readings(168, 2.4))
        case "late": return Example(readings: readings(142, -0.6, ageS: 180))
        case "old": return Example(readings: readings(131, -0.4, ageS: 540))
        case "no-readings": return Example(readings: readings(126, 0, ageS: 1800))

        // beside the value
        case "metric-tir":
            return Example(
                readings: readings(132, lo: 60, hi: 215), style: slotsOnly([RingSpec(window: 86_400, marks: false)]))
        case "metric-gmi":
            return Example(
                readings: readings(132, days: 15, lo: 80, hi: 215),
                style: slotsOnly([RingSpec(window: 14 * 86_400, kind: .gmi)]))
        case "metric-average":
            return Example(
                readings: readings(132, lo: 80, hi: 215), style: slotsOnly([RingSpec(window: 86_400, kind: .average)]))
        case "metric-cv":
            return Example(
                readings: readings(132, lo: 80, hi: 215), style: slotsOnly([RingSpec(window: 86_400, kind: .cv)]))
        case "metric-iob":
            return Example(readings: readings(124), pump: pump(iob: 2.4, rate: 0.6), style: slotsOnly())
        case "metric-last":
            let rapid = mark("i", "rapid", 4.5, agoS: 2400), carbs = mark("c", "carbs", 45, agoS: 2400)
            var alerts = mutes([rapid, carbs])
            alerts.last = LastTreatment.Info(
                tr: rapid, until: rapid.t + 3 * 3600, carbs: LastTreatment.Companion(tr: carbs, until: nil))
            return Example(
                readings: readings(146, -0.8), marks: [rapid, carbs], alerts: alerts,
                style: { st, _ in
                    st.rings = []
                    st.last = true
                })

        // the active-insulin shape
        case "shape-rate": return Example(readings: readings(124), pump: pump(iob: 1.1, rate: 1.6), style: slotsOnly())
        case "shape-holding":
            return Example(
                readings: readings(88, -0.6), pump: pump(iob: 0.7, rate: 0, flow: .holding), style: slotsOnly())
        case "metric-bolus":
            return Example(
                readings: readings(150),
                pump: alone(
                    pump(states: [state(.bolus)], bolus: PumpCard.Bolus(delivered: 3, programmed: 6.5))),
                style: slotsOnly())
        case "shape-stopped":
            return Example(
                readings: readings(158, 0.6),
                pump: pump(
                    iob: 1.8, rate: 0, flow: .stopped, states: [state(.stopped, since: 900)], alarm: .occlusion),
                style: slotsOnly())
        case "shape-old": return Example(readings: readings(124), pump: pump(ageS: 1320), style: slotsOnly())

        // what the pump is giving, alone beside the glucose
        case "metric-extended":
            return Example(
                readings: readings(150),
                pump: alone(
                    pump(
                        states: [state(.extended, end: 3720)],
                        extended: PumpCard.Extended(end: now + 3720, length: 7200, units: 1.6))),
                style: slotsOnly())

        // the chart
        case "chart-readings": return Example(readings: readings(142, 0.3, lo: 62, hi: 205), style: chart(6))
        case "chart-column":
            return Example(readings: readings(142, 0.3, lo: 62, hi: 205), style: chart(6, side: true))
        case "chart-treatments":
            let marks = [
                mark("i", "rapid", 4.5, agoS: 5400), mark("c", "carbs", 45, agoS: 5100),
                mark("l", "long", 14, agoS: 9000),
            ]
            return Example(
                readings: readings(176, 0.4, lo: 95, hi: 190, periodH: 4), marks: marks, alerts: mutes(marks),
                style: chart(3))
        // the pump on the chart
        case "chart-insulin":
            let marks = [mark("i", "rapid", 5, agoS: 9000)]
            return Example(
                readings: readings(150, -0.6, lo: 100, hi: 190, periodH: 5), marks: marks, alerts: mutes(marks),
                pump: pump(iob: 2.1, chart: PumpChart(iob: iob(4))), style: chart(4, pump: true))
        case "chart-floor":
            return Example(
                readings: readings(96, -0.4, lo: 70, hi: 150, periodH: 5),
                pump: pump(
                    iob: 0.6, rate: 0, flow: .holding,
                    chart: PumpChart(
                        iob: iob(4),
                        floor: [
                            FloorSegment(kind: .paused, start: ago(13_200), end: ago(11_400), icon: true),
                            FloorSegment(kind: .holding, start: ago(7_800), end: ago(6_000), icon: true),
                            FloorSegment(kind: .less, start: ago(4_200), end: ago(1_500), icon: true),
                        ])),
                style: chart(4, pump: true))
        case "chart-bands":
            return Example(
                readings: readings(132, 0.2, lo: 80, hi: 170, periodH: 5),
                pump: pump(
                    chart: PumpChart(
                        iob: iob(4),
                        floor: [
                            FloorSegment(kind: .paused, start: ago(12_600), end: ago(10_200), icon: true),
                            FloorSegment(kind: .less, start: ago(6_000), end: ago(2_400), icon: true),
                        ],
                        states: [
                            StateSpan(kind: .paused, start: ago(12_600), end: ago(10_200)),
                            StateSpan(kind: .less, start: ago(6_000), end: ago(2_400)),
                        ])),
                style: chart(4, pump: true))
        default:
            preconditionFailure("no guide example \(id)")
        }
    }
}
