// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

// MARK: - Card

/// Value + trend arrow + rings + chart in one drawing (GlucoseCard.kt), adapting to the size.
public enum GlucoseCard {
    /// A metric beside the value is drawn only when its window has at least this much data (Settings › Metrics says
    /// why a metric under it isn't on the card: `SlotNumbers.need`; Android `GlucoseMetrics.SLOT_MIN_COVERAGE`).
    static let minCoverage = 0.25
    /// With a pill the number keeps at least this share of its size without it (contracts/graph "The value with a pill").
    static let pillKeep: CGFloat = 0.85
    /// A pill row's gap under the number's baseline, in pill heights (digits have no descent).
    static let rowGap: CGFloat = 0.15
    /// A row under the number only while the number's box keeps this height (pt; as before #36).
    static let minRowNumber: CGFloat = 26

    /// The value's place beside the chart is at least this wide (pt; GlucoseCard.kt `BESIDE_CHART_DP`).
    static let besideChart: CGFloat = 72

    /// Draw `part` of the card `st` for `surface` and return what was laid out. `metricsOf` gives a slot's numbers; by
    /// default computed from `readings` (enough for windows they cover). `alerts` = what the alert rules decided (the
    /// badge, the last-treatment slot, the mute lines), computed by the caller with the alert engine's rules.
    /// `fontScale` = a larger system text size: the chart's words grow with it up to `GlucoseGraph.maxTextScale` (the
    /// Mac's surfaces draw at 1: macOS has no system text size for custom drawing). `onClear` = nothing lies under it.
    @discardableResult
    static func draw(
        _ ctx: CGContext, size: CGSize, readings: [GraphReading], marks: [GraphMark], now: TimeInterval,
        _ st: CardStyle, _ pal: GraphPalette, d: CGFloat = 1, surface: CardSurface, part: CardPart,
        metricsOf: ((RingSpec, Bands) -> GlucoseMetrics)? = nil, alerts: CardAlerts = .none,
        view: ChartView? = nil, fontScale: CGFloat = 1, onClear: Bool = false
    ) -> CardLayout {
        let w = size.width, h = size.height
        let rec = CardLayout(surface, part, st, w: w, h: h, d: d)
        let latest = readings.max { $0.t < $1.t }
        let status = alerts.status
        let last = st.last ? alerts.last : nil
        let fr = Freshness.of(latest, now: now)
        let words = st.words
        let sl = SensorBadge.look(st.sensor, now: now, latest: latest?.t, words: words)
        // a zoomed chart: the same style with the window's length the surface zoomed to
        let looksBack = view?.looksBack == true && latest != nil
        var graph = fr.showGraph || looksBack ? st.graph : nil
        if let s = view?.span { graph?.window = s }
        graph?.unit = st.unit
        let bands = st.bands.sane()
        let metrics = metricsOf ?? { r, b in GlucoseMetrics.of(readings, from: now - r.window, to: now, bands: b) }
        let spot = sensorSpot(st, sl, fr, looksBack: looksBack)
        let countdown = SensorBadge.ring(sl, st.sensor, now: now, hours: st.countdownHours)
        // the pill under the value: an alert's or the pump's (a pump card's third slot gives way to it)
        let look = st.badge ? StatusBadge.card(status, pump: st.pump, now: now, words: words) : nil
        if part == .slots {
            _ = drawRings(
                ctx, CGRect(x: 0, y: 0, width: w, height: h), st, last, now, pal, d: d, metrics,
                countdown: countdown,
                rec: rec, dedicated: true, pill: false)
            return rec
        }
        let rowH = min(max(h * 0.34, 30 * d), 80 * d)
        // A low, wide card has its value beside the chart (a widget one row tall); a less wide one too where a chart under
        // the value had no room for its line and what was logged (the iPhone's Lock Screen, 143 x 58).
        let roomUnder = h - rowH - 6 * d >= GlucoseGraph.lineRoom * d
        let low = part == .all && st.graph != nil && st.value && h < 100 * d && w > (roomUnder ? 2.6 : 2) * h
        // Words instead of a value have no room there on a narrow one: they take all of it. No ring either: its number would
        // be the only one, the largest of all, and read as the glucose.
        let wordsAlone =
            low && w * 0.32 < Self.besideChart * d
            && !face(latest, now: now, sensor: sl, format: { "\($0)" }).shown
        if wordsAlone, graph != nil {
            rec.add("chart.gone")
            graph = nil
        }
        let sideBySide = low && graph != nil
        // A chart card with no chart (no reading for 3 h, none yet): the value's face takes the chart's place; a card tall
        // enough for a chart keeps the slots in the header's row and puts the face where the chart was (GlucoseCard.kt).
        let noChart = st.graph != nil && graph == nil && part == .all
        // one part in a box of its own: that box is the part's whole area
        let stacked = noChart && st.value && h - rowH - 6 * d >= 48 * d
        let headerH: CGFloat =
            (part == .value || part == .header)
            ? h
            : (part == .graph || !st.value)
                ? 0
                : stacked ? rowH : (graph == nil || sideBySide) ? h : rowH
        let valueRight = sideBySide ? min(max(w * 0.32, Self.besideChart * d), 120 * d) : w

        let chart =
            sideBySide
            ? CGRect(x: valueRight + 6 * d, y: 0, width: w - valueRight - 6 * d, height: h)
            : part == .graph
                ? CGRect(x: 0, y: 0, width: w, height: h)
                : CGRect(
                    x: 0, y: headerH + (st.value ? 6 * d : 0), width: w, height: h - headerH - (st.value ? 6 * d : 0))
        // a card without a value still shows how old its data is (Freshness.AgeMark)
        let age: Freshness.AgeMark = !st.value && part == .all && graph != nil ? fr.ageMark : .none
        if part == .all || part == .graph, let graph {
            if age.dims {
                ctx.saveGState()
                ctx.setAlpha(Freshness.AgeMark.dimAlpha)
                ctx.beginTransparencyLayer(auxiliaryInfo: nil)
            }
            GlucoseGraph.draw(
                ctx, chart, readings: readings, marks: marks, now: now, graph, pal, d: d, alerts: alerts,
                sensor: spot == .graph ? sl : nil, rec: rec, view: view, latestT: latest?.t, fontScale: fontScale,
                pump: st.pump, ground: pumpGround(st, pal), onClear: onClear && !age.dims)
            if age.dims {
                ctx.endTransparencyLayer()
                ctx.restoreGState()
            }
        }
        if age != .none, let latest {
            // over the plot itself, clear of the % column and the y axis labels; a sensor that ended or is warming up
            // says so instead of the reading's time, which would read as a gap
            drawAgeLabel(
                ctx, rec.first("chart.plot")?.box ?? chart, latest, now, age, sensor: sl, pause: st.pause, pal, d: d,
                words: words, rec: rec)
        }
        // a graph-only card without its chart: the value's face alone
        if noChart && !st.value {
            drawValue(
                ctx, chart, latest, fr, now, bands, pal, d: d, look: nil, sensor: sl, pause: st.pause, unit: st.unit,
                arrows: st.arrows, words: words, rec: rec)
        }
        if st.value && part != .graph {
            let box = CGRect(x: 0, y: 0, width: valueRight, height: sideBySide ? h : headerH)
            // while a moment of the chart is read, it stands where the slots are
            let read =
                sideBySide || part == .value || graph == nil || surface.readsAlone
                ? nil : view?.reading.flatMap { $0.shown > 0 ? $0 : nil }
            var ringsW: CGFloat = 0
            if !sideBySide && !wordsAlone && part != .value {
                func rings() {
                    ringsW = drawRings(
                        ctx, box, st, last, now, pal, d: d, metrics, countdown: countdown, rec: rec,
                        dedicated: false,
                        pill: look != nil)
                }
                if let read {
                    // wholly under what is read, they still say how much room they take
                    ctx.saveGState()
                    let hidden = read.shown > 0.999, o = Self.overflowRoom * d
                    if hidden { ctx.clip(to: .zero) }
                    ctx.oneLayer(alpha: hidden ? 1 : 1 - read.shown, in: box.insetBy(dx: -o, dy: -o), rings)
                    ctx.restoreGState()
                } else {
                    rings()
                }
            }
            if surface.readsAlone, let alone = view?.reading, !stacked {
                drawMomentAlone(
                    ctx, box, alone.moment, now: now, latest: latest?.t, bands: bands, unit: st.unit, arrows: st.arrows,
                    words: words, pal, d: d, rec: rec)
                return rec
            }
            drawValue(
                ctx, stacked ? chart : CGRect(x: box.minX, y: box.minY, width: box.width - ringsW, height: box.height),
                latest, fr, now,
                bands, pal, d: d, look: look, sensor: sl, pause: st.pause, unit: st.unit, arrows: st.arrows,
                words: words, rec: rec)
            if let read {
                // from the value of now to the card's end, at least the slots' room or a readable width: beside one slot
                // it may cover the range's word, never the number, its arrow or its pill
                let taken = ["value.number", "value.trend", "value.status", "value.time"]
                    .compactMap { rec.first($0)?.box?.maxX }.max()
                let left = min(taken.map { $0 + 8 * d } ?? box.maxX - ringsW, box.maxX - max(ringsW, 120 * d))
                drawMoment(
                    ctx, CGRect(x: left, y: box.minY, width: box.maxX - left, height: box.height), read, now: now,
                    bands: bands, unit: st.unit, arrows: st.arrows, words: words, pal, d: d, rec: rec)
            }
        }
        return rec
    }

    /// The y range (mg/dL) the chart of `st` draws for the window ending at `end` (`GlucoseGraph.yRange`): a scrolling
    /// surface animates `ChartView.y` towards it, so the scale never jumps (GlucoseCard.kt `yRange`).
    static func yRange(_ readings: [GraphReading], end: TimeInterval, _ st: GraphStyle) -> ClosedRange<Double> {
        GlucoseGraph.yRange(GlucoseStats.window(readings, from: end - st.window - 60, to: end), bands: st.bands.sane())
    }

