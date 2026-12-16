// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreGraphics
import CoreText
import Foundation
import SukraraCore

/// The pump's band under the plot (docs/50 "The chart"; Android `PumpArea` the same): the active-insulin area in a
/// padding band of its own at the plot panel's bottom, its value in the values column at the band's level, and the
/// floor line under it with its segments, icons and extended stretches. It gives way where the plot would drop under
/// `minPlotDp` (`fits`); the header's shape keeps the number there.
enum PumpArea {
    /// The plot keeps at least this (dp) beside the band; under it the band gives way.
    static let minPlotDp: CGFloat = 56
    /// The gap between the plot and the area's band, and the band's height (dp).
    static let gapDp: CGFloat = 3
    static let areaDp: CGFloat = 24
    /// The floor line's centre under the plot's bottom, with the area over it (dp).
    static let floorDp: CGFloat = 29

    /// What stands under the plot: the active insulin graph (`area`), the pump status line (`line`), or both.
    struct Strip: Equatable {
        var area = true, line = true
        var any: Bool { area || line }
        /// The line's centre under the plot's bottom (dp): under the area, else with room for its icons alone.
        var floorDp: CGFloat {
            area ? PumpArea.floorDp : PumpArea.gapDp + PumpFloor.iconDp + 1 + PumpFloor.thickDp / 2
        }
        /// Everything it takes under the plot (dp).
        var dp: CGFloat {
            line ? floorDp + PumpFloor.thickDp / 2 : area ? PumpArea.gapDp + PumpArea.areaDp + 1 : 0
        }
        /// How far the plot's shading goes down into it (dp): to the line.
        var shadeDp: CGFloat {
            area ? PumpArea.gapDp + PumpArea.areaDp : floorDp - PumpFloor.thickDp / 2 - 1
        }
    }
    /// The area's scale reaches at least this (units), so a quiet day stays low.
    static let minScaleU = 3.0
    /// Points further apart than this (s) leave a gap (or the source's own stale step, when longer).
    static let gapS: Int64 = 900
    /// The radius of a point with a gap on both sides.
    static let loneDp: CGFloat = 1.2

    /// Whether the band fits a chart `areaH` pt tall (`d` pt per dp, `t` pt per dp of text): decided from the surface's
    /// size alone (as if the marker lane and the hour row were there), so it never comes and goes with the data.
    static func fits(_ areaH: CGFloat, d: CGFloat, t: CGFloat, under: Strip = Strip()) -> Bool {
        areaH - 3 * d - GlucoseGraph.textRow * t - 12 * d - under.dp * d >= minPlotDp * d
    }

    // the states' colours (docs/50: violet less insulin, amber more, indigo sleep): the bands'
    private static func less(_ dark: Bool) -> PumpRgb { PumpBands.less(dark) }
    private static func more(_ dark: Bool) -> PumpRgb { PumpBands.more(dark) }
    private static func sleep(_ dark: Bool) -> PumpRgb { PumpBands.sleep(dark) }

    /// Material Symbols Rounded `report` (filled, even-odd): the stop's octagon.
    nonisolated(unsafe) private static let report: CGPath = SVGPath.parse(
        "M480-280q17 0 28.5-11.5T520-320q0-17-11.5-28.5T480-360q-17 0-28.5 11.5T440-320q0 17 11.5 28.5T480-280Zm0-160"
            + "q17 0 28.5-11.5T520-480v-160q0-17-11.5-28.5T480-680q-17 0-28.5 11.5T440-640v160q0 17 11.5 28.5T480-440Z"
            + "M363-120q-16 0-30.5-6T307-143L143-307q-11-11-17-25.5t-6-30.5v-234q0-16 6-30.5t17-25.5l164-164q11-11 "
            + "25.5-17t30.5-6h234q16 0 30.5 6t25.5 17l164 164q11 11 17 25.5t6 30.5v234q0 16-6 30.5T817-307L653-143"
            + "q-11 11-25.5 17t-30.5 6H363Z")

