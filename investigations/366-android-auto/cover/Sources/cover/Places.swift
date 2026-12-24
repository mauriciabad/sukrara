// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

@testable import SukraraGraph

/// A cover made for one place of the car, 100 units wide, y down.
///
/// - `player`: the square one, shown whole and bright (the full player, the instrument cluster, Android Auto's new look).
/// - `card`: the tall one for the older side card, which fills itself with it, dims it and puts its title and buttons on
///   the lower part. All that matters is in the card's free part on every screen (docs in LAYOUT.md) and also in the
///   middle square of the picture, so a place that cuts it square loses nothing.
struct Place {
    enum Kind: String { case player, card }
    enum Tone: String { case range, light }
    var kind = Kind.player
    /// The numbers' ink: the range's colour, or white with the range's colour lightened in the arrow and the graph, for
    /// a place that dims the picture.
    var tone = Tone.range

    /// The card on a 1280 × 720 screen: 410 × 700.
    static let tall: CGFloat = 100 * 700 / 410
    var height: CGFloat { kind == .card ? Self.tall : 100 }
    /// Where the middle square begins.
    var top: CGFloat { (height - 100) / 2 }
    /// In a card everything ends here (in the middle square), above the title on every screen measured.
    static let end: CGFloat = 64
}

extension Cover {
    enum Style: String, CaseIterable { case number, mini, graph, half, corner }