    /// The value's decision for the newest reading `latest` (GlucoseCard.face on Android): a warming-up or ended
    /// sensor says so first, then the reading's `Freshness` (struck when stale, gone when old).
    static func face(
        _ latest: GraphReading?, now: TimeInterval, sensor: SensorBadge.Look?,
        format: (Int) -> String = { "\($0)" }
    ) -> GlucoseLook {
        var look = Freshness.look(
            sgv: latest?.sgv, t: latest?.t, rate: latest?.rate, band: latest?.trendBand, now: now,
            ended: sensor?.ended == true, pastEnd: sensor?.pastEnd == true,
            warmup: sensor?.warmup, stale: latest?.staleAge ?? Freshness.staleS, format: format)
        look.renew = sensor?.renew ?? .here
        return look
    }

    /// Where the sensor's time left goes on a card `st` (the WHOLE card, also when its parts are drawn in separate boxes):
    /// the one decision every surface uses (GlucoseCard.kt `sensorSpot`, both checked by spikes/graph-fixtures/place).
    /// In the chart's hour-label row whenever the card shows a chart with hour labels (with or without the % column)
    /// nowhere else: a card without a labelled chart shows just the number and its trend (the user, 2026-10-21: beside the
    /// arrow it turned "120 ○" into "120°"), nor when the place's setting hides it, nothing is known, or the sensor warms
    /// up / has ended (the value's place shows those states).
    static func sensorSpot(_ st: CardStyle, _ look: SensorBadge.Look?, _ fr: Freshness, looksBack: Bool = false)
        -> SensorSpot
    {
        guard let look, st.sensorTime, look.warmup == nil, !look.ended else { return .none }
        if let g = st.graph, fr.showGraph || looksBack, g.axisLabels { return .graph }
        return .none
    }

    /// The slots a card `st` shows for `data`, main first, at most `max`: the choice the drawn card makes, for what
    /// VoiceOver says (`A11y`; GlucoseCard.kt `slotItems`).
    static func slotItems(_ data: CardData, _ st: CardStyle, max: Int) -> [SlotItem] {
        let pill =
            st.badge && StatusBadge.card(data.alerts.status, pump: st.pump, now: data.now, words: st.words) != nil
        let (items, main) = arranged(
            st, now: data.now, last: st.last ? data.alerts.last : nil, n: min(max, st.maxSlots), pill: pill,
            GraphPalette.of(dark: false), data.metrics)
        guard let main, main > 0 else { return items }
        return [items[main]] + items.enumerated().filter { $0.offset != main }.map(\.element)
    }

    /// A card's metrics and temporary ones, at most `n`, from the main end outwards, and the main metric's index in them
    /// (`MetricPlaces`; contracts/graph/pump/slots.json; GlucoseCard.kt `arranged`). The metrics: the person's three
    /// (`CardStyle.metrics`) without those that have nothing to show (no data yet, active insulin without a pump that
    /// sends it). The temporary ones: the pump's statuses she shows (insulin stopped always), and the treatment logged in
    /// Sukrara between less insulin and sleep, with a pump never its own boluses (active insulin covers them). A pill under
    /// the value takes a pump card's third place (`pill`). Active insulin's shape wears what no slot beside it says
    /// (`shown`).
    static func arranged(
        _ st: CardStyle, now: TimeInterval, last: LastTreatment.Info?, n: Int, pill: Bool, _ pal: GraphPalette,
        _ metricsOf: (RingSpec, Bands) -> GlucoseMetrics
    ) -> (items: [SlotItem], main: Int?) {
        let p = st.pump?.showing(st.pumpStatuses)
        let bands = st.bands.sane()
        // each metric with its rank among those other than active insulin (what dims the second and the third); nil =
        // active insulin, whose shape is made once what stands beside it is known
        var rank = 0
        var metrics: [(RingSpec, GlucoseMetrics, CGFloat)?] = []
        for spec in st.metrics {
            if spec.kind == .iob {
                if p?.sendsIob == true { metrics.append(nil) }
                continue
            }
            let m = metricsOf(spec, bands)
            if m.tir.coverage >= minCoverage { metrics.append((spec, m, Slots.emphasis(rank, spec))) }
            rank += 1
        }
        let ground = pumpGround(st, pal)
        let states =
            p.map { PumpSlots.of($0, now: Int64(now), unit: st.unit, words: st.words, names: st.pumpModeNames) } ?? []
        func place(_ k: OverrideKind) -> Int { OverrideKind.allCases.firstIndex(of: k)! }
        var temporary: [(kind: OverrideKind, item: SlotItem)] = states.map {
            ($0.kind, .state($0, PumpSlots.inks($0.kind, pal, ground: ground)))
        }
        if let logged = p == nil ? last : pumpLast(last) {
            let at = temporary.firstIndex { place($0.kind) > place(.treatment) } ?? temporary.count
            temporary.insert((.treatment, .last(logged)), at: at)
        }
        let choice = MetricPlaces.of(
            insulin: metrics.map { $0 == nil }, treatments: temporary.map { $0.kind == .treatment },
            n: pill && p != nil ? min(n, 2) : n, before: st.temporaryBefore)
        let shown = Set(choice.places.filter(\.temporary).map { temporary[$0.i].kind })
        let items: [SlotItem] = choice.places.enumerated().compactMap { i, place in
            if place.temporary { return temporary[place.i].item }
            // the main one is never dimmed
            if let (spec, m, emphasis) = metrics[place.i] {
                return .metric(spec, m, emphasis: i == choice.main ? 1 : emphasis)
            }
            return p.flatMap { pumpItem(st, $0, now: now, pal, shown: shown, ground: ground) }
        }
        return (items, choice.main)
    }

    /// The metrics at the right of `box`, the main one at its right end or at the glucose's side (`CardStyle.mainLeft`);
    /// returns the width used. Beside the value (`dedicated` false) at most `CardStyle.slotShare` of the row, or all of
    /// them smaller (`CardStyle.smaller`): `MetricRoom`. In a box of their own (`.slots`) as many as fit whole.
    private static func drawRings(
        _ ctx: CGContext, _ box: CGRect, _ st: CardStyle, _ last: LastTreatment.Info?, _ now: TimeInterval,
        _ pal: GraphPalette, d: CGFloat,
        _ metricsOf: (RingSpec, Bands) -> GlucoseMetrics, countdown: Double? = nil,
        rec: CardLayout, dedicated: Bool, pill: Bool
    ) -> CGFloat {
        guard st.maxSlots >= 1 else { return 0 }
        let whole = min(box.height * 0.96, 84 * d)
        let apart = whole * 0.14
        func arranged(_ s: CardStyle, _ n: Int) -> [SlotItem] {
            Self.arranged(s, now: now, last: last, n: n, pill: pill, pal, metricsOf).items
        }
        func fitted(_ s: CardStyle) -> (items: [SlotItem], scale: CGFloat) {
            let room = MetricRoom.of(
                w: box.width, h: box.height, size: whole, gap: apart, d: d, want: arranged(s, s.maxSlots).count,
                alone: dedicated, smaller: s.smaller, unit: s.unit, share: s.slotShare
            ) { n in
                let list = arranged(s, n)
                return Slots.extraWidth(list, r: whole / 2, mainLeft: s.mainLeft)
                    + (dedicated ? 0 : Slots.leftInset(list, r: whole / 2, mainLeft: s.mainLeft))
            }
            return (arranged(s, room.count), room.scale)
        }
        let x = box.maxX
        let now1 = fitted(st)
        let items = now1.items
        let size = whole * now1.scale, gap = apart * now1.scale
        // the panel's pump motion: the slots as they were before the change (the same rules, the pump before it)
        let motion = st.motion.flatMap { $0.t < 1 ? $0 : nil }
        let before: [SlotItem] =
            motion.map { m in
                var s = st
                s.pump = m.from
                s.motion = nil
                return fitted(s).items
            } ?? []
        guard !items.isEmpty || !before.isEmpty else { return 0 }
        let main = Slots.mainIndex(items)
        let cx = Slots.centers(items, right: x, size: size, gap: gap, mainLeft: st.mainLeft)
        let cx0 = Slots.centers(before, right: x, size: size, gap: gap, mainLeft: st.mainLeft)
        let cy = box.midY, r = size / 2
        // each slot now: where it was (a slot that stays slides), how far it has grown in, how square it is
        let t = CGFloat(motion?.t ?? 1)
        let keys0 = before.map(Slots.key)
        let moving: [(x: CGFloat, grown: CGFloat, square: CGFloat?)] = items.enumerated().map { i, item in
            guard motion != nil else { return (cx[i], 1, nil) }
            guard let j = keys0.firstIndex(of: Slots.key(item)) else { return (cx[i], t, nil) }
            let x0 = cx0[j]
            var square: CGFloat? = nil
            if case let .state(now, _) = item, case let .state(was, _) = before[j], now.ring != was.ring {
                square = now.ring ? 1 - t : t
            }
            return (x0 + (cx[i] - x0) * t, 1, square)
        }
        if !items.isEmpty {
            Slots.drawUnder(ctx, items, cx: moving.map(\.x), cy: cy, radius: r, pal)
        }
        // a slot leaving shrinks away where it was
        if motion != nil {
            let keys = items.map(Slots.key)
            for (j, item) in before.enumerated() where !keys.contains(Slots.key(item)) {
                Slots.grown(ctx, center: CGPoint(x: cx0[j], y: cy), 1 - t) {
                    _ = Slots.draw(
                        ctx, item, center: CGPoint(x: cx0[j], y: cy), radius: r, now: now, pal, d: d, unit: st.unit,
                        words: st.words)
                }
            }
        }
        for (i, item) in items.enumerated() {
            let c = CGPoint(x: moving[i].x, y: cy)
            var centre: String? = nil
            Slots.grown(ctx, center: c, moving[i].grown) {
                centre = Slots.draw(
                    ctx, item, center: c, radius: r, now: now, pal, d: d, unit: st.unit, words: st.words,
                    countdown: i == main ? countdown : nil, rec: rec, square: moving[i].square)
            }
            // exactly what a ring writes in its centre (contracts/graph/widgets/poc.json `rings`: the number, no "%")
            if let centre { rec.add("slot.text", nil, centre) }
            rec.add(
                "slot", CGRect(x: cx[i] - size / 2, y: box.midY - size / 2, width: size, height: size),
                Slots.describe(item, main: i == main, countdown: i == main ? countdown : nil, unit: st.unit))
            // a slot drawn under full strength (a second ring, the fallback beside a metric; layout rule `slot-dim`)
            if case let .metric(_, _, emphasis) = item, emphasis < 1 {
                rec.add(
                    "slot.dimmed", CGRect(x: cx[i] - size / 2, y: box.midY - size / 2, width: size, height: size),
                    Slots.describe(item, main: i == main, countdown: i == main ? countdown : nil, unit: st.unit))
            }
        }
        // the room the slots take: while they move it goes from the one end's to the other's, so the value grows or
        // gives way with the slots and never snaps (G7's gap). A slot shrinking away (`Slots.grown`: to 0.6 of its size,
        // faded) gives its room late, a slot growing in takes it early: the value only meets a slot nearly faded out
        func used(_ list: [SlotItem], _ centres: [CGFloat]) -> CGFloat {
            centres.min().map { x - ($0 - size / 2) + gap + Slots.leftInset(list, r: size / 2, mainLeft: st.mainLeft) }
                ?? 0
        }
        func room(_ now1: CGFloat) -> CGFloat {
            guard motion != nil else { return now1 }
            let was = used(before, cx0)
            let k = now1 < was ? t * t * t : 1 - (1 - t) * (1 - t) * (1 - t)
            return was + (now1 - was) * k
        }
        guard let first = cx.min() else { return room(0) }
        let left = first - size / 2
        rec.add(
            "slots", CGRect(x: left, y: box.minY, width: x - left, height: box.height),
            "\(items.count)")
        rec.add("slots.box", box)
        // a laurel on the leftmost slot reaches past its ring: what is left of the slots keeps clear of it too
        return room(used(items, cx))
    }