    /// Draws the band under the plot ending at `plotBottom`, over `left`…`right` for the window `from`…`end`: the area
    /// from `card`'s stored series, the band's floor, the floor line, its icons, the extended stretches, and the value at
    /// `valuesX` (pushed under the values column's lowest label, `axisBottom`, never under the band). `dentX` = where
    /// the badge stack's dent ends (`PumpDent.bandX`): the area starts there, fading in over `PumpDent.fadeDp`. `under` =
    /// which of the two her settings show here; `line` = the statuses on the line.
    static func draw(
        _ ctx: CGContext, card: PumpCard, chart: PumpChart, from: Int64, end: Int64, left: CGFloat, right: CGFloat,
        plotBottom: CGFloat, valuesX: CGFloat, areaRight: CGFloat, axisBottom: CGFloat?, _ pal: GraphPalette,
        ground: PumpRgb, d: CGFloat, t: CGFloat, under: Strip = Strip(), line: Set<FloorKind> = PumpLook.lineDefaults,
        words: CardWords, rec: CardLayout, dentX: CGFloat? = nil
    ) {
        if under.area {
            drawArea(
                ctx, card: card, chart: chart, from: from, end: end, left: left, right: right, plotBottom: plotBottom,
                pal, ground: ground, d: d, rec: rec, dentX: dentX)
        }
        if under.line {
            let ly = plotBottom + under.floorDp * d
            let drawn = PumpFloor.layout(
                chart.floor.filter { line.contains($0.kind) }, from: from, end: end, left: left, right: right, d: d)
            drawSegments(ctx, drawn, ly: ly, pal, ground: ground, d: d)
            drawStretches(
                ctx, PumpFloor.stretches(chart.extended, from: from, end: end, left: left, right: right, d: d), ly: ly,
                insulin: PumpRgb(TreatmentMarks.color("rapid", dark: pal.dark)), ground: ground, d: d)
            drawIcons(ctx, drawn, ly: ly, pal, d: d, words: words)
            if !drawn.isEmpty {
                rec.add(
                    "chart.pump.floor", nil,
                    drawn.map { $0.kind.rawValue + ($0.iconX != nil ? "*" : "") }.joined(separator: " "))
            }
        }
        if under.area {
            drawValue(
                ctx, card: card, end: end, plotBottom: plotBottom, valuesX: valuesX, areaRight: areaRight,
                axisBottom: axisBottom, pal, d: d, t: t, words: words, rec: rec)
        }
    }

