// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreGraphics
import Foundation
import SukraraCore

@testable import SukraraGraph

/// One way to draw the glucose on a cover: 100 × 100 units, y down.
struct Look {
    enum Style: String { case full, big, bigTop, band, corner, card }
    enum Chart: String { case none, mini, graph }
    var style = Style.full
    var chart = Chart.mini
    var metrics = 1
    var labels = false
    /// The graph's hours (the mini graph is always the last 3).
    var hours = 3.0
    var id: String { "\(style.rawValue)-\(chart.rawValue)-m\(metrics)\(labels ? "-labels" : "")\(chart == .graph && hours != 3 ? "-\(Int(hours))h" : "")" }
}

/// What a cover shows and how large it came out, in units (= % of the cover's side).
struct Measured: Codable {
    var file: String
    var number = 0.0, arrow = 0.0, metric = 0.0, label = 0.0
    /// How much a number too wide was squeezed (1 = not).
    var squeeze = 1.0
    var text = ""
}

enum Cover {
    /// Units per dp the parts are drawn with: a cover is a 140 dp card.
    static let d: CGFloat = 100 / 140
    /// The axis labels' text size: the smallest that still reads at 70 cm on a 60 mm cover (16 arc minutes).
    static let labelSize: CGFloat = 6.4

    /// The card's own dark palette over the dimmed cover: no background of its own, and its stronger greys (the Mac's
    /// *Increase contrast*), since a cover shows through.
    static let pal: GraphPalette = {
        var p = GraphPalette.of(dark: true).onModule(contrast: true)
        p.bg = p.bg.copy(alpha: 0)!
        return p
    }()
    /// The value's: an old one in the card's own quieter grey.
    static let valuePal: GraphPalette = { var p = pal; p.inkSoft = GraphPalette.of(dark: true).inkSoft; return p }()
    /// The graph cuts the gap around its newest dot instead of painting it.
    static let cut: GraphPalette = { var p = pal; p.knockout = true; return p }()

    /// How much black makes the cover's bright parts darker than the card's dark background: there every range's colour,
    /// the dark red of very low too, keeps a contrast of 3:1 on any cover.
    static func dim(_ bright: CGFloat, to goal: CGFloat = 0.12) -> CGFloat { min(0.9, max(0.5, 1 - goal / max(bright, 0.01))) }

