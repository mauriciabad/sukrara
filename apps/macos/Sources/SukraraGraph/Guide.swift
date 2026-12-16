// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// The card guide (#303, contracts/guide/guide.json): every mark of the card and the chart, each drawn by the renderer
/// itself (surface `guide`) from a made-up example, in the person's unit, ranges, arrow style and pump shape, so the
/// picture is exactly what their card draws. The sections and items are guide.json's (GuideContractTests); the words
/// are the window's. Android's `Guide` the same.
public enum Guide {
    /// One picture and its sentence: `id` is guide.json's, `part` the card part it draws, `slots` how many slots the
    /// picture holds (its width; 0 = the part's own), `pump` = only for pump users.
    public struct Item: Sendable, Equatable, Identifiable {
        public let id: String
        public let part: CardPart
        public let slots: Int
        public let pump: Bool

        init(_ id: String, _ part: CardPart, slots: Int = 0, pump: Bool = false) {
            self.id = id
            self.part = part
            self.slots = slots
            self.pump = pump
        }
    }

    public struct Section: Sendable, Equatable, Identifiable {
        public let id: String
        public let items: [Item]
        /// Every item is for pump users: the section shows only to them.
        public var pump: Bool { items.allSatisfy(\.pump) }
    }

    /// The guide, in reading order: the rules first, then what the person sees from the value down.
    public static let sections: [Section] = [
        Section(
            id: "rules",
            items: [
                Item("rule-pill", .value), Item("rule-colour", .value),
                Item("rule-ring", .slots, slots: 3, pump: true), Item("rule-fill", .slots, slots: 1, pump: true),
                Item("rule-octagon", .slots, slots: 2, pump: true),
            ]),
        Section(
            id: "value",
            items: [
                Item("value", .value), Item("arrow", .value), Item("late", .value), Item("old", .value),
                Item("no-readings", .value),
            ]),
        Section(
            id: "slots",
            items: [Item("tir", .slots, slots: 2), Item("rewards", .slots, slots: 1), Item("last", .slots, slots: 1)]),
        Section(
            id: "shape",
            items: [
                Item("shape", .slots, slots: 1, pump: true), Item("shape-rate", .slots, slots: 1, pump: true),
                Item("shape-holding", .slots, slots: 1, pump: true), Item("shape-bolus", .slots, slots: 2, pump: true),
                Item("shape-stopped", .value, pump: true), Item("shape-old", .slots, slots: 1, pump: true),
            ]),
        Section(
            id: "states",
            items: [
                Item("state-less", .slots, slots: 2, pump: true), Item("state-more", .slots, slots: 2, pump: true),
                Item("state-sleep", .slots, slots: 2, pump: true), Item("state-limited", .slots, slots: 2, pump: true),
                Item("state-manual", .slots, slots: 2, pump: true),
                Item("state-extended", .slots, slots: 2, pump: true),
            ]),
        Section(
            id: "chart",
            items: [
                Item("chart-readings", .graph), Item("chart-column", .graph), Item("chart-treatments", .graph),
                Item("chart-sensor", .graph),
            ]),
        Section(
            id: "pump-chart",
            items: [
                Item("chart-insulin", .graph, pump: true), Item("chart-floor", .graph, pump: true),
                Item("chart-bands", .graph, pump: true), Item("chart-pump-marks", .graph, pump: true),
                Item("chart-parts", .graph, pump: true),
            ]),
    ]

    /// Every item, in order.
    public static var items: [Item] { sections.flatMap(\.items) }

    /// The sections a person sees: the pump's only with a pump.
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

    /// `n` slots side by side: 64 pt each, 9 pt apart (the renderer's slot and gap at `slotsHeight`).
    public static func slotsWidth(_ n: Int) -> CGFloat { slotWidth * CGFloat(n) + slotGap * CGFloat(max(n - 1, 0)) }