    /// The treatment a pump card's slot shows: one she logged in Sukrara, never rapid insulin (her boluses are the
    /// pump's: the shape covers them); running insulin's carbs riding along take its place.
    static func pumpLast(_ last: LastTreatment.Info?) -> LastTreatment.Info? {
        guard let last else { return nil }
        return last.tr.k == "rapid" ? last.carbs?.info : last
    }

    /// The active-insulin shape's slot for the pump `card`; nil = a source that sends no active insulin (iLet: the other
    /// metrics take the places). `shown` = the pump states the slots beside it show: the shape
    /// carries the rest itself (alone, every one).
    static func pumpItem(
        _ st: CardStyle, _ card: PumpCard, now: TimeInterval, _ pal: GraphPalette, shown: Set<OverrideKind>,
        ground: PumpRgb
    ) -> SlotItem? {
        var p = card
        let full = st.pumpScale.tip(p.usual)
        // the panel's motion: the number counts from the one before, the fill and the point ease with it
        if let m = st.motion, let f = m.from {
            p.iob = m.mix(f.iob, p.iob)
            if f.flow == .flowing && p.flow == .flowing { p.rate = m.mix(f.rate, p.rate) }
        }
        guard let face = PumpFace.of(p, kind: st.pumpShape, now: Int64(now), full: full, shown: shown, words: st.words)
        else { return nil }
        return .pump(face, PumpInks.of(face, peak: st.pumpScale.peak(p.peak), ground: ground, pal), p)
    }

    /// What the shape's colours are blended over: the surface's own ground, else the palette's card (opaque).
    static func pumpGround(_ st: CardStyle, _ pal: GraphPalette) -> PumpRgb {
        if let g = st.ground { return PumpRgb(g) }
        return PumpRgb(pal.bg.alpha > 0.99 ? pal.bg : GraphPalette.of(dark: pal.dark).bg)
    }

    /// A card without a value: the reading's time centred over the top of the chart's `plot` on a background pill,
    /// after the "no readings" icon from 20 min (`age`, freshness.json `graph_only`; GlucoseCard.kt `drawAgeLabel`).
    /// The sensor's own states instead, as the value's place says them, so they never read as a gap in the readings:
    /// once it has ended the checkered flag and "Sensor ended"; while a new one warms up its disc filling and
    /// "Warming up · 40m" ("Almost ready" past the warm-up's end), the time left always labelled and at the pill's size,
    /// never a figure that could pass for a value (#27). The text shrinks to fit the plot's width (down to 60 %) and the
    /// pill never grows past it.
    private static func drawAgeLabel(
        _ ctx: CGContext, _ plot: CGRect, _ r: GraphReading, _ now: TimeInterval, _ age: Freshness.AgeMark,
        sensor: SensorBadge.Look?, pause: CardPause?, _ pal: GraphPalette, d: CGFloat, words w: CardWords,
        rec: CardLayout
    ) {
        let warmup = sensor?.warmup
        let ended = sensor?.ended == true && warmup == nil
        // LibreView's maintenance once no reading has come for 20 min: what is happening and until when, not an error
        let paused = !ended && warmup == nil && age == .noReadings ? pause : nil
        let text =
            if let warmup {
                sensor?.waiting(now: now) == true ? warmup : "\(w.drawn.warmingUp) · \(warmup)"
            } else if ended {
                w.drawn.sensorEnded
            } else if let paused {
                paused.lines(w).joined(separator: " · ")
            } else {
                Freshness.timeText(r.t, now: now)
            }
        let own = warmup != nil || ended || paused != nil
        let hasIcon = own || age == .noReadings
        var size = min(max(10 * d, plot.height * 0.12), 16 * d)
        func width(_ s: CGFloat) -> CGFloat {
            (hasIcon ? s * 1.45 : 0) + Ink.width(text, Ink.font(s, .semibold)) + s
        }
        let room = max(0, plot.width - 4 * d)
        if width(size) > room { size *= max(0.6, room / width(size)) }
        let font = Ink.font(size, .semibold)
        let icon = hasIcon ? size * 1.15 : 0
        let gap = icon > 0 ? size * 0.3 : 0
        let padX = size * 0.5, padY = size * 0.25
        let w = min(icon + gap + Ink.width(text, font) + 2 * padX, room), h = size * 1.2 + 2 * padY
        let box = CGRect(x: plot.midX - w / 2, y: plot.minY + 2 * d, width: w, height: h)
        ctx.saveGState()
        // one ink has no ground to write on: the line that runs under the time is erased instead
        if pal.knockout { ctx.setBlendMode(.destinationOut) }
        ctx.setFillColor(pal.bg.copy(alpha: pal.knockout ? 1 : 0.9) ?? pal.bg)
        ctx.addPath(CGPath(roundedRect: box, cornerWidth: h / 2, cornerHeight: h / 2, transform: nil))
        ctx.fillPath()
        ctx.restoreGState()
        ctx.saveGState()
        ctx.clip(to: box)
        let iconBox = CGRect(x: box.minX + padX, y: box.midY - icon / 2, width: icon, height: icon)
        if warmup != nil, let sensor {
            SensorBadge.draw(ctx, x: box.minX + padX, y: box.midY - icon / 2, h: icon, sensor, pal, label: false)
        } else if ended {
            SensorBadge.flag(ctx, centredIn: iconBox, size: icon, color: pal.inkSoft)
        } else if icon > 0 {
            SensorBadge.symbol(ctx, GlucoseLook.noReadingsSymbol, centredIn: iconBox, size: icon, color: pal.inkSoft)
        }
        Ink.draw(ctx, text, x: box.minX + padX + icon + gap, y: box.midY + size * 0.36, font, pal.inkSoft)
        ctx.restoreGState()
        rec.add("graph.age", box, warmup != nil ? "warmup" : ended ? "ended" : paused != nil ? "pause" : age.rawValue)
        if own { rec.add("graph.age.text", nil, text) } else { rec.add("time.text", nil, text) }
    }