    /// The active insulin graph: the area from the pump's own numbers and its floor.
    private static func drawArea(
        _ ctx: CGContext, card: PumpCard, chart: PumpChart, from: Int64, end: Int64, left: CGFloat, right: CGFloat,
        plotBottom: CGFloat, _ pal: GraphPalette, ground: PumpRgb, d: CGFloat, rec: CardLayout, dentX: CGFloat?
    ) {
        let dark = pal.dark
        let insulin = PumpRgb(TreatmentMarks.color("rapid", dark: dark))
        let bandTop = plotBottom + gapDp * d, bandBot = bandTop + areaDp * d
        let span = CGFloat(max(1, end - from))
        func x(_ tt: Int64) -> CGFloat { left + CGFloat(tt - from) / span * (right - left) }
        let gap = max(gapS, card.stale)
        let pts = chart.iob.filter { $0.t >= from - gap && $0.t <= end + gap }
        let scale = max(minScaleU, pts.filter { $0.t >= from && $0.t <= end }.map(\.units).max() ?? 0)
        func y(_ u: Double) -> CGFloat { bandBot - CGFloat(min(max(u, 0), scale) / scale) * areaDp * d }
        // the runs between gaps: each an area down to the band's floor and its line
        var runs: [[IobPoint]] = []
        for p in pts {
            if let l = runs.last?.last, p.t - l.t <= gap { runs[runs.count - 1].append(p) } else { runs.append([p]) }
        }
        let bl = max(left, dentX ?? left), fade = bl > left ? PumpDent.fadeDp * d : 0
        /// The dent's edge: what `draw` puts down fades in from `bl` over `fade` (one layer, its start erased).
        func faded(_ draw: () -> Void) {
            guard fade > 0 else { return draw() }
            ctx.beginTransparencyLayer(auxiliaryInfo: nil)
            draw()
            ctx.saveGState()
            ctx.setBlendMode(.destinationOut)
            ctx.clip(
                to: CGRect(x: bl - 1 * d, y: plotBottom, width: fade + 1 * d, height: bandBot + 1 * d - plotBottom))
            let g = CGGradient(
                colorsSpace: CGColorSpace(name: CGColorSpace.sRGB)!,
                colors: [CGColor(gray: 0, alpha: 1), CGColor(gray: 0, alpha: 0)] as CFArray, locations: [0, 1])!
            ctx.drawLinearGradient(
                g, start: CGPoint(x: bl, y: 0), end: CGPoint(x: bl + fade, y: 0), options: [.drawsBeforeStartLocation])
            ctx.restoreGState()
            ctx.endTransparencyLayer()
        }
        ctx.saveGState()
        ctx.clip(to: CGRect(x: bl, y: plotBottom, width: right - bl, height: bandBot + 1 * d - plotBottom))
        faded {
            ctx.setFillColor(insulin.cg.a(dark ? 0x3D : 0x29))
            for run in runs {
                guard let f = run.first, let l = run.last else { continue }
                let p = CGMutablePath()
                p.move(to: CGPoint(x: x(f.t), y: bandBot))
                for q in run { p.addLine(to: CGPoint(x: x(q.t), y: y(q.units))) }
                p.addLine(to: CGPoint(x: x(l.t), y: bandBot))
                p.closeSubpath()
                ctx.addPath(p)
                ctx.fillPath()
            }
        }
        // the band's floor, so the row under it stays apart
        ctx.setFillColor(pal.grid)
        ctx.fill(CGRect(x: bl, y: bandBot, width: right - bl, height: 1 * d))
        faded {
            ctx.setStrokeColor(PumpTone.over(insulin, 0.75, ground).cg)
            ctx.setLineWidth(1.1 * d)
            ctx.setLineJoin(.round)
            ctx.setLineCap(.round)
            for run in runs {
                // one point alone (the first after a gap) has no line yet: a dot, so it shows with the number
                if run.count == 1 {
                    let c = CGPoint(x: x(run[0].t), y: y(run[0].units)), r = loneDp * d
                    ctx.setFillColor(PumpTone.over(insulin, 0.75, ground).cg)
                    ctx.fillEllipse(in: CGRect(x: c.x - r, y: c.y - r, width: 2 * r, height: 2 * r))
                    continue
                }
                let p = CGMutablePath()
                for (i, q) in run.enumerated() {
                    let pt = CGPoint(x: x(q.t), y: y(q.units))
                    if i == 0 { p.move(to: pt) } else { p.addLine(to: pt) }
                }
                ctx.addPath(p)
                ctx.strokePath()
            }
        }
        ctx.restoreGState()
        rec.add(
            "chart.pump.band", CGRect(x: left, y: bandTop, width: right - left, height: areaDp * d),
            "\(runs.count) runs")
    }

    /// The area's value: the shape's number at the window's end (none past a gap), in the values column at its level.
    private static func drawValue(
        _ ctx: CGContext, card: PumpCard, end: Int64, plotBottom: CGFloat, valuesX: CGFloat, areaRight: CGFloat,
        axisBottom: CGFloat?, _ pal: GraphPalette, d: CGFloat, t: CGFloat, words: CardWords, rec: CardLayout
    ) {
        let insulin = PumpRgb(TreatmentMarks.color("rapid", dark: pal.dark))
        let bandTop = plotBottom + gapDp * d, bandBot = bandTop + areaDp * d
        guard let v = valueAt(card, end) else { return }
        let text = PumpAmount.units(v, locale: words.locale)
        var size = 10 * t
        // within the column: a long number steps down rather than reach past the card's edge
        while Ink.width(text, Ink.font(size, .bold)) > areaRight - valuesX, size > 7 * t { size -= 0.5 * t }
        let font = Ink.font(size, .bold)
        let capH = size * 0.72
        let clear = (axisBottom ?? -.infinity) + 3 * d + capH
        let base = min(max(bandTop + areaDp * d / 2 + capH / 2, clear), bandBot)
        Ink.draw(ctx, text, x: valuesX, y: base, font, insulin.cg)
        rec.add(
            "chart.pump.value", CGRect(x: valuesX, y: base - capH, width: Ink.width(text, font), height: capH), text)
    }