    static func draw(_ g: CGContext, _ art: Art, _ look: Look, _ scene: Scene, words: CardWords = .en) -> Measured {
        var out = Measured(file: "")
        let data = scene.data
        let fr = Freshness.of(data.latest, now: data.now)
        art.draw(g)
        g.saveGState()
        defer { g.restoreGState() }
        g.clip(to: CGRect(x: 0, y: 0, width: 100, height: 100))

        func style(_ graph: GraphStyle?, metrics: Int) -> CardStyle {
            var c = GraphConfig()
            c.metricsShown = metrics
            c.ringMarks = false
            var st = c.cardStyle(graph: graph)
            st.sensor = data.sensor
            // the rate under it can't be read in a car
            var pump = data.pump
            if !scene.showRate { pump?.rate = nil }
            st.pump = pump
            st.unit = scene.unit
            st.words = words
            st.slotShare = 0.62
            st.ground = CGColor(srgbRed: 0.09, green: 0.09, blue: 0.1, alpha: 1)
            // the number, its colour and its place on the graph say the range; no room for the word too
            st.rangeSaid = true
            return st
        }
        /// A part of the card in a box of its own, as the lock screen's widget puts them (`LockWidgetArt`).
        func part(_ p: CardPart, _ box: CGRect, _ st: CardStyle, _ palette: GraphPalette = pal, d: CGFloat = Cover.d) -> CardLayout {
            g.saveGState()
            defer { g.restoreGState() }
            g.translateBy(x: box.minX, y: box.minY)
            return GlucoseCard.draw(
                g, size: box.size, readings: data.readings, marks: [], now: data.now, st, palette, d: d,
                surface: .test, part: p, metricsOf: Scene.metrics)
        }
        func value(_ box: CGRect) {
            let l = part(.value, box, style(nil, metrics: 0), valuePal)
            out.number = Double(l.first("value.number")?.box?.height ?? 0)
            out.arrow = Double((l.first("value.trend")?.box?.height ?? 0) * 0.924)
            out.text = l.first("value.number")?.info ?? l.elements.first?.name ?? ""
        }
        /// The height of `item`'s digits in a slot `side` wide, the smallest of those shown (measured on the drawings).
        func digits(_ item: SlotItem, _ side: CGFloat) {
            let share: CGFloat = if case .pump = item { 0.32 } else { 0.27 }
            out.metric = out.metric == 0 ? Double(side * share) : min(out.metric, Double(side * share))
        }
        func metrics(_ box: CGRect, _ n: Int, column: Bool = false) {
            guard n > 0 else { return }
            if column {
                // the main one on top, each in a square of its own
                let side = min(box.width, (box.height - CGFloat(n - 1) * 3) / CGFloat(n))
                let total = CGFloat(n) * side + CGFloat(n - 1) * 3
                let all = GlucoseCard.arranged(
                    style(nil, metrics: n), now: data.now, last: nil, n: n, pill: false, pal, Scene.metrics)
                for (i, item) in all.items.enumerated() {
                    let c = CGPoint(x: box.maxX - side / 2, y: box.midY - total / 2 + side / 2 + CGFloat(i) * (side + 3))
                    _ = Slots.draw(
                        g, item, center: c, radius: side / 2, now: data.now, pal, d: d, unit: scene.unit, words: words)
                    digits(item, side)
                }
            } else {
                let l = part(.slots, box, style(nil, metrics: n))
                let all = GlucoseCard.arranged(
                    style(nil, metrics: n), now: data.now, last: nil, n: n, pill: false, pal, Scene.metrics
                ).items
                for (item, el) in zip(all, l.all("slot")) { digits(item, el.box?.height ?? 0) }
            }
        }
        func chart(_ box: CGRect, _ kind: Look.Chart, labels: Bool, hours: Double, text: CGFloat? = nil) {
            let text = text ?? (labels ? Cover.labelSize : 12.5 * Cover.d)
            switch kind {
            case .none: break
            case .graph:
                var gs = GraphStyle()
                gs.window = hours * 3600
                gs.side = false
                gs.axisLabels = labels
                gs.treatments = false
                gs.lines = []
                gs.gridHours = labels ? 1 : 0
                gs.pumpArea = false
                gs.pumpLine = []
                gs.unit = scene.unit
                gs.words = words
                var st = style(gs, metrics: 0)
                st.sensorTime = false
                st.pump = nil
                // once the value is struck or gone the graph dims too (its own dot stays in its range's colour)
                g.oneLayer(alpha: fr.strike || !fr.showValue ? Freshness.AgeMark.dimAlpha : 1) {
                    _ = part(.graph, box, st, cut, d: text / 10)
                }
                if labels { out.label = Double(text * 0.72) }
            case .mini:
                guard let last = data.latest, fr.showGraph else { return }
                let b = GraphConfig().bands
                CoverSpark.draw(
                    g, box, readings: data.readings, now: data.now, bands: b, stale: fr.strike || !fr.showValue,
                    trend: last.rate != nil, ink: pal.ink,
                    soft: pal.inkSoft, dot: fr.strike || !fr.showValue ? pal.inkSoft : pal.at(b, last.v),
                    band: pal.tight.a(CGFloat(0.16)), labels: labels, text: text, format: { scene.unit.cardText($0) })
                if labels { out.label = Double(text * 0.72) }
            }
        }
        // the whole cover as dark as the card's background: dimmed by its bright parts, then what still shines (a moon on
        // a night sky) held down to that too
        func veil(_ a: CGFloat) {
            g.setFillColor(CGColor(gray: 0, alpha: a))
            g.fill(CGRect(x: 0, y: 0, width: 100, height: 100))
            hold(from: 0)
        }
        func hold(from y: CGFloat) {
            g.saveGState()
            g.setBlendMode(.darken)
            g.setFillColor(CGColor(srgbRed: 0.12, green: 0.12, blue: 0.12, alpha: 1))
            g.fill(CGRect(x: 0, y: y, width: 100, height: 100 - y))
            g.restoreGState()
        }

        switch look.style {
        case .full:
            veil(dim(art.bright()))
            let v = CGRect(x: 7, y: 6, width: 87, height: 28)
            value(v)
            let n = look.metrics
            if n == 0 {
                chart(CGRect(x: 6, y: 40, width: 88, height: 54), look.chart, labels: look.labels, hours: look.hours)
            } else if look.chart == .none {
                metrics(CGRect(x: 6, y: 46, width: 88, height: 40), n)
            } else {
                let w: CGFloat = n == 1 ? 25 : 25
                metrics(CGRect(x: 94 - w, y: 40, width: w, height: 54), n, column: true)
                chart(CGRect(x: 6, y: 40, width: 88 - w - 4, height: 54), look.chart, labels: look.labels, hours: look.hours)
            }
        case .card:
            // the card as it is, all of it: what exists today with nothing added
            veil(dim(art.bright()))
            var gs = GraphStyle()
            gs.window = look.hours * 3600
            gs.axisLabels = look.labels
            gs.unit = scene.unit
            _ = part(.all, CGRect(x: 6, y: 6, width: 88, height: 88), style(gs, metrics: look.metrics))
        case .big, .bigTop:
            // The number alone on its row, as wide as the cover and 41 % of its height: what a 23 mm cover in the
            // instrument cluster needs. The top right corner stays free: a badge covers 75 to 96 % across
            // and 4 to 24 % down (measured on a photo of the Ora 5's cluster with CarPlay).
            // `big`: the arrow, the mini graph and the main metric in one row under it.
            // `bigTop`: the arrow and the main metric over it, the mini graph and the second metric under it.
            veil(dim(art.bright()))
            let under = look.style == .big
            let numberBox = CGRect(x: 4, y: under ? 25 : 27.5, width: 92, height: 41)
            let current = (fr == .fresh || fr == .late) && data.latest != nil
            // once old: the card's own smaller number, struck, with its time; never the biggest thing on the cover
            if current, let last = data.latest {
                bigNumber(g, scene, last, &out, box: numberBox)
            } else {
                value(under ? CGRect(x: 6, y: 26, width: 88, height: 36) : CGRect(x: 6, y: 32, width: 88, height: 34))
            }
            let side: CGFloat = under ? 26 : 22
            let rowY: CGFloat = under ? 70.5 : 2.5
            if current, let last = data.latest, let rate = last.rate, let band = last.trendBand {
                g.saveGState()
                g.translateBy(x: 5 + side / 2, y: rowY + side / 2)
                GlucoseCard.drawTrend(
                    g, rate: rate, band: band, style: .turning, box: side * 1.05, color: pal.at(GraphConfig().bands, last.v))
                g.restoreGState()
                out.arrow = Double(side * 1.05 * 0.924)
            }
            func slot(_ i: Int, _ box: CGRect) {
                let items = GlucoseCard.arranged(
                    style(nil, metrics: look.metrics), now: data.now, last: nil, n: look.metrics, pill: false, pal,
                    Scene.metrics
                ).items
                guard i < items.count else { return }
                _ = Slots.draw(
                    g, items[i], center: CGPoint(x: box.midX, y: box.midY), radius: box.width / 2, now: data.now, pal, d: d,
                    unit: scene.unit, words: words)
                digits(items[i], box.width)
            }
            let late = fr == .late ? data.latest.map { Freshness.timeText($0.t, now: data.now) } : nil
            if under {
                if let late { Ink.draw(g, late, x: 6, y: 16, Ink.font(12, .semibold), valuePal.inkSoft) }
                slot(0, CGRect(x: 95 - side, y: rowY, width: side, height: side))
                if look.metrics > 1 {
                    slot(1, CGRect(x: 95 - 2 * side - 3, y: rowY, width: side, height: side))
                } else {
                    let left: CGFloat = current ? 5 + side + 4 : 6
                    let right: CGFloat = look.metrics == 0 ? 95 : 95 - side - 4
                    chart(CGRect(x: left, y: 71, width: right - left, height: 25), look.chart, labels: false, hours: look.hours)
                }
            } else {
                slot(0, CGRect(x: current ? 8 + side : 5, y: rowY, width: side, height: side))
                let second = look.metrics > 1 && late == nil
                if second { slot(1, CGRect(x: 95 - side, y: 74, width: side, height: side)) }
                if let late { Ink.draw(g, late, x: 95, y: 88, Ink.font(8.5, .semibold), valuePal.inkSoft, align: 1) }
                chart(
                    CGRect(x: 5, y: 74, width: second || late != nil ? 90 - side - 16 * (late == nil ? 0 : 1) - 4 : 90, height: 23),
                    look.chart, labels: false, hours: look.hours)
            }
        case .band:
            // the lower half, dark where the glucose is; the cover's upper half stays as it is
            let hasChart = look.chart != .none
            let top: CGFloat = hasChart ? 45 : 64
            let a = dim(art.bright(from: top))
            let grad = CGGradient(
                colorsSpace: CGColorSpace(name: CGColorSpace.sRGB)!,
                colors: [CGColor(gray: 0, alpha: 0), CGColor(gray: 0, alpha: a), CGColor(gray: 0, alpha: a)] as CFArray,
                locations: [0, 0.22, 1])!
            g.drawLinearGradient(
                grad, start: CGPoint(x: 0, y: top - 8), end: CGPoint(x: 0, y: 100), options: [])
            hold(from: top - 8 + 0.22 * (108 - top))
            let vh: CGFloat = hasChart ? 24 : 26
            let n = look.metrics
            let mw: CGFloat = n == 0 ? 0 : n == 1 ? 23.5 : 50
            let vTop: CGFloat = hasChart ? top + 3 : 69
            value(CGRect(x: 6, y: vTop, width: 88 - mw - (n > 0 ? 3 : 0), height: vh))
            metrics(CGRect(x: 94 - mw, y: vTop, width: mw, height: vh), n)
            chart(CGRect(x: 6, y: top + 29, width: 88, height: 23), look.chart, labels: look.labels, hours: look.hours)
        case .corner:
            let hasChart = look.chart != .none
            let n = look.metrics
            let digits = scene.unit == .mmol ? 2.35 : (data.latest?.sgv ?? 100) > 99 ? 1.95 : 1.35
            let vh: CGFloat = 24
            let vw = vh * 1.18 * (digits + 0.72)
            let mw: CGFloat = n == 0 ? 0 : CGFloat(n) * 23.5 + 4
            let w = min(92, max(vw, hasChart ? 58 : 0) + mw + 10), h: CGFloat = hasChart ? 54 : 32
            let box = CGRect(x: 4, y: 96 - h, width: w, height: h)
            g.setFillColor(CGColor(srgbRed: 0.06, green: 0.06, blue: 0.07, alpha: 0.93))
            g.addPath(CGPath(roundedRect: box, cornerWidth: 9, cornerHeight: 9, transform: nil))
            g.fillPath()
            let inner = box.insetBy(dx: 5, dy: 4)
            value(CGRect(x: inner.minX, y: inner.minY, width: inner.width - mw, height: vh))
            metrics(CGRect(x: inner.maxX - mw + 2, y: inner.minY, width: max(mw - 2, 1), height: vh), n)
            chart(
                CGRect(x: inner.minX, y: inner.minY + vh + 3, width: inner.width, height: inner.height - vh - 3), look.chart,
                labels: look.labels, hours: look.hours)
        }
        return out
    }