    static func draw(
        _ g: CGContext, _ art: Art, _ style: Style, metrics: Int = 2, labels: Bool = false, at place: Place, _ scene: Scene,
        words: CardWords = .en
    ) -> Measured {
        var out = Measured(file: "")
        let data = scene.data
        let fr = Freshness.of(data.latest, now: data.now)
        let current = (fr == .fresh || fr == .late) && data.latest != nil
        let old = fr.strike || !fr.showValue
        let card = place.kind == .card
        let bands = GraphConfig().bands

        // the music's cover, as large as the picture; dark where the glucose is
        g.saveGState()
        defer { g.restoreGState() }
        g.clip(to: CGRect(x: 0, y: 0, width: 100, height: place.height))
        g.saveGState()
        g.translateBy(x: 50 - place.height / 2, y: 0)
        g.scaleBy(x: place.height / 100, y: place.height / 100)
        art.draw(g)
        g.restoreGState()
        g.translateBy(x: 0, y: place.top)
        let dark = dim(art.bright())
        /// Dark in the rows `a`…`b`, gone `soft` units further.
        func shade(_ a: CGFloat, _ b: CGFloat, soft: CGFloat = 14, rest: CGFloat = 0) {
            let top = -place.top, h = place.height
            let at = { (y: CGFloat) in (y - top) / h }
            var stops: [(CGFloat, CGFloat)] = []
            if a > top { stops += [(max(0, at(a - soft)), rest), (at(a), dark)] } else { stops += [(0, dark)] }
            if b < top + h { stops += [(at(b), dark), (min(1, at(b + soft)), rest)] } else { stops += [(1, dark)] }
            let grad = CGGradient(
                colorsSpace: CGColorSpace(name: CGColorSpace.sRGB)!, colors: stops.map { CGColor(gray: 0, alpha: $0.1) } as CFArray,
                locations: stops.map(\.0))!
            g.drawLinearGradient(
                grad, start: CGPoint(x: 0, y: top), end: CGPoint(x: 0, y: top + h),
                options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
            // what still shines there (a moon on a night sky) held down too
            g.saveGState()
            g.setBlendMode(.darken)
            g.setFillColor(CGColor(srgbRed: 0.12, green: 0.12, blue: 0.12, alpha: 1))
            g.fill(CGRect(x: 0, y: a, width: 100, height: b - a))
            g.restoreGState()
        }

        func lightened(_ c: CGColor) -> CGColor {
            guard place.tone == .light, let p = c.components, p.count >= 3 else { return c }
            return CGColor(srgbRed: p[0] * 0.55 + 0.45, green: p[1] * 0.55 + 0.45, blue: p[2] * 0.55 + 0.45, alpha: 1)
        }
        func cardStyle(_ n: Int, graph: GraphStyle? = nil) -> CardStyle {
            var c = GraphConfig()
            c.metricsShown = n
            c.ringMarks = false
            var st = c.cardStyle(graph: graph)
            st.sensor = data.sensor
            var pump = data.pump
            pump?.rate = nil
            st.pump = pump
            st.unit = scene.unit
            st.words = words
            st.rangeSaid = true
            return st
        }
        let items = GlucoseCard.arranged(
            cardStyle(metrics), now: data.now, last: nil, n: metrics, pill: false, pal, Scene.metrics
        ).items
        func slot(_ i: Int, _ r: CGRect) {
            guard i < items.count else { return }
            _ = Slots.draw(
                g, items[i], center: CGPoint(x: r.midX, y: r.midY), radius: r.width / 2, now: data.now, pal, d: d,
                unit: scene.unit, words: words)
            let share: CGFloat = if case .pump = items[i] { 0.32 } else { 0.27 }
            let digits = Double(r.width * share)
            out.metric = out.metric == 0 ? digits : min(out.metric, digits)
        }
        func arrow(_ c: CGPoint, _ side: CGFloat) {
            guard current, let last = data.latest, let rate = last.rate, let band = last.trendBand else { return }
            g.saveGState()
            g.translateBy(x: c.x, y: c.y)
            GlucoseCard.drawTrend(
                g, rate: rate, band: band, style: .turning, box: side, color: lightened(pal.at(bands, last.v)))
            g.restoreGState()
            out.arrow = Double(side * 0.924)
        }
        /// The number, and the arrow right after it; once old, the renderer's own struck one with its time.
        func value(_ r: CGRect, arrowSide: CGFloat) {
            guard current, let last = data.latest else {
                g.saveGState()
                g.translateBy(x: r.minX, y: r.minY)
                var c = cardStyle(0)
                c.slotShare = 0.62
                let l = GlucoseCard.draw(
                    g, size: r.size, readings: data.readings, marks: [], now: data.now, c, valuePal, d: d, surface: .test,
                    part: .value, metricsOf: Scene.metrics)
                g.restoreGState()
                out.number = Double(l.first("value.number")?.box?.height ?? 0)
                out.text = l.first("value.number")?.info ?? l.elements.first?.name ?? ""
                return
            }
            let box = CGRect(x: r.minX, y: r.minY, width: r.width - (arrowSide > 0 ? arrowSide + 3 : 0), height: r.height)
            let w = bigNumber(g, scene, last, &out, box: box, ink: place.tone == .light ? pal.ink : nil)
            if arrowSide > 0 { arrow(CGPoint(x: r.minX + w + 3 + arrowSide / 2, y: r.midY), arrowSide) }
        }
        func mini(_ r: CGRect, labels: Bool = false) {
            guard let last = data.latest, fr.showGraph else { return }
            let hue = old ? pal.inkSoft : lightened(pal.at(bands, last.v))
            CoverSpark.draw(
                g, r, readings: data.readings, now: data.now, bands: bands, stale: old, trend: last.rate != nil, ink: pal.ink,
                soft: card ? pal.ink : pal.inkSoft, dot: hue, band: pal.tight.a(CGFloat(card ? 0.45 : 0.16)), labels: labels,
                text: labelSize, format: { scene.unit.cardText($0) })
            if labels { out.label = Double(labelSize * 0.72) }
        }
        func graph(_ r: CGRect) {
            var gs = GraphStyle()
            gs.window = 12 * 3600
            gs.side = false
            gs.axisLabels = !card
            gs.treatments = false
            gs.lines = []
            gs.gridHours = card ? 0 : 1
            gs.pumpArea = false
            gs.pumpLine = []
            gs.unit = scene.unit
            gs.words = words
            var st = cardStyle(0, graph: gs)
            st.sensorTime = false
            st.pump = nil
            g.oneLayer(alpha: old ? Freshness.AgeMark.dimAlpha : 1) {
                g.translateBy(x: r.minX, y: r.minY)
                _ = GlucoseCard.draw(
                    g, size: r.size, readings: data.readings, marks: [], now: data.now, st, cut, d: labelSize / 10,
                    surface: .test, part: .graph, metricsOf: Scene.metrics)
            }
        }
        // a reading of a few minutes says its time where the second metric was
        let late = fr == .late ? data.latest.map { Freshness.timeText($0.t, now: data.now) } : nil
        func said(_ s: String, _ r: CGRect) {
            let f = Ink.font(min(9, r.width / max(1, Ink.width(s, Ink.font(1, .semibold)))), .semibold)
            Ink.draw(g, s, x: r.midX, y: r.midY + 3, f, pal.ink, align: 0.5)
        }

        if card {
            // the glucose above, the music's cover below it, where the card has its title and buttons
            shade(-place.top, Place.end + 1, soft: 20)
            let two = CGRect(x: 4, y: 39, width: 92, height: 24)
            func row(_ r: CGRect, _ n: Int, side: CGFloat, chart: (CGRect) -> Void) {
                var right = r.maxX
                for i in stride(from: n - 1, through: 0, by: -1) {
                    let box = CGRect(x: right - side, y: r.midY - side / 2, width: side, height: side)
                    if i == n - 1, let late { said(late, box) } else { slot(i, box) }
                    right -= side + 1
                }
                chart(CGRect(x: r.minX, y: r.minY, width: right - r.minX - (n > 0 ? 2 : 0), height: r.height))
            }
            switch style {
            case .mini, .half:
                value(CGRect(x: 4, y: 4, width: 92, height: 30), arrowSide: 24)
                row(two, late != nil ? max(1, min(metrics, items.count)) : min(metrics, items.count), side: 23) { mini($0) }
            case .number:
                let r = CGRect(x: 4, y: 4, width: 92, height: current ? 40 : 34)
                value(r, arrowSide: 0)
                let under = CGRect(x: 4, y: 47, width: 92, height: 18)
                arrow(CGPoint(x: 13, y: under.midY), 19)
                row(CGRect(x: current ? 25 : 4, y: 47, width: current ? 71 : 92, height: 18), 1, side: 18) { mini($0) }
            case .graph:
                value(CGRect(x: 4, y: 4, width: 92, height: 30), arrowSide: 24)
                if let late { said(late, CGRect(x: 72, y: 34, width: 24, height: 6)) }
                graph(CGRect(x: 4, y: 38, width: 92, height: 27))
            case .corner:
                value(CGRect(x: 4, y: 4, width: 92, height: 30), arrowSide: 24)
                if let late { said(late, CGRect(x: 38, y: 36, width: 24, height: 9)) }
            }
            return out
        }

        switch style {
        case .mini, .graph:
            shade(-1, 101)
            value(CGRect(x: 4, y: 5, width: 92, height: 30), arrowSide: 24)
            let n = min(metrics, items.count)
            let side: CGFloat = 25
            for i in 0..<max(n, late == nil ? 0 : 1) {
                let r = CGRect(x: 96 - side, y: n == 1 ? 55.5 : 41 + CGFloat(i) * (side + 4), width: side, height: side)
                if i == max(n, 1) - 1, let late { said(late, r) } else { slot(i, r) }
            }
            let w: CGFloat = n == 0 && late == nil ? 92 : 92 - side - 4
            let r = CGRect(x: 4, y: 41, width: w, height: 54)
            if style == .mini { mini(r, labels: labels) } else { graph(r) }
        case .number:
            shade(-1, 101)
            value(CGRect(x: 4, y: 25, width: 92, height: current ? 41 : 36), arrowSide: 0)
            arrow(CGPoint(x: 18, y: 83.5), 27)
            if let late { Ink.draw(g, late, x: 6, y: 16, Ink.font(12, .semibold), valuePal.inkSoft) }
            slot(0, CGRect(x: 69, y: 70.5, width: 26, height: 26))
            mini(CGRect(x: current ? 35 : 6, y: 71, width: current ? 30 : 59, height: 25))
        case .half, .corner:
            break
        }
        return out
    }
}