    /// The number + arrow, and under it the late reading's time and/or the status badge (`look`). The badge takes a
    /// row under the number when the box is tall enough to keep the number at least 26 pt; otherwise it shrinks to its
    /// icon beside the arrow, or is left out when there's no room there either.
    private static func drawValue(
        _ ctx: CGContext, _ box: CGRect, _ r: GraphReading?, _ fr: Freshness, _ now: TimeInterval,
        _ bands: Bands, _ pal: GraphPalette, d: CGFloat, look: StatusBadge.Look?,
        sensor: SensorBadge.Look?, pause: CardPause? = nil, unit: GlucoseUnit, arrows: ArrowStyle, words w: CardWords,
        rec: CardLayout
    ) {
        let small = Ink.font(max(11 * d, box.height * 0.17), .regular)
        let face = face(r, now: now, sensor: sensor, format: { unit.cardText($0) })
        if face.state == .warmingUp, let sensor {
            return drawWarmup(ctx, box, sensor, small, now, pal, d: d, rec: rec)
        }
        // an ended sensor says so as soon as it has ended, instead of a value or "No reading since" (not an error)
        if face.state == .ended { return drawEnded(ctx, box, pal, d: d, words: w, renew: face.renew, rec: rec) }
        guard let r, face.shown, let s = face.text else {
            // Fit the longer line into the space left of the rings; no readings for 20 min: the menubar's "no readings"
            // symbol before the words, as tall as both lines.
            // LibreView's maintenance: what is happening and until when instead of "No reading since" (an expected
            // wait, in the same soft ink)
            let paused = face.state == .noReadings ? pause?.lines(w) : nil
            let lines =
                paused ?? r.map { [w.drawn.noReadingSince, Freshness.timeText($0.t, now: now)] }
                ?? [w.drawn.noReadingsYet]
            var size = min(box.height * 0.26, 20 * d)
            let iconW: (CGFloat) -> CGFloat = { r == nil ? 0 : $0 * 2.1 + $0 * 0.35 }
            let widest = lines.map { Ink.width($0, Ink.font(size, .semibold)) }.max() ?? 0
            if widest + iconW(size) > box.width - 8 * d, widest > 0 {
                size *= max(0.4, (box.width - 8 * d) / (widest + iconW(size)))
            }
            let big = Ink.font(size, .semibold)
            let y = box.midY - (lines.count == 1 ? -size / 3 : size * 0.15)
            if r != nil {
                SensorBadge.symbol(
                    ctx, GlucoseLook.noReadingsSymbol,
                    centredIn: CGRect(x: box.minX, y: y - size * 0.95, width: size * 2.1, height: size * 2.1),
                    size: size * 2.1, color: pal.inkSoft)
            }
            let x = box.minX + iconW(size)
            Ink.draw(ctx, lines[0], x: x, y: y, big, pal.inkSoft)
            if lines.count > 1 {
                Ink.draw(ctx, lines[1], x: x, y: y + size * 1.25, big, pal.inkSoft)
                if paused == nil { rec.add("time.text", nil, lines[1]) }
            }
            if let paused { rec.add("value.pause.text", nil, paused.joined(separator: " · ")) }
            rec.add(
                "value.none",
                CGRect(x: box.minX, y: y - size, width: box.width, height: size * CGFloat(lines.count) * 1.25),
                face.state.layoutName)
            return
        }
        // a sensor past its end whose readings keep arriving: its pill when no alert's takes the place (#3)
        let look = look ?? StatusBadge.sensor(face, w)
        let color = fr.strike ? pal.inkSoft : pal.at(bands, Double(r.sgv))
        // which colour, by name, for the cross-surface test (layout rules "value-color")
        rec.add(
            "value.color", nil,
            fr.strike ? "grey" : r.sgv >= bands.extremelyHigh ? "EXTREMELY_HIGH" : bands.of(Double(r.sgv)).name)
        // A late reading's time goes under the number (the user: beside it, it took the rings' room).
        let time = fr.showTime ? Freshness.timeText(r.t, now: now) : ""
        let smallH = fr.showTime ? CTFontGetSize(small) * 1.25 : 0
        let badgeH = min(max(box.height * 0.24, 14 * d), 24 * d)
        // the range in words under an out-of-range value, never by colour alone (#26): in the pill's row, after it;
        // not where the place around the card already says it (`CardStyle.rangeSaid`)
        let ground = rec.style.ground
        let range = rec.style.rangeSaid ? nil : RangeState.shown(face, sgv: r.sgv, bands: bands, pill: look)
        // A pill costs the number little (contracts/graph README "The value with a pill"; ValueFace.kt `drawNumber`):
        // the number keeps `pillKeep` of its size without the pill or more.
        let pill = look != nil || range != nil
        let arrowFactor: CGFloat = 0.62
        // the number's size in a box `h` tall, fitted to the width too: number + arrow stay left of the slots
        func sized(_ h: CGFloat) -> CGFloat {
            var size = h * 1.18
            for _ in 0..<3 {
                let n = Ink.width(s, Ink.font(size, .bold, rounded: true)) + size * arrowFactor * 1.1
                if n > box.width { size *= box.width / n * 0.995 }
            }
            return size
        }
        let capRatio = CTFontGetCapHeight(Ink.font(100, .bold, rounded: true)) / 100
        // as without a pill (the late time on its own row)
        let full = sized(box.height - smallH)
        // a row right under the baseline: as large as without the pill, smaller only to fit the row
        let rowSize = min(full, (box.height - badgeH * (1 + Self.rowGap)) / capRatio)
        let iconH = min((box.height - smallH) * 0.5, 24 * d)
        let besideNeed: CGFloat =
            look != nil
            ? iconH : range.map { RangeTag.width(w.rangeWord($0), h: min(iconH, 20 * d)) } ?? .greatestFiniteMagnitude
        let wordsNeed = look.map { StatusBadge.width($0, h: iconH, short: true) } ?? besideNeed
        func besideRoom(_ size: CGFloat) -> CGFloat {
            box.width - (Ink.width(s, Ink.font(size, .bold, rounded: true)) + size * arrowFactor * 1.2)
        }
        let rowFits = rowSize >= Self.minRowNumber * 1.18 * d
        // the words' width beside the arrow, with the gap before them
        let saysRoom = wordsNeed + full * 0.06
        let shrinksForWords =
            rec.style.pillSays && look != nil && range == nil && besideRoom(full) < saysRoom
            && besideRoom(full * Self.pillKeep) >= saysRoom
        enum PillMode { case none, row, beside, besideSmaller }
        let mode: PillMode
        if !pill {
            mode = .none
        } else if rowFits && rowSize >= full * 0.999 {
            mode = .row  // the number as without the pill: under it
        } else if shrinksForWords {
            mode = .besideSmaller
        } else if besideRoom(full) >= wordsNeed {
            mode = .beside  // the number as without the pill: beside it, with words
        } else if rowFits && rowSize >= full * Self.pillKeep * 0.999 {
            mode = .row  // a little smaller (never under pillKeep): under it
        } else if besideRoom(full) >= besideNeed {
            mode = .beside
        } else if besideRoom(full * Self.pillKeep) >= besideNeed {
            mode = .besideSmaller
        } else if rowFits {
            mode = .row  // the last resort: under a number as large as the row allows
        } else {
            mode = .none
        }
        let badgeRow = mode == .row
        let numSize: CGFloat
        switch mode {
        case .row: numSize = rowSize
        case .besideSmaller:
            // as large as leaves the pill its room (text widths scale with the size)
            let perSize = Ink.width(s, Ink.font(full, .bold, rounded: true)) / full + arrowFactor * 1.2
            numSize = min(
                max((box.width - (shrinksForWords ? saysRoom : besideNeed)) / perSize, full * Self.pillKeep), full)
        default: numSize = full
        }
        let num = Ink.font(numSize, .bold, rounded: true)
        let capH = CTFontGetCapHeight(num)
        // the number's box: the whole box but the time's own row; in a row the number and the pill as one group, centred
        let numBox: CGRect
        switch mode {
        case .row:
            let top = box.minY + (box.height - (capH + badgeH * (1 + Self.rowGap))) / 2
            numBox = CGRect(x: box.minX, y: top, width: box.width, height: capH)
        default:
            numBox = CGRect(x: box.minX, y: box.minY, width: box.width, height: box.height - smallH)
        }
        let iconBadge = look != nil && !badgeRow && besideRoom(numSize) >= iconH
        let baseY = numBox.midY + capH / 2
        Ink.draw(ctx, s, x: box.minX - numSize * 0.04, y: baseY, num, color, strike: fr.strike)
        rec.add(
            "value.number", CGRect(x: box.minX, y: numBox.midY - capH / 2, width: Ink.width(s, num), height: capH),
            fr.strike ? "\(s) struck" : s)
        let x = box.minX + Ink.width(s, num) + numSize * 0.08
        let arrowSize = numSize * arrowFactor
        if face.trend == .arrow, let rate = face.rate, let band = face.band {
            // stacked arrows take the room there is right of the number (a pill beside it: their square), as wide as they
            // are; the number never gives way to them
            let beside = mode == .beside || mode == .besideSmaller
            let room = beside ? arrowSize : max(arrowSize, box.maxX - x)
            let count = arrows == .stacked ? abs(TrendAngle.stack(band: band)) : 0
            let width =
                count > 0 ? ArrowStack.plan(CGFloat(count), size: arrowSize * arrowInBox, room: room).width : arrowSize
            ctx.saveGState()
            ctx.translateBy(x: x + width / 2, y: numBox.midY)
            drawTrend(ctx, rate: rate, band: band, style: arrows, box: arrowSize, color: color, room: room)
            ctx.restoreGState()
            rec.add(
                "value.trend", CGRect(x: x, y: numBox.midY - arrowSize / 2, width: width, height: arrowSize),
                TrendAngle.layoutInfo(band: band, arrows))
        } else {
            // no trend (no rate, or the value is struck through): the hollow ring in the arrow's place
            ctx.setStrokeColor(color)
            ctx.setLineWidth(TrendMark.ringStroke(arrowSize))
            let rr = TrendMark.ringRadius(arrowSize)
            ctx.strokeEllipse(in: CGRect(x: x + arrowSize / 2 - rr, y: numBox.midY - rr, width: 2 * rr, height: 2 * rr))
            rec.add(
                "value.trend", CGRect(x: x, y: numBox.midY - arrowSize / 2, width: arrowSize, height: arrowSize), "ring"
            )
        }
        if badgeRow {
            let top = baseY + badgeH * Self.rowGap
            var tx = box.minX
            if let look {
                // the pill keeps room for the range word: its short words or its icon rather than no word
                let keep = range.map { RangeTag.width(w.rangeWord($0), h: badgeH) + badgeH * 0.35 } ?? 0
                let maxW = box.width - keep >= badgeH ? box.width - keep : box.width
                let bw = StatusBadge.draw(
                    ctx, x: box.minX, y: top, h: badgeH, maxW: maxW, look, dark: pal.dark, knockout: pal.knockout,
                    ground: ground)
                rec.add("value.status", CGRect(x: box.minX, y: top, width: bw, height: badgeH), "\(look.kind) [row]")
                tx += bw + badgeH * 0.35
            }
            if let range {
                if tx + RangeTag.width(w.rangeWord(range), h: badgeH) <= box.maxX {
                    let b = RangeTag.draw(
                        ctx, x: tx, y: top, h: badgeH, w.rangeWord(range), tint: color, pal, ground: ground)
                    rec.add("value.range", b, "\(range.rawValue) [row]")
                    tx = b.maxX + badgeH * 0.35
                } else {
                    rec.add("value.range", nil, "\(range.rawValue) [row] (no room)")
                }
            }
            if fr.showTime {
                // the late time shares the row
                let t = Ink.font(badgeH * 0.56, .regular)
                if tx + Ink.width(time, t) <= box.maxX {
                    Ink.draw(ctx, time, x: tx, y: top + badgeH / 2 + badgeH * 0.56 * 0.36, t, pal.inkSoft)
                    rec.add(
                        "value.time", CGRect(x: tx, y: top, width: Ink.width(time, t), height: badgeH), "[badge row]")
                    rec.add("time.text", nil, time)
                } else {
                    rec.add("value.time", nil, "[badge row] (no room)")
                }
            }
        } else {
            // no row: the pill (its words where they fit, else its icon), then the range word, beside the arrow
            var ix = x + arrowSize * 1.15
            if iconBadge, let look {
                // the range word keeps its room when the pill can still say something shorter
                let keep = range.map { RangeTag.width(w.rangeWord($0), h: min(iconH, 20 * d)) + iconH * 0.3 } ?? 0
                let room = box.maxX - ix - keep >= iconH ? box.maxX - ix - keep : box.maxX - ix
                let bw = StatusBadge.draw(
                    ctx, x: ix, y: numBox.midY - iconH / 2, h: iconH, maxW: room, look,
                    dark: pal.dark,
                    knockout: pal.knockout, ground: ground)
                rec.add(
                    "value.status",
                    CGRect(x: ix, y: numBox.midY - iconH / 2, width: bw, height: iconH),
                    "\(look.kind) [beside]")
                ix += bw + iconH * 0.3
            } else if let look {
                rec.add("value.status", nil, "\(look.kind) (no room)")
            }
            if let range {
                let th = min(iconH, 20 * d)
                if ix + RangeTag.width(w.rangeWord(range), h: th) <= box.maxX {
                    let b = RangeTag.draw(
                        ctx, x: ix, y: numBox.midY - th / 2, h: th, w.rangeWord(range), tint: color, pal,
                        ground: ground)
                    rec.add("value.range", b, "\(range.rawValue) [beside]")
                } else {
                    rec.add("value.range", nil, "\(range.rawValue) (no room)")
                }
            }
            if fr.showTime {
                Ink.draw(ctx, time, x: box.minX, y: baseY + CTFontGetSize(small) * 1.25, small, pal.inkSoft)
                rec.add(
                    "value.time",
                    CGRect(x: box.minX, y: baseY, width: Ink.width(time, small), height: CTFontGetSize(small) * 1.25),
                    "[own row]")
                rec.add("time.text", nil, time)
            }
        }
    }