    /// Each segment on the line at `ly`: limited dotted, holding an outline, the others a solid capsule (`colour`).
    static func drawSegments(
        _ ctx: CGContext, _ drawn: [PumpFloor.Drawn], ly: CGFloat, _ pal: GraphPalette, ground g: PumpRgb, d: CGFloat
    ) {
        let tt = PumpFloor.thickDp * d
        for s in drawn {
            let a = s.a + 0.6 * d, b = s.b - 0.6 * d
            guard b > a else { continue }
            ctx.saveGState()
            switch s.kind {
            case .limited:
                // round dots in the soft ink: the pump runs on its fallback
                ctx.setStrokeColor(colour(s.kind, pal, g).cg)
                ctx.setLineWidth(tt)
                ctx.setLineCap(.round)
                ctx.setLineDash(phase: 0, lengths: [0.01, dotsDp * d])
                ctx.strokeLineSegments(between: [
                    CGPoint(x: a + tt / 2, y: ly), CGPoint(x: max(a + tt / 2, b - tt / 2), y: ly),
                ])
            case .holding:
                // the pause's capsule as an outline: nothing went in, and the pump chose it
                let w = 0.9 * d
                let r = CGRect(x: a + w / 2, y: ly - tt / 2 + w / 2, width: max(0, b - a - w), height: tt - w)
                ctx.setStrokeColor(colour(s.kind, pal, g).cg)
                ctx.setLineWidth(w)
                ctx.addPath(
                    CGPath(roundedRect: r, cornerWidth: r.height / 2, cornerHeight: r.height / 2, transform: nil))
                ctx.strokePath()
            default:
                ctx.setFillColor(colour(s.kind, pal, g).cg)
                let r = CGRect(x: a, y: ly - tt / 2, width: b - a, height: tt)
                ctx.addPath(
                    CGPath(roundedRect: r, cornerWidth: min(tt / 2, r.width / 2), cornerHeight: tt / 2, transform: nil))
                ctx.fillPath()
            }
            ctx.restoreGState()
        }
    }

    /// The distance between a limited segment's round dots (dp).
    static let dotsDp: CGFloat = 4.8

    /// A segment's colour, opaque over the ground `g` (contracts/graph/pump/bands.json `line`): 3:1 on the card's at least.
    static func colour(_ k: FloorKind, _ pal: GraphPalette, _ g: PumpRgb) -> PumpRgb {
        let dark = pal.dark, soft = PumpRgb(pal.inkSoft)
        switch k {
        case .stopped: return PumpRgb(pal.low)
        case .paused, .holding: return PumpTone.over(soft, dark ? 0.7 : 0.8, g)
        // a person sets the basal: the ink, far from the suspended grey
        case .manual: return PumpTone.over(PumpRgb(pal.ink), 0.75, g)
        case .less: return PumpTone.over(less(dark), dark ? 0.9 : 0.8, g)
        case .more: return PumpTone.over(more(dark), 0.9, g)
        case .sleep: return PumpTone.over(sleep(dark), dark ? 0.8 : 0.7, g)
        default: return soft
        }
    }

