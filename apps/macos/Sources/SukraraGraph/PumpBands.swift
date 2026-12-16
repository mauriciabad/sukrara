// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation

/// THE mode bands (docs/50 "The chart", docs/54 G4; contracts/graph/pump/bands.json; Android `PumpBands` the same): a
/// pump state's time tints the chart's background (the range areas and the hour grid), never the readings, the marks,
/// the area or the floor line. Less and more insulin shift the range areas' hue (violet, amber) with a very faint tint
/// outside them; a pause fades the range areas and the grid, with faint hatching in each area's colour (red when the pump
/// stopped itself or a pause ran past its end); automation limited and manual lay a dot screen in each area's colour;
/// sleep a faint indigo; the pump holding basal back half the pause's fade. Where states overlap, the highest-ranked band
/// switched on shows.
///
/// The blends are the W3C / PDF non-separable ones (`CGBlendMode.hue` / `.saturation`, Android's `BlendMode.HUE` /
/// `SATURATION`), computed on each range area's own colour and drawn at the area's own opacity: on a neutral ground
/// that is the same picture as blending over the ground, and it needs no solid ground, so it works on every surface.
/// A tinted widget (a mask: colours are dropped) gets a plain tint instead.
public enum PumpBands {
    /// Highest first: where states overlap, the first switched on shows.
    public static let rank: [FloorKind] = [.stopped, .paused, .limited, .manual, .more, .less, .sleep, .holding]
    /// The statuses that shade the graph as Sukrara starts (docs/50: all but sleep), each only on the line.
    public static let defaults = Set(FloorKind.allCases).subtracting([.flowing, .sleep])

    // MARK: which band shows

    /// The bands drawn, oldest first: at each moment the highest-ranked state whose band is `on`.
    public static func resolve(_ states: [StateSpan], on: Set<FloorKind>) -> [StateSpan] {
        let cuts = Set(states.flatMap { [$0.start, $0.end] }).sorted()
        var out: [StateSpan] = []
        for (a, b) in zip(cuts, cuts.dropFirst()) {
            let here = states.filter { $0.start <= a && $0.end >= b && on.contains($0.kind) }.map(\.kind)
            guard let k = rank.first(where: here.contains) else { continue }
            if let l = out.last, l.kind == k, l.end == a {
                out[out.count - 1].end = b
            } else {
                out.append(StateSpan(kind: k, start: a, end: b))
            }
        }
        return out
    }

    /// A band on the plot: `a`…`b` pt.
    struct Drawn: Equatable {
        var kind: FloorKind
        var a, b: CGFloat
    }

    /// The bands of the window `from`…`end` on a plot `left`…`right`: clipped to it (an edge at the plot's edge stays
    /// there), the others on whole pixels (`snap`, so the range areas' pieces meet without a seam); a band narrower than
    /// 2.5 dp widened about its middle, its neighbours trimmed to it.
    static func layout(
        _ bands: [StateSpan], from: Int64, end: Int64, left: CGFloat, right: CGFloat, d: CGFloat,
        snap: (CGFloat) -> CGFloat
    ) -> [Drawn] {
        let span = CGFloat(max(1, end - from))
        func x(_ t: Int64) -> CGFloat { left + CGFloat(t - from) / span * (right - left) }
        var out: [(Drawn, Bool)] = []
        for s in bands where s.end > from && s.start < end {
            var a = s.start <= from ? left : snap(x(s.start))
            var b = s.end >= end ? right : snap(x(s.end))
            var wide = false
            if b - a < 2.5 * d {
                let m = (x(max(s.start, from)) + x(min(s.end, end))) / 2
                a = max(left, snap(m - 1.25 * d))
                b = min(right, snap(m + 1.25 * d))
                wide = true
            }
            out.append((Drawn(kind: s.kind, a: a, b: b), wide))
        }
        for i in out.indices where out[i].1 {
            if i > 0 { out[i - 1].0.b = min(out[i - 1].0.b, out[i].0.a) }
            if i + 1 < out.count { out[i + 1].0.a = max(out[i + 1].0.a, out[i].0.b) }
        }
        return out.map(\.0).filter { $0.b > $0.a }
    }

    // MARK: colours

    private static func lum(_ c: PumpRgb) -> Double { 0.3 * c.r + 0.59 * c.g + 0.11 * c.b }
    private static func clip(_ c: PumpRgb) -> PumpRgb {
        let l = lum(c), n = min(c.r, c.g, c.b), x = max(c.r, c.g, c.b)
        var v = [c.r, c.g, c.b]
        if n < 0 { v = v.map { l + ($0 - l) * l / (l - n) } }
        if x > 1 { v = v.map { l + ($0 - l) * (1 - l) / (x - l) } }
        return PumpRgb(r: v[0], g: v[1], b: v[2])
    }
    private static func setLum(_ c: PumpRgb, _ l: Double) -> PumpRgb {
        let d = l - lum(c)
        return clip(PumpRgb(r: c.r + d, g: c.g + d, b: c.b + d))
    }
    private static func sat(_ c: PumpRgb) -> Double { max(c.r, c.g, c.b) - min(c.r, c.g, c.b) }
    private static func setSat(_ c: PumpRgb, _ s: Double) -> PumpRgb {
        let v = [c.r, c.g, c.b]
        let i = [0, 1, 2].sorted { v[$0] < v[$1] }
        var o = [0.0, 0.0, 0.0]
        if v[i[2]] > v[i[0]] {
            o[i[1]] = (v[i[1]] - v[i[0]]) * s / (v[i[2]] - v[i[0]])
            o[i[2]] = s
        }
        return PumpRgb(r: o[0], g: o[1], b: o[2])
    }