    /// The sensor has ended: "Sensor ended" in the secondary colour (a state, not an error) and under it the action pill
    /// "Replace sensor" (StatusBadge.replaceSensor, the same pill as "Eat carbs": full, short or icon only as room
    /// allows); a box too short for the pill's row gets the icon-only pill beside the words (GlucoseCard.drawEnded).
    private static func drawEnded(
        _ ctx: CGContext, _ box: CGRect, _ pal: GraphPalette, d: CGFloat, words w: CardWords, renew: SensorRenew,
        rec: CardLayout
    ) {
        let words = w.drawn.sensorEnded
        let badgeH = min(max(box.height * 0.24, 14 * d), 24 * d)
        let row = box.height - badgeH * 1.25 >= 20 * d
        let textBox = row ? CGRect(x: box.minX, y: box.minY, width: box.width, height: box.height - badgeH * 1.25) : box
        var size = min(textBox.height * 0.5, 20 * d)
        let iconRoom: CGFloat = row ? 0 : badgeH * 1.3
        // the checkered flag before the words: the menubar's "sensor ended" glyph, so the two read as one thing
        let tw = Ink.width(words, Ink.font(size, .semibold)) + size * 1.25
        if tw > box.width - iconRoom, tw > 0 { size *= max(0.45, (box.width - iconRoom) / tw) }
        let f = Ink.font(size, .semibold)
        let base = textBox.midY + size * 0.36, fs = size * 1.05, cap = CTFontGetCapHeight(f)
        SensorBadge.flag(
            ctx, centredIn: CGRect(x: box.minX, y: base - cap - (fs - cap) / 2, width: fs, height: fs), size: fs,
            color: pal.inkSoft)
        Ink.draw(ctx, words, x: box.minX + size * 1.25, y: base, f, pal.inkSoft)
        rec.add(
            "value.ended",
            CGRect(x: box.minX, y: textBox.minY, width: size * 1.25 + Ink.width(words, f), height: textBox.height))
        if row {
            let pw = StatusBadge.draw(
                ctx, x: box.minX, y: textBox.maxY + badgeH * 0.25, h: badgeH, maxW: box.width,
                StatusBadge.replaceSensor(w, renew),
                dark: pal.dark, knockout: pal.knockout, ground: rec.style.ground)
            rec.add(
                "value.pill", CGRect(x: box.minX, y: textBox.maxY + badgeH * 0.25, width: pw, height: badgeH), "[row]")
        } else {
            let x = box.minX + size * 1.25 + Ink.width(words, f) + badgeH * 0.3
            if x + badgeH <= box.maxX {
                _ = StatusBadge.draw(
                    ctx, x: x, y: box.midY - badgeH / 2, h: badgeH, maxW: badgeH, StatusBadge.replaceSensor(w, renew),
                    dark: pal.dark, knockout: pal.knockout, ground: rec.style.ground)
                rec.add("value.pill", CGRect(x: x, y: box.midY - badgeH / 2, width: badgeH, height: badgeH), "[icon]")
            } else {
                rec.add("value.pill", nil, "(no room)")
            }
        }
    }

    /// The largest a warming-up sensor's words are drawn (pt): the size of "Sensor ended", never a value's (#27).
    static let warmupTextMax: CGFloat = 20
    /// The stacked warm-up's disc: at most this large (pt), this share of the box's width, ≥ this many times its words.
    static let warmupRingMax: CGFloat = 84
    static let warmupRingShare: CGFloat = 0.5
    static let warmupStackRing: CGFloat = 1.6
    /// The stacked warm-up's words never smaller than this (pt), nor in a box this many times wider than tall.
    static let warmupMinText: CGFloat = 6
    static let warmupWide: CGFloat = 3
    /// The row's disc spans the words and the line under them only from this many times the words' size.
    static let warmupRingRow: CGFloat = 1.6

    /// A new sensor warming up, labelled so it can never pass for a value (#27): the sensor's disc filling over the
    /// warm-up and "Warming up · 42m" ("Almost ready" past the warm-up's end) at the size of "Sensor ended" (at most
    /// `warmupTextMax`, never the number's), with "Ready at 19:45" / "Waiting for the first reading" under it when there
    /// is room. Two layouts (#226): **stacked** wherever it fits (every widget; the owner: small widgets "should center
    /// too"): the disc at least `warmupStackRing` times the words' size, as large as the box lets it, the words centred
    /// under it, the group centred in the box; a **row** in a wide, short box (the panel's card beside its rings:
    /// `warmupWide`): the disc as tall as the words and the line under them, the lines left-aligned beside it, the group
    /// centred in the box (GlucoseCard.drawWarmup on Android).
    private static func drawWarmup(
        _ ctx: CGContext, _ box: CGRect, _ look: SensorBadge.Look, _ small: CTFont, _ now: TimeInterval,
        _ pal: GraphPalette, d: CGFloat, rec: CardLayout
    ) {
        guard let s = look.warmup else { return }
        let waiting = look.waiting(now: now)
        let warming = look.words.drawn.warmingUp
        let title = waiting ? s : "\(warming) · \(s)"
        let line = look.warmupLine(now: now)
        var subSize = min(CTFontGetSize(small), 15 * d)
        func width(_ t: String, _ s: CGFloat) -> CGFloat { Ink.width(t, Ink.font(s, .semibold)) }
        func subWidth(_ t: String, _ s: CGFloat) -> CGFloat { Ink.width(t, Ink.font(s, .regular)) }
        if drawWarmupStacked(
            ctx, box, look, s, title, line, waiting, subSize, pal, d: d, rec: rec)
        {
            return
        }
        let subH = subSize * 1.3
        let withSub = box.height - subH >= 20 * d
        let textBox =
            withSub ? CGRect(x: box.minX, y: box.minY, width: box.width, height: box.height - subH) : box
        var size = min(textBox.height * 0.5, warmupTextMax * d)
        // the disc before the words, as the flag before "Sensor ended" (its smallest: one line tall)
        let one = size * 1.3 + width(title, size)
        let lines: [String]
        if one <= box.width || waiting || box.width / one >= 0.6 {
            if one > box.width { size *= max(0.45, box.width / one) }
            lines = [title]
        } else {
            // two lines: the words, then the time left under them (never alone at a bigger size)
            size = min(textBox.height / 2.6, warmupTextMax * d)
            let widest = size * 1.3 + max(width(warming, size), width(s, size))
            if widest > box.width { size *= max(0.45, box.width / widest) }
            lines = [warming, s]
        }
        let f = Ink.font(size, .semibold)
        let lh = size * 1.25
        let textW = lines.map { Ink.width($0, f) }.max() ?? 0
        let gap = size * 0.3
        // the disc as tall as the group it heads (the words and the line under them), in the room the words leave; where
        // that leaves it hardly larger than a line, the small disc beside the first line
        let groupH0 = CGFloat(lines.count) * lh + (withSub ? subSize * 1.3 : 0)
        let tall = min(groupH0 * 0.9, box.width - textW - gap)
        let big = tall >= size * warmupRingRow
        let ds = big ? tall : size * 1.05
        let indent = big ? ds + gap : size * 1.3
        let room = box.width - indent
        let lw = subWidth(line, subSize)
        if withSub, lw > room, lw > 0 { subSize *= room / lw }
        // the disc and its lines as one group, centred in the box (#226, the owner: small widgets "should center too")
        let groupW = indent + max(textW, withSub ? subWidth(line, subSize) : 0)
        let left = box.minX + max(0, (box.width - groupW) / 2)
        let x = left + indent
        let groupH = CGFloat(lines.count) * lh + (withSub ? subSize * 1.3 : 0)
        let top = box.midY - groupH / 2
        let base = top + lh / 2 + size * 0.36
        let discY = big ? top + groupH / 2 - ds / 2 : base - size * 0.36 - ds / 2
        SensorBadge.draw(ctx, x: left, y: discY, h: ds, look, pal, label: false)
        for (i, t) in lines.enumerated() { Ink.draw(ctx, t, x: x, y: base + CGFloat(i) * lh, f, pal.inkSoft) }
        rec.add("value.warmup", CGRect(x: left, y: base - size, width: x + textW - left, height: size), s)
        rec.add("value.warmup.text", nil, title)
        if withSub {
            Ink.draw(
                ctx, line, x: x, y: top + CGFloat(lines.count) * lh + subSize * 1.05,
                Ink.font(subSize, .regular),
                pal.inkSoft)
            if !waiting { rec.add("time.text", nil, line) }
        }
    }