    /// A picture's size in points (surfaces.json `guide`): the value, the slots (as wide as its slots, a laurel's room
    /// around a ring that wears one), the chart.
    public static func size(_ item: Item) -> CGSize {
        switch item.part {
        case .value: valueSize
        case .slots:
            CGSize(width: slotsWidth(item.slots) + (item.id == "rewards" ? laurelRoom : 0), height: slotsHeight)
        default: graphSize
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
        let (data, st) = prepared(item, config: config, unit: unit, words: words)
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
        GlucoseCard.draw(
            ctx, size: size, readings: data.readings, marks: data.marks, now: data.now, st, pal, surface: surface,
            part: item.part, metricsOf: data.metrics, alerts: data.alerts)
        return ctx.makeImage()
    }

    /// What `item` lays out (tests): the elements of its picture.
    static func layout(_ item: Item, config: GraphConfig = GraphConfig(), ctx: CGContext) -> CardLayout {
        let (data, st) = prepared(item, config: config, unit: .mgdl, words: .en)
        return GlucoseCard.draw(
            ctx, size: size(item), readings: data.readings, marks: data.marks, now: data.now, st,
            GraphPalette.of(dark: false), surface: .guide, part: item.part, metricsOf: data.metrics,
            alerts: data.alerts)
    }

    /// The example's data and its style: the app panel's with the person's ranges, arrows, pump shape and unit.
    private static func prepared(_ item: Item, config: GraphConfig, unit: GlucoseUnit, words: CardWords) -> (
        CardData, CardStyle
    ) {
        var base = GraphConfig()
        base.bands = config.bands
        base.arrows = config.arrows
        let ex = example(item.id)
        var st = base.cardStyle(graph: base.graphStyle())
        st.pumpShape = config.pump.shape
        st.arrows = config.arrows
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
        case "tir":
            return Example(
                readings: readings(132, lo: 60, hi: 215), style: slotsOnly(Array(GraphConfig.defaultSlots.prefix(2))))
        case "rewards":
            return Example(
                readings: readings(132, lo: 92, hi: 176, periodH: 5),
                style: slotsOnly(Array(GraphConfig.defaultSlots.prefix(1))))
        case "last":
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
        case "shape": return Example(readings: readings(124), pump: pump(iob: 2.4, rate: 0.6), style: slotsOnly())
        case "shape-rate": return Example(readings: readings(124), pump: pump(iob: 1.1, rate: 1.6), style: slotsOnly())
        case "shape-holding":
            return Example(
                readings: readings(88, -0.6), pump: pump(iob: 0.7, rate: 0, flow: .holding), style: slotsOnly())
        case "shape-bolus":
            return Example(
                readings: readings(150),
                pump: pump(
                    iob: 2, rate: 0.6, states: [state(.bolus)], bolus: PumpCard.Bolus(delivered: 3, programmed: 6.5)),
                style: slotsOnly())
        case "shape-stopped":
            return Example(
                readings: readings(158, 0.6),
                pump: pump(
                    iob: 1.8, rate: 0, flow: .stopped, states: [state(.stopped, since: 900)], alarm: .occlusion),
                style: slotsOnly())
        case "shape-old": return Example(readings: readings(124), pump: pump(ageS: 1320), style: slotsOnly())

        // the pump's states beside the shape
        case "state-less":
            return Example(
                readings: readings(124),
                pump: pump(states: [state(.less, since: 1800, end: 3600, name: "Temp Target", target: 150)]),
                style: slotsOnly())
        case "state-more":
            return Example(
                readings: readings(196, 1.0),
                pump: pump(rate: 1.4, states: [state(.more, since: 600, end: 6600, name: "Boost")]), style: slotsOnly())
        case "state-sleep":
            return Example(
                readings: readings(112),
                pump: pump(iob: 0.8, rate: 0.5, states: [state(.sleep, since: 7200, end: 14400, name: "Sleep")]),
                style: slotsOnly())
        case "state-limited":
            return Example(
                readings: readings(124), pump: pump(rate: 0.6, states: [state(.limited, since: 2100)]),
                style: slotsOnly())
        case "state-manual":
            return Example(
                readings: readings(124), pump: pump(rate: 0.6, states: [state(.manual, since: 5400)]),
                style: slotsOnly())
        case "state-extended":
            return Example(
                readings: readings(150),
                pump: pump(
                    states: [state(.extended, end: 3720)],
                    extended: PumpCard.Extended(end: now + 3720, length: 7200, units: 1.6)),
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
        case "chart-sensor":
            return Example(
                readings: readings(128, lo: 90, hi: 160),
                sensor: SensorInfo(
                    start: TimeInterval(ago(2 * 86_400)), end: TimeInterval(now + 12 * 86_400 + 3600),
                    warmupEnd: TimeInterval(ago(2 * 86_400) + 3600)),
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
        case "chart-pump-marks":
            return Example(
                readings: readings(138, 0.3, lo: 90, hi: 180, periodH: 4),
                pump: pump(
                    chart: PumpChart(
                        iob: iob(4),
                        entries: [
                            PumpEntry(id: "u", t: ago(10_800), look: .unconfirmed, units: 1.5),
                            PumpEntry(id: "m1", t: ago(6_600), look: .mealLess),
                            PumpEntry(id: "m2", t: ago(3_600), look: .mealMore),
                        ],
                        alarms: [ChartAlarm(t: ago(1_200), icon: .signal)])),
                style: chart(4, pump: true))
        case "chart-parts":
            return Example(
                readings: readings(128, lo: 90, hi: 160),
                sensor: SensorInfo(
                    start: TimeInterval(ago(5 * 86_400)), end: TimeInterval(now + 9 * 86_400 + 3600),
                    warmupEnd: TimeInterval(ago(5 * 86_400) + 3600)),
                pump: pump(
                    chart: PumpChart(iob: iob(4)),
                    parts: [
                        PumpCard.Part(kind: .site, look: .set, days: 1),
                        PumpCard.Part(kind: .insulin, units: 112, leftS: 172_800),
                        PumpCard.Part(kind: .battery, pct: 80, leftS: 19 * 86_400),
                    ]),
                style: chart(4, pump: true))
        default:
            preconditionFailure("no guide example \(id)")
        }
    }
}
