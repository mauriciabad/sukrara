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
    enum Style: String { case full, big, band, corner, card }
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

    /// How much black makes the cover's bright parts as dark as the card's dark background.
    static func dim(_ bright: CGFloat, to goal: CGFloat = 0.13) -> CGFloat { min(0.9, max(0.5, 1 - goal / max(bright, 0.01))) }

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
                }
                out.metric = Double(side * 0.39 * 0.72)
            } else {
                let l = part(.slots, box, style(nil, metrics: n))
                out.metric = Double((l.first("slot")?.box?.height ?? 0) * 0.39 * 0.72)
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
                _ = part(.graph, box, st, cut, d: text / 10)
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
            let all = CGRect(x: 0, y: 0, width: 100, height: 100)
            g.setFillColor(CGColor(gray: 0, alpha: a))
            g.fill(all)
            g.saveGState()
            g.setBlendMode(.darken)
            g.setFillColor(CGColor(srgbRed: 0.17, green: 0.17, blue: 0.17, alpha: 1))
            g.fill(all)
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
        case .big:
            // the number alone on its row, as wide as the cover; the arrow and the metrics under it, the mini graph last.
            // Once old it is the card's own smaller one, struck, with its time: never the biggest thing on the cover
            veil(dim(art.bright()))
            let top = CGRect(x: 6, y: 5, width: 88, height: 34), row = CGRect(x: 6, y: 42, width: 88, height: 26)
            let current = (fr == .fresh || fr == .late) && data.latest != nil
            if current, let last = data.latest {
                bigNumber(g, scene, last, &out, box: top)
                let color = pal.at(GraphConfig().bands, last.v)
                var x = row.minX
                if let rate = last.rate, let band = last.trendBand {
                    let box: CGFloat = 29
                    g.saveGState()
                    g.translateBy(x: x + box / 2, y: row.midY)
                    GlucoseCard.drawTrend(g, rate: rate, band: band, style: .turning, box: box, color: color)
                    g.restoreGState()
                    out.arrow = Double(box) * 0.924
                    x += box + 2
                }
                // a late reading's time takes the second metric's place
                if fr == .late {
                    let f = Ink.font(7, .semibold)
                    Ink.draw(g, Freshness.timeText(last.t, now: data.now), x: x, y: row.midY + 2.5, f, valuePal.inkSoft)
                }
            } else {
                value(CGRect(x: 7, y: 6, width: 87, height: 30))
            }
            let n = fr == .late ? min(look.metrics, 1) : look.metrics
            let mw: CGFloat = n == 2 ? 57 : 27
            metrics(CGRect(x: 94 - mw, y: row.minY, width: mw, height: row.height), n)
            chart(CGRect(x: 6, y: 71, width: 88, height: 24), look.chart, labels: false, hours: look.hours)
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
            let vh: CGFloat = hasChart ? 24 : 26
            let n = look.metrics
            let mw: CGFloat = n == 0 ? 0 : n == 1 ? 23.5 : 49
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
            g.setFillColor(CGColor(srgbRed: 0.06, green: 0.06, blue: 0.07, alpha: 0.86))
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

    /// The number alone, in the text and colour the renderer decides (`GlucoseCard.face`), as large as `box` lets it.
    private static func bigNumber(
        _ g: CGContext, _ scene: Scene, _ r: GraphReading, _ out: inout Measured, box: CGRect
    ) {
        let face = GlucoseCard.face(r, now: Scene.now, sensor: nil, format: { scene.unit.cardText($0) })
        guard let s = face.text else { return }
        let cap = CTFontGetCapHeight(Ink.font(100, .bold, rounded: true)) / 100
        var size = box.height / cap
        let w = Ink.width(s, Ink.font(size, .bold, rounded: true))
        if w > box.width { size *= box.width / w }
        let h = size * cap
        Ink.draw(
            g, s, x: box.minX - size * 0.03, y: box.midY + h / 2, Ink.font(size, .bold, rounded: true),
            pal.at(GraphConfig().bands, r.v))
        out.number = Double(h)
        out.text = s
    }
}