    /// The extended bolus's slow part: a treatment's mute line, opaque, a chevron while it runs, a tick where it ended.
    private static func drawStretches(
        _ ctx: CGContext, _ stretches: [PumpFloor.Stretch], ly: CGFloat, insulin: PumpRgb, ground g: PumpRgb, d: CGFloat
    ) {
        guard !stretches.isEmpty else { return }
        ctx.saveGState()
        ctx.setStrokeColor(PumpTone.over(insulin, 0xB0 / 255.0, g).cg)
        ctx.setLineWidth(2 * d)
        ctx.setLineCap(.round)
        ctx.setLineJoin(.round)
        for s in stretches {
            let p = CGMutablePath()
            p.move(to: CGPoint(x: s.a, y: ly))
            p.addLine(to: CGPoint(x: s.b, y: ly))
            if s.running {
                if s.b - s.a > 8 * d {
                    p.move(to: CGPoint(x: s.b - 3 * d, y: ly - 3 * d))
                    p.addLine(to: CGPoint(x: s.b, y: ly))
                    p.addLine(to: CGPoint(x: s.b - 3 * d, y: ly + 3 * d))
                }
            } else {
                p.move(to: CGPoint(x: s.b, y: ly - 3 * d))
                p.addLine(to: CGPoint(x: s.b, y: ly + 3 * d))
            }
            ctx.addPath(p)
            ctx.strokePath()
        }
        ctx.restoreGState()
    }

    /// Each segment's icon over its start, its ink centred in its box; a manual temp's % after the hand.
    private static func drawIcons(
        _ ctx: CGContext, _ drawn: [PumpFloor.Drawn], ly: CGFloat, _ pal: GraphPalette, d: CGFloat, words: CardWords
    ) {
        let tt = PumpFloor.thickDp * d, gh = PumpFloor.iconDp * d
        let top = ly - tt / 2 - gh - 1 * d
        let soft = PumpRgb(pal.inkSoft).cg
        var lastEnd = -CGFloat.infinity
        for s in drawn {
            if let gx = s.iconX {
                floorIcon(ctx, s.kind, box: CGRect(x: gx, y: top, width: gh, height: gh), pal, d: d)
                lastEnd = gx + gh
            }
            guard s.kind == .manual, let pct = s.percent else { continue }
            let label = words.floor.percent("\(pct)")
            let font = Ink.font(8.5 * d, .bold)
            let tx = max(s.a, lastEnd + 2 * d), w = Ink.width(label, font)
            guard tx + w <= s.b + 6 * d else { continue }
            let base = ly - tt / 2 - 2.5 * d
            ctx.saveGState()
            ctx.setBlendMode(.destinationOut)
            ctx.setLineJoin(.round)
            Ink.halo(ctx, label, x: tx, y: base, font, width: 2.5 * d)
            ctx.restoreGState()
            Ink.draw(ctx, label, x: tx, y: base, font, soft)
            lastEnd = tx + w
        }
    }

    /// `k`'s Material icon, its ink fitted to `size` and centred in `box`.
    /// `kind`'s floor-line icon in `box` (its height = the icon's), as the line draws it; its tile in Settings too.
    static func floorIcon(_ ctx: CGContext, _ kind: FloorKind, box: CGRect, _ pal: GraphPalette, d: CGFloat) {
        let gh = box.height, dark = pal.dark, soft = PumpRgb(pal.inkSoft).cg
        switch kind {
        case .holding: autoGlyph(ctx, box: box, s: gh * 0.85, color: soft, d: d)
        case .paused: icon(ctx, .paused, box, gh * 0.72, soft)
        case .stopped: fit(ctx, report, box, gh * 0.86, PumpRgb(pal.low).cg)
        case .limited: icon(ctx, .limited, box, gh * 0.82, soft)
        case .manual: icon(ctx, .manual, box, gh * 0.82, soft)
        case .more: icon(ctx, .more, box, gh * 0.86, more(dark).cg)
        case .less: icon(ctx, .less, box, gh * 0.86, less(dark).cg)
        case .sleep: icon(ctx, .sleep, box, gh * 0.8, sleep(dark).cg)
        case .flowing: break
        }
    }