    /// `source`'s hue at `alpha` over the opaque `backdrop` (the backdrop's saturation and luminosity): `CGBlendMode.hue`.
    static func hue(_ backdrop: PumpRgb, _ source: PumpRgb, _ alpha: Double) -> PumpRgb {
        PumpTone.over(setLum(setSat(source, sat(backdrop)), lum(backdrop)), alpha, backdrop)
    }

    /// `source`'s saturation at `alpha` over the opaque `backdrop`: `CGBlendMode.saturation`.
    static func saturation(_ backdrop: PumpRgb, _ source: PumpRgb, _ alpha: Double) -> PumpRgb {
        PumpTone.over(setLum(setSat(backdrop, sat(source)), lum(backdrop)), alpha, backdrop)
    }

    static func less(_ dark: Bool) -> PumpRgb { PumpRgb(TreatmentMarks.color("long", dark: dark)) }
    static func more(_ dark: Bool) -> PumpRgb { PumpRgb(hex: dark ? 0xFFD045 : 0x9A7300) }
    static func sleep(_ dark: Bool) -> PumpRgb { PumpRgb(hex: dark ? 0x9FA8DA : 0x3949AB) }
    private static let grey = PumpRgb(hex: 0x808080)

    /// A range area's colour inside a band and its opacity's factor (nil = unchanged): the hue of less / more insulin
    /// (amber hue only: no saturation pass, round 17), the colour gone for a pause (most of its strength too), 80 % of it
    /// and half its strength gone for the pump holding.
    static func look(_ k: FloorKind, row: PumpRgb, dark: Bool) -> (PumpRgb, Double)? {
        switch k {
        case .less: (hue(row, less(dark), 0.9), 1)
        case .more: (hue(row, more(dark), 0.9), 1)
        case .paused, .stopped: (saturation(row, grey, 1), 0.3)
        case .holding: (saturation(row, grey, 0.8), 0.45)
        default: nil
        }
    }

    /// The hour grid's opacity factor inside a band: the pause's fade reaches the grid too.
    static func gridFactor(_ k: FloorKind) -> CGFloat {
        switch k {
        case .paused, .stopped: 0.3
        case .holding: 0.45
        default: 1
        }
    }

    /// The grid's factor at `x`.
    static func gridFactor(at x: CGFloat, _ bands: [Drawn]) -> CGFloat {
        bands.first { x >= $0.a && x < $0.b }.map { gridFactor($0.kind) } ?? 1
    }

    // MARK: drawing

    /// A range area across the plot: `top`…`bottom` pt, its colour (opaque) and opacity.
    struct Row {
        var top, bottom: CGFloat
        var color: CGColor
        var alpha: CGFloat
    }

    /// The range areas from `left` to `right`, each band's piece in its look (`look`); no bands: one rect each.
    static func fillRows(
        _ ctx: CGContext, _ rows: [Row], bands: [Drawn], left: CGFloat, right: CGFloat, dark: Bool
    ) {
        for row in rows {
            func fill(_ a: CGFloat, _ b: CGFloat, _ c: CGColor) {
                guard b > a else { return }
                ctx.setFillColor(c)
                ctx.fill(CGRect(x: a, y: row.top, width: b - a, height: row.bottom - row.top))
            }
            var x = left
            for band in bands {
                fill(x, band.a, row.color.a(row.alpha))
                let lk = look(band.kind, row: PumpRgb(row.color), dark: dark)
                fill(band.a, band.b, lk.map { $0.0.cg.a(row.alpha * CGFloat($0.1)) } ?? row.color.a(row.alpha))
                x = band.b
            }
            fill(x, right, row.color.a(row.alpha))
        }
    }