    /// The stacked warm-up (`drawWarmup`), sized to the box: the words on one line or as "Warming up" over "42m", with or
    /// without the line under them, whichever keeps them largest (the line kept while the words stay at least
    /// `warmupMinText`); the disc takes the height left. false = a wide, short box (`warmupWide`) or no fit.
    private static func drawWarmupStacked(
        _ ctx: CGContext, _ box: CGRect, _ look: SensorBadge.Look, _ s: String, _ title: String, _ line: String,
        _ waiting: Bool, _ sub0: CGFloat, _ pal: GraphPalette, d: CGFloat, rec: CardLayout
    ) -> Bool {
        if box.width >= box.height * warmupWide { return false }
        let maxSize = warmupTextMax * d
        let f0 = Ink.font(maxSize, .semibold)
        // the line under the words keeps its share of their size
        let subShare = sub0 / maxSize
        let subUnit = Ink.width(line, Ink.font(sub0, .regular)) / sub0 * subShare
        let options: [[String]] = waiting ? [[title]] : [[title], [look.words.drawn.warmingUp, s]]
        func size(_ lines: [String], _ withSub: Bool) -> CGFloat {
            let wUnit = (lines.map { Ink.width($0, f0) }.max() ?? 0) / maxSize
            let hUnit = CGFloat(lines.count) * 1.2 + 0.5 + warmupStackRing + (withSub ? subShare * 1.45 : 0)
            return min(
                maxSize, box.width / wUnit, box.height / hUnit, withSub ? box.width / subUnit : .greatestFiniteMagnitude
            )
        }
        var pick: ([String], Bool, CGFloat)?
        for withSub in [true, false] {
            let best = options.map { ($0, withSub, size($0, withSub)) }.max { $0.2 < $1.2 }
            if let best, best.2 >= warmupMinText * d {
                pick = best
                break
            }
        }
        guard let (lines, withSub, t) = pick else { return false }
        let f = Ink.font(t, .semibold)
        let subSize = t * subShare
        let sf = Ink.font(subSize, .regular)
        let lh = t * 1.2
        let gap = t * 0.5
        let textH = CGFloat(lines.count) * lh + (withSub ? subSize * 1.45 : 0)
        let ring = min(box.height - textH - gap, box.width * warmupRingShare, warmupRingMax * d)
        let top = box.midY - (ring + gap + textH) / 2
        let cx = box.midX
        SensorBadge.draw(ctx, x: cx - ring / 2, y: top, h: ring, look, pal, label: false)
        let base = top + ring + gap + t * 0.9
        for (i, l) in lines.enumerated() {
            Ink.draw(ctx, l, x: cx - Ink.width(l, f) / 2, y: base + CGFloat(i) * lh, f, pal.inkSoft)
        }
        let titleW = Ink.width(lines[0], f)
        rec.add("value.warmup", CGRect(x: cx - titleW / 2, y: base - t, width: titleW, height: t), s)
        rec.add("value.warmup.text", nil, title)
        if withSub {
            Ink.draw(
                ctx, line, x: cx - Ink.width(line, sf) / 2,
                y: base + CGFloat(lines.count - 1) * lh + subSize * 1.45, sf, pal.inkSoft)
            if !waiting { rec.add("time.text", nil, line) }
        }
        return true
    }

    /// THE drawn trend of `rate` and `band` in `style`, centred at the origin in a `box` square (the card's mark box):
    /// Sukrara's arrow turned to `TrendAngle.deg` (in steps: to the band's angle; doubled at ±3), or the band's stacked
    /// arrows side by side, centred in the `room` they may take (nil = the square).
    static func drawTrend(
        _ ctx: CGContext, rate: Double, band: Int, style: ArrowStyle, box: CGFloat, color: CGColor,
        room: CGFloat? = nil
    ) {
        switch style {
        case .turning, .stepped:
            ctx.saveGState()
            ctx.rotate(by: CGFloat(TrendAngle.markDeg(rate: rate, band: band, style)) * .pi / 180)
            drawArrow(ctx, scale: box * arrowInBox, color: color, double: TrendAngle.isDouble(band: band))
            ctx.restoreGState()
        case .stacked:
            ArrowStack.draw(
                ctx, count: TrendAngle.stack(band: band), size: box * arrowInBox, room: room ?? box, color: color)
        }
    }

    /// The card's arrow's size over its mark box (Android ValueGlyphs.ARROW_IN_BOX).
    static let arrowInBox: CGFloat = 1.05

    /// Same geometry as GlucoseNotification.drawArrow / the menubar TrendArrow: unit arrow pointing +x.
    static func drawArrow(_ ctx: CGContext, scale s: CGFloat, color: CGColor, double: Bool) {
        ctx.setFillColor(color)
        ctx.fill(CGRect(x: -0.42 * s, y: -0.07 * s, width: 0.67 * s, height: 0.14 * s))
        func head(_ tip: CGFloat) {
            let p = CGMutablePath()
            p.move(to: CGPoint(x: tip * s, y: 0)); p.addLine(to: CGPoint(x: (tip - 0.40) * s, y: 0.30 * s))
            p.addLine(to: CGPoint(x: (tip - 0.30) * s, y: 0)); p.addLine(to: CGPoint(x: (tip - 0.40) * s, y: -0.30 * s))
            p.closeSubpath()
            ctx.addPath(p); ctx.fillPath()
        }
        head(0.46)
        if double { head(0.12) }
    }

    /// The card as a bitmap (widgets, PNG evidence): `scale` px per point, y-down.
    /// `overflow`: room around the card in the picture (it is `overflow` larger on every side) for what overflows the
    /// card, such as a ring's laurel or crown; the card itself keeps `size`. `background` fills the whole picture,
    /// the overflow too.
    static func image(
        size: CGSize, scale: CGFloat = 2, readings: [GraphReading], marks: [GraphMark], now: TimeInterval,
        _ st: CardStyle, _ pal: GraphPalette, background: CGColor? = nil, surface: CardSurface,
        metricsOf: ((RingSpec, Bands) -> GlucoseMetrics)? = nil, alerts: CardAlerts = .none,
        overflow: CGFloat = 0, view: ChartView? = nil, part: CardPart = .all
    ) -> CGImage? {
        render(
            size: size, scale: scale, readings: readings, marks: marks, now: now, st, pal, background: background,
            surface: surface, metricsOf: metricsOf, alerts: alerts, overflow: overflow, view: view, part: part
        )?.image
    }

    /// `image` with what it laid out (one drawing for both).
    static func render(
        size: CGSize, scale: CGFloat = 2, readings: [GraphReading], marks: [GraphMark], now: TimeInterval,
        _ st: CardStyle, _ pal: GraphPalette, background: CGColor? = nil, surface: CardSurface,
        metricsOf: ((RingSpec, Bands) -> GlucoseMetrics)? = nil, alerts: CardAlerts = .none,
        overflow: CGFloat = 0, view: ChartView? = nil, part: CardPart = .all
    ) -> (image: CGImage, layout: CardLayout)? {
        let pw = max(16, Int((size.width + 2 * overflow) * scale)),
            ph = max(16, Int((size.height + 2 * overflow) * scale))
        guard
            let ctx = CGContext(
                data: nil, width: pw, height: ph, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.translateBy(x: 0, y: CGFloat(ph))
        ctx.scaleBy(x: scale, y: -scale)
        if let background {
            ctx.setFillColor(background)
            ctx.fill(CGRect(x: 0, y: 0, width: size.width + 2 * overflow, height: size.height + 2 * overflow))
        }
        ctx.translateBy(x: overflow, y: overflow)
        let layout = draw(
            ctx, size: size, readings: readings, marks: marks, now: now, st, pal, surface: surface, part: part,
            metricsOf: metricsOf,
            alerts: alerts, view: view, fontScale: surface.textScale, onClear: background == nil)
        return ctx.makeImage().map { ($0, layout) }
    }
}

/// A believable history (meals with bolus, dawn rise, an afternoon dip, noise), seeded: the same picture every run.
/// Port of the Android gallery's Synthetic (GraphGallery.kt), for widget previews and evidence renders.

// MARK: - Public entry points (every Mac surface draws and words the card only through these)

/// What a card shows at `now`: the history (oldest first is not required), the treatments, the sensor and what the
/// alert rules decided. Never made-up data on a release build: the app fills it from its stores only.
/// The source paused for a known reason that isn't an error: LibreView's maintenance (contracts/sources/health.json
/// `maintenance`, docs/45), `until` its end (epoch s) when Abbott's status page gives one. Once no reading has come for
/// 20 min the value's place says it ("LibreView maintenance" / "until 23:00") and a graph-only card's age pill too,
/// instead of "No reading since" (GlucoseCard.kt `CardPause`).
public struct CardPause: Sendable, Equatable, Codable {
    public var until: TimeInterval?

    public init(until: TimeInterval?) { self.until = until }

    /// The value's place's lines: "LibreView maintenance", then "until 23:00" when its end is known.
    func lines(_ w: CardWords) -> [String] {
        [w.drawn.maintenance] + (until.map { [w.drawn.until(Clock.time(Date(timeIntervalSince1970: $0)))] } ?? [])
    }
}

public struct CardData: Sendable, Equatable, Codable {
    public var readings: [GraphReading]
    public var marks: [GraphMark]
    public var sensor: SensorInfo?
    /// LibreView's maintenance while LibreLinkUp is the source (nil = none): the card says it instead of "No reading
    /// since".
    public var pause: CardPause?
    public var alerts: CardAlerts
    public var now: TimeInterval
    /// The slots' numbers counted over the stored history (`SlotNumbers.of`), so every surface shows the same 7 / 14 /
    /// 30-day rings whatever stretch of `readings` it draws; nil = counted from `readings`.
    public var slots: SlotNumbers?
    /// A pump card's active insulin and state (`PumpCard.of`): the shape takes the main slot; nil = no pump.
    public var pump: PumpCard?