    private static func icon(_ ctx: CGContext, _ k: OverrideKind, _ box: CGRect, _ size: CGFloat, _ color: CGColor) {
        PumpIcons.draw(
            ctx, k, box: CGRect(x: box.midX - size / 2, y: box.midY - size / 2, width: size, height: size), color: color
        )
    }

    /// `path`'s ink fitted to `size` (its larger side) and centred in `box`, even-odd.
    private static func fit(_ ctx: CGContext, _ path: CGPath, _ box: CGRect, _ size: CGFloat, _ color: CGColor) {
        let ink = path.boundingBoxOfPath
        let k = size / max(ink.width, ink.height, 1)
        ctx.saveGState()
        ctx.translateBy(x: box.midX - ink.midX * k, y: box.midY - ink.midY * k)
        ctx.scaleBy(x: k, y: k)
        ctx.addPath(path)
        ctx.setFillColor(color)
        ctx.fillPath(using: .evenOdd)
        ctx.restoreGState()
    }

    /// The pump holding basal back (`outspark`, the owner's pick): the pause's bars hollow, a small four-point sparkle
    /// at their top right cut clear of them; its ink `s` tall, centred in `box`, in one layer so the cut stays inside it.
    static func autoGlyph(_ ctx: CGContext, box: CGRect, s: CGFloat, color: CGColor, d: CGFloat) {
        // laid out from (0, 0) like the prototype, then moved so its ink is centred in the box
        let cy = 0.47 * s, h = 0.66 * s, by = cy + 0.05 * s
        let lw = max(0.75 * d, h * 0.13), bw = h * 0.38, gap = h * 0.2
        let right = 2 * bw + gap
        let cx = right + 0.07 * s, sy = cy - 0.33 * s, r = 0.27 * s
        let top = min(by - h / 2, sy - r)
        let ink = CGRect(x: 0, y: top, width: cx + r, height: by + h / 2 - top)
        let dx = box.midX - ink.midX, dy = box.midY - ink.midY
        ctx.saveGState()
        ctx.beginTransparencyLayer(in: ink.offsetBy(dx: dx, dy: dy).insetBy(dx: -2 * d, dy: -2 * d), auxiliaryInfo: nil)
        ctx.translateBy(x: dx, y: dy)
        ctx.setStrokeColor(color)
        ctx.setLineWidth(lw)
        for i in 0..<2 {
            let rr = CGRect(x: CGFloat(i) * (bw + gap), y: by - h / 2, width: bw, height: h).insetBy(
                dx: lw / 2, dy: lw / 2)
            ctx.addPath(CGPath(roundedRect: rr, cornerWidth: lw * 0.25, cornerHeight: lw * 0.25, transform: nil))
        }
        ctx.strokePath()
        ctx.saveGState()
        ctx.setBlendMode(.destinationOut)
        ctx.setFillColor(CGColor(gray: 0, alpha: 1))
        ctx.fillEllipse(in: CGRect(x: cx - r * 0.95, y: sy - r * 0.95, width: 2 * r * 0.95, height: 2 * r * 0.95))
        ctx.restoreGState()
        let w = r * 0.16
        let q = CGMutablePath()
        q.move(to: CGPoint(x: cx, y: sy - r))
        q.addQuadCurve(to: CGPoint(x: cx + r, y: sy), control: CGPoint(x: cx + w, y: sy - w))
        q.addQuadCurve(to: CGPoint(x: cx, y: sy + r), control: CGPoint(x: cx + w, y: sy + w))
        q.addQuadCurve(to: CGPoint(x: cx - r, y: sy), control: CGPoint(x: cx - w, y: sy + w))
        q.addQuadCurve(to: CGPoint(x: cx, y: sy - r), control: CGPoint(x: cx - w, y: sy - w))
        q.closeSubpath()
        ctx.addPath(q)
        ctx.setFillColor(color)
        ctx.fillPath()
        ctx.endTransparencyLayer()
        ctx.restoreGState()
    }