    /// Over the range areas and the grid (before the readings): each band's own marks from the plot's `top` to `floor`
    /// (the area's band's floor where it's drawn): the faint tint outside the range areas (less / more), the hatching
    /// (a pause, a stop; every other line while the pump holds), the dot screen (limited), an even veil (manual: a
    /// person sets the basal, nothing missing), sleep's tint (contracts/graph/pump/bands.json `marks`). `knockout` (a tinted widget): a plain tint for
    /// the hue bands, whose colour a mask drops; every mark at half strength there, as the range areas.
    static func drawOver(
        _ ctx: CGContext, _ bands: [Drawn], rows: [Row], left: CGFloat, top: CGFloat, floor: CGFloat,
        _ pal: GraphPalette, d: CGFloat
    ) {
        let dark = pal.dark
        let k: CGFloat = pal.decor < 1 ? 0.5 : 1
        for band in bands {
            let r = CGRect(x: band.a, y: top, width: band.b - band.a, height: floor - top)
            ctx.saveGState()
            ctx.clip(to: r)
            switch band.kind {
            case .less, .more:
                let c = (band.kind == .less ? less(dark) : more(dark)).cg
                if pal.knockout {
                    ctx.setFillColor(c.a((dark ? 0.17 : 0.10) * k))
                    ctx.fill(r)
                } else {
                    // a span far above the range still shows it was in the mode
                    outside(ctx, r, rows)
                    ctx.setFillColor(c.a((dark ? 0.07 : 0.045) * k))
                    ctx.fill(r)
                }
            case .sleep:
                ctx.setFillColor(sleep(dark).cg.a((dark ? 0.20 : 0.12) * k))
                ctx.fill(r)
            case .limited:
                dotScreen(ctx, r, rows: rows, left: left, pal, d: d, k: k)
            case .manual:
                ctx.setFillColor(dark ? CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 0.09 * k) : pal.ink.a(0.07 * k))
                ctx.fill(r)
            case .paused, .stopped:
                hatch(ctx, r, rows: rows, alarm: band.kind == .stopped, left: left, pal, d: d, k: k)
            case .holding:
                hatch(ctx, r, rows: rows, alarm: false, left: left, pal, d: d, k: k, every: 2)
            case .flowing: break
            }
            ctx.restoreGState()
        }
    }

    /// Clips to `r` without the range areas.
    private static func outside(_ ctx: CGContext, _ r: CGRect, _ rows: [Row]) {
        ctx.addRect(r)
        for row in rows { ctx.addRect(CGRect(x: r.minX, y: row.top, width: r.width, height: row.bottom - row.top)) }
        ctx.clip(using: .evenOdd)
    }

    /// Faint 45° lines, 5 dp apart from the plot's left (neighbouring bands line up), each stretch in the colour of
    /// the range area it crosses (soft ink outside them); all red when the pump stopped (`alarm`); `every` = 2 draws every
    /// other line.
    private static func hatch(
        _ ctx: CGContext, _ r: CGRect, rows: [Row], alarm: Bool, left: CGFloat, _ pal: GraphPalette, d: CGFloat,
        k: CGFloat, every: CGFloat = 1
    ) {
        let dark = pal.dark
        let step = 5 * d * every
        ctx.setLineWidth(0.8 * d)
        func lines(_ c: CGColor) {
            ctx.setStrokeColor(c)
            let h = r.height
            var x0 = left + ((r.minX - h - left) / step).rounded(.down) * step
            while x0 < r.maxX {
                ctx.move(to: CGPoint(x: x0, y: r.maxY))
                ctx.addLine(to: CGPoint(x: x0 + h, y: r.minY))
                x0 += step
            }
            ctx.strokePath()
        }
        if alarm {
            lines(pal.low.a((dark ? 0.45 : 0.32) * k))
            return
        }
        ctx.saveGState()
        outside(ctx, r, rows)
        lines(pal.inkSoft.a((dark ? 0.26 : 0.18) * k))
        ctx.restoreGState()
        for row in rows {
            ctx.saveGState()
            ctx.clip(to: CGRect(x: r.minX, y: row.top, width: r.width, height: row.bottom - row.top))
            lines(row.color.a((dark ? 0.55 : 0.42) * k))
            ctx.restoreGState()
        }
    }

    /// A fine hexagonal dot screen, each dot in the colour of the range area it sits in (soft ink outside them): no
    /// tint and no fade, so it can't read as a pause (insulin still flows; the loop just isn't steering it).
    private static func dotScreen(
        _ ctx: CGContext, _ r: CGRect, rows: [Row], left: CGFloat, _ pal: GraphPalette, d: CGFloat, k: CGFloat
    ) {
        let dark = pal.dark
        let step = 4.6 * d, dr = 0.62 * d
        func colour(_ y: CGFloat) -> CGColor {
            for row in rows where y >= row.top && y <= row.bottom { return row.color.a((dark ? 0.62 : 0.5) * k) }
            return pal.inkSoft.a((dark ? 0.34 : 0.26) * k)
        }
        var i = 0
        var y = r.minY + step / 2
        while y < r.maxY {
            // a fixed phase from the plot's left, so neighbouring bands line up
            let off = i % 2 == 0 ? 0 : step / 2
            var x = left + ((r.minX - left) / step).rounded(.down) * step + off
            ctx.setFillColor(colour(y))
            while x < r.maxX + step {
                ctx.fillEllipse(in: CGRect(x: x - dr, y: y - dr, width: 2 * dr, height: 2 * dr))
                x += step
            }
            y += step * 0.866
            i += 1
        }
    }
}