    public init(
        readings: [GraphReading], marks: [GraphMark] = [], sensor: SensorInfo? = nil, alerts: CardAlerts = .none,
        now: TimeInterval, slots: SlotNumbers? = nil, pause: CardPause? = nil, pump: PumpCard? = nil
    ) {
        self.pump = pump
        self.readings = readings
        self.marks = marks
        self.sensor = sensor
        self.pause = pause
        self.alerts = alerts
        self.now = now
        self.slots = slots
    }

    /// The newest reading, or nil.
    public var latest: GraphReading? { readings.max { $0.t < $1.t } }

    /// A slot's numbers: the stored history's for a window longer than `readings` cover (counted for these ranges in
    /// the last day), else counted from `readings` at `now` (exact, also in a widget frame hours ahead). Numbers
    /// counted over these same readings at this same moment are taken as they are: the same count, not done again.
    func metrics(_ spec: RingSpec, _ bands: Bands) -> GlucoseMetrics {
        if let slots, slots.at == now, slots.counted == readings.count, let m = slots.metrics(spec.window, bands) {
            return m
        }
        let covered = readings.map(\.t).min().map { now - $0 } ?? 0
        if spec.window > covered + 3600, let slots, now - slots.at < 86_400, now >= slots.at - 3600,
            let m = slots.metrics(spec.window, bands)
        {
            return m
        }
        return GlucoseMetrics.of(readings, from: now - spec.window, to: now, bands: bands)
    }

    /// The same card with only the readings a chart from `from` to `end` draws, of `history` (its parts oldest first,
    /// one after the other), and the newest one: a frame of a chart that scrolls costs what it shows, however long the
    /// history is. `slots` = its numbers, counted before over all of it.
    public func showing(from: TimeInterval, to end: TimeInterval, of history: [[GraphReading]], slots: SlotNumbers)
        -> CardData
    {
        var card = self
        // a trend, a gap and the y range look a little further than the plot
        card.readings = history.flatMap { $0[$0.firstIndex(from: from - 3600)..<$0.firstIndex(from: end + 3600)] }
        if let latest = history.last(where: { !$0.isEmpty })?.last, (card.readings.last?.t ?? 0) < latest.t {
            card.readings.append(latest)
        }
        var slots = slots
        slots.at = now
        slots.counted = card.readings.count
        card.slots = slots
        return card
    }
}

/// Every slot's numbers (time in range, average, GMI, CV) over the whole stored history, counted once per new reading
/// by the app and handed to every card surface in `CardData.slots` (the widgets get them in their snapshot instead of
/// a month of readings). Android: `MetricsCache` over the stored days.
public struct SlotNumbers: Sendable, Equatable, Codable {
    struct Entry: Sendable, Equatable, Codable {
        var window: TimeInterval
        var bands: Bands
        var metrics: GlucoseMetrics
    }

    var entries: [Entry]
    /// When they were counted (epoch s): the windows end then.
    public var at: TimeInterval
    /// How many readings they were counted over (with `at`: a card drawn over that very history at that moment takes
    /// them as they are instead of counting again; the panel's chart redraws on every scroll step).
    var counted: Int

    /// The numbers for every window a card with any of `configs` can show (its metrics, or the defaults with and
    /// without a pump), over `history` up to `now`. A window that reaches before `history` counts `all`
    /// instead: the stored history's last 90 days when the card holds less (the panel's 31; contracts/graph/metrics/
    /// stored.json), made only for such a window. `counted` stays `history`'s: the panel drawing it takes them as they are.
    public static func of(
        _ history: [GraphReading], now: TimeInterval, configs: [GraphConfig], all: (() -> [GraphReading])? = nil
    ) -> SlotNumbers {
        var entries: [Entry] = []
        var longer: [GraphReading]?
        let first = history.first?.t ?? .infinity
        for config in configs {
            let bands = config.bands.sane()
            let windows = (config.metrics(sendsIob: true) + config.metrics(sendsIob: false)).map(\.window)
                .filter { $0 > 0 }
            for window in windows where !entries.contains(where: { $0.window == window && $0.bands == bands }) {
                var readings = history
                if let all, now - window < first {
                    if longer == nil { longer = all() }
                    readings = longer ?? history
                }
                entries.append(
                    Entry(
                        window: window, bands: bands,
                        metrics: GlucoseMetrics.of(readings, from: now - window, to: now, bands: bands)))
            }
        }
        return SlotNumbers(entries: entries, at: now, counted: history.count)
    }

    func metrics(_ window: TimeInterval, _ bands: Bands) -> GlucoseMetrics? {
        entries.first { $0.window == window && $0.bands == bands }?.metrics
    }

    /// Why a metric of `window` isn't drawn (the card's rule, `GlucoseCard.minCoverage`): the seconds its readings
    /// cover and the seconds it needs; nil = drawn (enough readings) or not counted. Settings › Metrics says it.
    public func need(_ window: TimeInterval) -> (have: TimeInterval, need: TimeInterval)? {
        guard let coverage = entries.first(where: { $0.window == window })?.metrics.tir.coverage,
            coverage < GlucoseCard.minCoverage
        else { return nil }
        return (coverage * window, GlucoseCard.minCoverage * window)
    }
}

extension GlucoseCard {
    /// What a surface shows while there is no reading to show (never a made-up value).
    public static let noValueText = "—"

    /// `surface`'s card at `size` (points) as a bitmap, `scale` px per point, with the app's graph settings `config`
    /// and the placement's `overrides`. `tinted` = a tinted widget rendering mode (accented / vibrant): the card comes
    /// back as a `tintedMask`, the same in light and dark, for the surface to fill with its foreground style.
    /// `overflow`: room around the card for what overflows it (a ring's laurel or crown). `words` = the language it
    /// draws in (the person's). `part`: only that part, for a surface that puts them in boxes of their own.
    public static func image(
        surface: CardSurface, size: CGSize, config: GraphConfig, overrides: PlaceOverrides = PlaceOverrides(),
        data: CardData, unit: GlucoseUnit, dark: Bool, tinted: Bool = false, scale: CGFloat = 2, overflow: CGFloat = 0,
        view: ChartView? = nil, contrast: Bool = false, words: CardWords = .current, part: CardPart = .all
    ) -> CGImage? {
        // tinted: drawn light-on-clear (the dark palette's inks, the tinted decoration), then made a mask
        let palette =
            tinted
            ? Self.palette(surface, dark: true, contrast: contrast).tinted()
            : Self.palette(surface, dark: dark, contrast: contrast)
        var style = surface.style(
            config, overrides, sensor: data.sensor, pause: data.pause, pump: data.pump, words: words)
        style.unit = unit
        let img = image(
            size: size, scale: scale, readings: data.readings, marks: data.marks, now: data.now, style, palette,
            surface: surface, metricsOf: data.metrics, alerts: data.alerts, overflow: overflow, view: view,
            part: part)
        return tinted ? img.flatMap(tintedMask) : img
    }

    /// A desktop widget's picture of `surface` at `size`, `overflow` pt larger on every side (it reaches over the
    /// widget's margins to its edges). In full colour the card is drawn on its own opaque background
    /// (`widgetBackground`) over the whole picture; `tinted` (the system asked for accented / vibrant) gives the
    /// `tintedMask` instead.
    ///
    /// Opaque because of how the dimmed desktop draws a widget (an app in front, #189): it doesn't ask for a tinted
    /// mode, it draws the full-colour widget greyscale, each pixel by its luminance, with its opacity lifted, and the
    /// container background the same way. A dark card on a see-through background turned into light inks on a light
    /// grey card: the value washed out, the dark grid and the faint band came out strongest. On its own dark card the
    /// light inks stay light on dark, and the grid and band, already blended into the card, stay as faint as they look.
    public static func widgetImage(
        surface: CardSurface, size: CGSize, config: GraphConfig, overrides: PlaceOverrides = PlaceOverrides(),
        data: CardData, unit: GlucoseUnit, dark: Bool, tinted: Bool, scale: CGFloat, overflow: CGFloat,
        words: CardWords = .current
    ) -> CGImage? {
        if tinted {
            return image(
                surface: surface, size: size, config: config, overrides: overrides, data: data, unit: unit,
                dark: dark, tinted: true, scale: scale, overflow: overflow, words: words)
        }
        var style = surface.style(
            config, overrides, sensor: data.sensor, pause: data.pause, pump: data.pump, words: words)
        style.unit = unit
        return image(
            size: size, scale: scale, readings: data.readings, marks: data.marks, now: data.now, style,
            palette(surface, dark: dark, contrast: false), background: widgetBackground(dark: dark), surface: surface,
            metricsOf: data.metrics, alerts: data.alerts, overflow: overflow)
    }

    /// A desktop widget's container background: the card's own colour, opaque (`widgetImage`).
    public static func widgetBackground(dark: Bool) -> CGColor { GraphPalette.of(dark: dark).bg }

    /// A tinted widget's card: white, its opacity how strongly each pixel shows (the pixel's brightness, its largest
    /// channel, × its opacity), no colour of its own, for the widget to fill with the system's primary ink (template
    /// image) when the system asks for accented / vibrant rendering. The brightness rather than the luminance keeps a
    /// range colour (a red value, a green arc) as strong as the grey ink it stands for, while the grid and band keep the
    /// tinted palette's faintness. (The dimmed desktop doesn't ask for these modes: `widgetImage`.)
    static func tintedMask(_ img: CGImage) -> CGImage? {
        let w = img.width, h = img.height
        guard
            let ctx = CGContext(
                data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue),
            let base = ctx.data
        else { return nil }
        ctx.draw(img, in: CGRect(x: 0, y: 0, width: w, height: h))
        let px = base.bindMemory(to: UInt8.self, capacity: w * h * 4)
        for i in stride(from: 0, to: w * h * 4, by: 4) {
            // premultiplied: the largest channel is already brightness × opacity
            let v = max(px[i], px[i + 1], px[i + 2])
            px[i] = v; px[i + 1] = v; px[i + 2] = v; px[i + 3] = v
        }
        return ctx.makeImage()
    }