    /// The number alone (its width comes back), in the text and colour the renderer decides (`GlucoseCard.face`), as tall as `box`. What is too
    /// wide ("12.4", "288") is squeezed: it stands in for a narrower cut of the same font, which the app would need.
    @discardableResult
    static func bigNumber(
        _ g: CGContext, _ scene: Scene, _ r: GraphReading, _ out: inout Measured, box: CGRect, ink colour: CGColor? = nil
    ) -> CGFloat {
        let face = GlucoseCard.face(r, now: Scene.now, sensor: nil, format: { scene.unit.cardText($0) })
        guard let s = face.text else { return 0 }
        let cap = CTFontGetCapHeight(Ink.font(100, .bold, rounded: true)) / 100
        let font = Ink.font(box.height / cap, .bold, rounded: true)
        let ink = Ink.bounds(s, font)
        let squeeze = min(1, box.width / ink.width)
        g.saveGState()
        g.translateBy(x: box.minX, y: box.maxY)
        g.scaleBy(x: squeeze, y: 1)
        Ink.draw(g, s, x: -ink.minX, y: 0, font, colour ?? pal.at(GraphConfig().bands, r.v))
        g.restoreGState()
        out.number = Double(box.height)
        out.squeeze = Double(squeeze)
        out.text = s
        return ink.width * squeeze
    }
}