    /// Active insulin at `t`: the pump's own number now (the shape's) when `t` is at or past it, else the stored series'
    /// point at or before `t`; nil past a gap or before the series, and nil once the pump's data is old at `t` (the
    /// shape strikes it and says its age: never a value without it).
    static func valueAt(_ card: PumpCard, _ t: Int64) -> Double? {
        let gap = max(gapS, card.stale)
        if t >= card.numberT && t - card.numberT >= card.stale { return nil }
        if let v = card.iob, t >= card.numberT { return v }
        guard let p = card.chart?.iob.last(where: { $0.t <= t }), t - p.t <= gap else { return nil }
        return p.units
    }

    /// What VoiceOver says of the band at `now`: "Active insulin 5.9 units, pump holding insulin back" (the series'
    /// value where it isn't past a gap, then the floor line's state now and an extended bolus going in); nil = nothing.
    static func spoken(
        _ card: PumpCard, now: Int64, window: Int64 = 3 * 3600, words w: CardWords, active said: Bool = true,
        line: Set<FloorKind> = PumpLook.lineDefaults
    ) -> String? {
        guard let chart = card.chart else { return nil }
        let f = w.floor
        let active: String? = (said ? valueAt(card, now) : nil).map { v in
            let n = PumpAmount.of(v, locale: w.locale)
            return f.active(w.units(n, n == "1"))
        }
        // with the shape said (`said` false), the header already said the state now (its slot, or the shape alone, or
        // its age): only holding adds to it (the shape says 0 units per hour, not why)
        let seg = chart.floor.last { $0.start <= now && $0.end >= now && line.contains($0.kind) }
            .flatMap { said || $0.kind == .holding ? f.state($0.kind) : nil }
        let ext =
            said && !line.isEmpty && chart.extended.contains { $0.running && $0.start <= now && $0.end > now }
            ? f.extended : nil
        // the treatment row's pump marks in the window: the newest unconfirmed bolus, the most serious alarm icon
        let m = w.marks
        let unsure = chart.entries.last { $0.look == .unconfirmed && $0.t > now - window && $0.t <= now }.map { e in
            m.unconfirmed(e.units.map { u in w.units(AmountText.of(u, locale: w.locale), u == 1) } ?? "?")
        }
        let alarm = chart.alarms.filter { $0.t > now - window && $0.t <= now }.max { $0.icon.rank < $1.icon.rank }
            .map { m.alarm($0.icon) }
        let parts = [active, seg, ext, unsure, alarm].compactMap { $0 }
        return parts.isEmpty ? nil : parts.joined(separator: ", ")
    }
}

/// The floor line's words (Android `pump_percent`, `a11y_pump_active`, `a11y_floor_*`), English and Spanish.
struct FloorWords: Sendable {
    /// "50%": a manual temp basal's share on the floor line (drawn).
    let percent: @Sendable (String) -> String
    /// "Active insulin 5.9 units" (said).
    let active: @Sendable (String) -> String
    let holding, paused, stopped, limited, manual, more, less, sleep, extended: String

    func state(_ k: FloorKind) -> String {
        switch k {
        case .holding: holding
        case .paused: paused
        case .stopped: stopped
        case .limited: limited
        case .manual: manual
        case .more: more
        case .less: less
        case .sleep, .flowing: sleep
        }
    }

    static let en = FloorWords(
        percent: { "\($0)%" }, active: { "Active insulin \($0)" }, holding: "pump holding insulin back",
        paused: "insulin suspended", stopped: "insulin stopped", limited: "automation limited", manual: "manual mode",
        more: "more insulin", less: "less insulin", sleep: "sleep mode", extended: "extended bolus going in")
    static let es = FloorWords(
        percent: { "\($0) %" }, active: { "Insulina activa \($0)" }, holding: "la bomba retiene la insulina",
        paused: "insulina suspendida", stopped: "insulina parada", limited: "automatización limitada",
        manual: "modo manual",
        more: "más insulina", less: "menos insulina", sleep: "modo sueño", extended: "bolo extendido en curso")
}

extension CardWords {
    /// The floor line's words in this language.
    var floor: FloorWords { language.hasPrefix("es") ? .es : .en }
}