    /// The panel's card sits on a recessed module: its grid (and with Increase Contrast its secondary ink) is stronger.
    static func palette(_ surface: CardSurface, dark: Bool, contrast: Bool) -> GraphPalette {
        let p = GraphPalette.of(dark: dark)
        return surface == .menubarCard ? p.onModule(contrast: contrast) : surface.onWatch ? p.onBlack() : p
    }

    /// The room every surface leaves around the card, on every side, for what the card draws past its edges: a ring's
    /// laurel, flowers and crown, the value's digits overhanging the card's left edge (#181: the panel cut them). The
    /// renderer keeps all its ink within it (`OverflowTests`).
    public static let overflowRoom: CGFloat = 12

    /// What a pressable, scrollable card (the panel) needs from one drawing: the card as a bitmap (as `image`, with
    /// `overflowRoom` around the card on every side: place it that much past the card's frame), and where it drew its
    /// plot, the "Now" pill (while `view` scrolls or zooms it) and its status pill (Eat carbs, Take insulin, a mute),
    /// in points from the card's top left; nil when not drawn. The panel turns gestures over the plot into a
    /// `ChartView` and puts its buttons on the pills. One drawing per frame: a scroll redraws only this.
    public struct Picture {
        public let image: CGImage?
        public let plot: CGRect?
        public let now: CGRect?
        /// Where it says which day it looks at (`ChartView.saysDay`).
        public var day: CGRect? = nil
        /// Where the plot ends without easing (`ChartView.plotInset` is eased towards it): pt above the card's bottom.
        public var plotInset: CGFloat? = nil
        /// Where the pill under or beside the value is, whichever it is (an alert's, the pump's, the ended sensor's).
        public let pill: CGRect?
        /// The alert status whose pill that is (`StatusBadge.shown`); `.none` = the pump's or the sensor's, or no pill.
        public let pillStatus: AlertStatus
        /// The pump's active-insulin shape (its slot) and the badge stack (`chart.pump.badges`): the Pump page opens
        /// from them (S3); nil = not drawn.
        public var pumpShape: CGRect? = nil
        public var pumpBadges: CGRect? = nil
        /// The room around the card in `image`, on every side (`overflowRoom`).
        public var overflow: CGFloat { GlucoseCard.overflowRoom }
    }

    /// `motion` = the panel's pump motion while it runs (`CardMotion`; nil = still).
    public static func picture(
        surface: CardSurface, size: CGSize, config: GraphConfig, data: CardData, unit: GlucoseUnit, dark: Bool,
        scale: CGFloat = 2, view: ChartView? = nil, contrast: Bool = false, words: CardWords = .current,
        motion: CardMotion? = nil
    ) -> Picture {
        var style = surface.style(
            config, PlaceOverrides(), sensor: data.sensor, pause: data.pause, pump: data.pump, words: words)
        style.unit = unit
        style.motion = motion
        func laid(_ style: CardStyle) -> (image: CGImage, layout: CardLayout)? {
            render(
                size: size, scale: scale, readings: data.readings, marks: data.marks, now: data.now, style,
                Self.palette(surface, dark: dark, contrast: contrast), surface: surface, metricsOf: data.metrics,
                alerts: data.alerts, overflow: overflowRoom, view: view)
        }
        var r = laid(style)
        // What to do now counts more than a metric: where the watch's first page has no room for the pill's words, the metric goes
        if surface == .watchApp, style.maxSlots > 0,
            let said = StatusBadge.card(data.alerts.status, pump: style.pump, now: data.now, words: words)
        {
            let pill = r?.layout.first("value.status")?.box ?? .zero
            if pill.isEmpty || pill.width < StatusBadge.width(said, h: pill.height, short: true) - 0.5 {
                (style.maxSlots, style.pillSays) = (0, true)
                let alone = laid(style)
                if (alone?.layout.first("value.status")?.box?.width ?? 0) > pill.width + 1 { r = alone }
            }
        }
        let els = r?.layout.elements ?? []
        // the shape's slot: the first "slot" after its "slot.pump" (the slot's record follows its drawing)
        let shape = els.firstIndex { $0.name == "slot.pump" }.flatMap { i in
            els[i...].first { $0.name == "slot" }?.box
        }
        // an alert's, a pump's and a value's ended sensor's pill, else the one under "Sensor ended"
        let pill = r?.layout.first("value.status")?.box
        return Picture(
            image: r?.image, plot: r?.layout.first("chart.plot")?.box, now: r?.layout.first("chart.now")?.box,
            day: r?.layout.first("chart.day")?.box,
            plotInset: r?.layout.first("chart.plot.natural")?.box.map { size.height - $0.maxY },
            pill: pill ?? r?.layout.first("value.pill")?.box,
            pillStatus: pill == nil ? .none : StatusBadge.shown(data.alerts.status, pump: data.pump, now: data.now),
            pumpShape: shape,
            pumpBadges: r?.layout.first("chart.pump.badges")?.box)
    }

    /// The length of `surface`'s chart window (s) with `config`: what a zoom starts from (nil = no chart).
    public static func chartSpan(surface: CardSurface, config: GraphConfig) -> TimeInterval? {
        surface.style(config, PlaceOverrides(), sensor: nil).graph?.window
    }

    /// The y range (mg/dL) `surface`'s chart draws for the window ending at `end` with length `span` (nil = its
    /// own): a scrolling surface eases `ChartView.y` towards it, so the scale never jumps.
    public static func yRange(
        surface: CardSurface, config: GraphConfig, readings: [GraphReading], end: TimeInterval, span: TimeInterval?
    ) -> ClosedRange<Double>? {
        guard var g = surface.style(config, PlaceOverrides(), sensor: nil).graph else { return nil }
        if let span { g.window = span }
        return yRange(readings, end: end, g)
    }

    /// Draws `part` of `surface`'s card into `ctx` (y-down, points) at `size`: for surfaces that paint into a view.
    public static func draw(
        surface: CardSurface, in ctx: CGContext, size: CGSize, part: CardPart = .all, config: GraphConfig,
        overrides: PlaceOverrides = PlaceOverrides(), data: CardData, unit: GlucoseUnit, dark: Bool,
        words: CardWords = .current
    ) {
        var style = surface.style(
            config, overrides, sensor: data.sensor, pause: data.pause, pump: data.pump, words: words)
        style.unit = unit
        draw(
            ctx, size: size, readings: data.readings, marks: data.marks, now: data.now, style,
            palette(surface, dark: dark, contrast: false), surface: surface,
            part: part, metricsOf: data.metrics, alerts: data.alerts, fontScale: surface.textScale)
    }

    /// The value's decision for text places (the menu bar title, notifications): the state, the value in `unit`, the
    /// strike and the trend mark, from the same rule the card draws with.
    /// `surface` = the registered place asking (contracts/graph/surfaces/surfaces.json; tools/check `card-surface`).
    /// `words` = the language of a warm-up's time left (`GlucoseLook.warmup`).
    public static func face(
        _ data: CardData, unit: GlucoseUnit, surface: CardSurface, words: CardWords = .current
    ) -> GlucoseLook {
        let latest = data.latest
        return face(
            latest, now: data.now,
            sensor: SensorBadge.look(data.sensor, now: data.now, latest: latest?.t, words: words),
            format: { unit.cardText($0) })
    }

    /// The colour the card gives its value, for a place that writes the text itself (the iPhone's Dynamic Island); nil =
    /// nothing to colour: no value, or an old one.
    public static func valueColor(_ data: CardData, config: GraphConfig, dark: Bool) -> CGColor? {
        guard let latest = data.latest, !Freshness.of(latest, now: data.now).strike,
            Freshness.of(latest, now: data.now).showValue
        else { return nil }
        return GraphPalette.of(dark: dark).at(config.bands.sane(), Double(latest.sgv))
    }

    /// The value's range and its trend in words, "High, rising" ("Alta, subiendo"), for a place that writes them beside the number
    /// (`CardStyle.rangeSaid`), in VoiceOver's own words, the trend as its arrow points (`TrendAngle.seen`); nil = the card says no range either: no value, or an old one.
    public static func rangeAndTrend(_ data: CardData, config: GraphConfig, words w: CardWords = .current) -> String? {
        guard let latest = data.latest, valueColor(data, config: config, dark: true) != nil else { return nil }
        let look = face(
            latest, now: data.now, sensor: SensorBadge.look(data.sensor, now: data.now, latest: latest.t, words: w),
            format: { "\($0)" })
        guard look.state == .value else { return nil }
        let trend =
            look.trend == .arrow
            ? look.band.map { w.trend(TrendAngle.seen(rate: look.rate, band: $0, config.drawnArrows)) } : nil
        return w.sentence([w.range(latest.sgv, config.bands.sane()), trend].compactMap(\.self).joined(separator: ", "))
    }

    /// What VoiceOver says for `surface`'s card with the user's settings `config` (its ranges and chart window):
    /// "112 milligrams per decilitre, falling, in range, 2 min ago. Eat carbs. Last 12 hours: 82% in range, 3% below,
    /// 15% above" (`A11y`; Android's A11y.card). The menu bar title says the value sentence only.
    public static func accessibilityLabel(
        _ data: CardData, unit: GlucoseUnit, surface: CardSurface, config: GraphConfig,
        overrides: PlaceOverrides = PlaceOverrides(), words: CardWords = .current
    ) -> String {
        A11y.card(
            data, unit: unit, surface: surface,
            style: surface.style(
                config, overrides, sensor: data.sensor, pause: data.pause, pump: data.pump, words: words), words: words)
    }
}
