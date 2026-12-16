// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// The pump panes' pictures, drawn by the renderer itself: the active insulin shape alone on the pane's ground (its tiles,
/// the *How to read it* grid) and the pump status line's statuses (`tile`, `stretch`). Android's `PumpPreview` the same.
public enum PumpPreview {
    /// What the shape says while the pump hasn't: the settings' example (Android `ExampleCard`), u, u/h and u.
    public static let exampleIob = 6.2
    public static let exampleRate = 0.57
    public static let examplePeak = 4.4

    /// *How to read it*'s columns, active insulin: none, a little, some, and the two that end at `darkest`, the darkest
    /// colour's.
    public static func columns(_ darkest: Double) -> [Double] {
        darkest < 4
            ? [0, darkest / 8, darkest / 4, darkest / 2, darkest]
            : [0, 0.5, 2, (2 * darkest).squareRoot().rounded(), darkest]
    }

    /// A shape's input at `now`: `iob` active (nil = no data), `rate` going in (u/h), her `usual`.
    public static func card(
        now: Int64, iob: Double?, rate: Double?, usual: Double, flow: PumpFlow = .flowing, state: OverrideKind? = nil,
        bolus: PumpCard.Bolus? = nil
    ) -> PumpCard {
        PumpCard(
            t: now - 60, iob: iob, rate: rate, flow: flow, usual: usual, bolus: bolus,
            states: state.map { [PumpCard.State($0)] } ?? [])
    }

    /// `card`'s shape in `kind` as an image `side` points square at `scale`, on `ground` (the pane's colour behind it),
    /// with her scale (`look`); nil when the card has no shape.
    public static func image(
        _ card: PumpCard, kind: PumpShapeKind, look: PumpScale, now: Int64, words: CardWords, side: CGFloat,
        scale: CGFloat, ground: CGColor, dark: Bool
    ) -> CGImage? {
        let px = Int((side * scale).rounded())
        guard
            let face = PumpFace.of(
                card, kind: kind, now: now, full: look.tip(card.usual), shown: [], words: words),
            let ctx = CGContext(
                data: nil, width: px, height: px, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        // the card's drawing is top-down
        ctx.translateBy(x: 0, y: CGFloat(px))
        ctx.scaleBy(x: scale, y: -scale)
        let pal = GraphPalette.of(dark: dark)
        let inks = PumpInks.of(face, peak: look.peak(card.peak), ground: PumpRgb(ground), pal)
        _ = PumpShape.draw(
            ctx, face, inks, center: CGPoint(x: side / 2, y: side / 2), radius: side * 0.42, d: 1, words: words)
        return ctx.makeImage()
    }

    /// The status tile's corners, dp: a piece cut from the graph, softened; less at the bottom, over the line.
    private static let tileTopDp: CGFloat = 12
    private static let tileBottomDp: CGFloat = 4
    /// The tile's icon, of the tile's side, and how far its hatching and dots stop from it (dp).
    private static let tileIcon: CGFloat = 0.56
    private static let tileClearDp: CGFloat = 1.6
    /// The tile's dots are this much larger than the graph's: a few of them, not a screen.
    private static let tileDots: CGFloat = 1.4
    private static let marked: Set<FloorKind> = [.stopped, .paused, .holding, .limited]
    /// The side a tile is laid out for (dp, Android's row): another size is the same picture to scale.
    private static let tileDp: CGFloat = 40

    /// A status's tile's ground (contracts/graph/pump/bands.json `tile`): its colour and opacity (0…255). The status's own
    /// colour where it has one, grey where it takes the graph's away or has none; never the range's green.
    static func tileGround(_ kind: FloorKind, _ pal: GraphPalette) -> (PumpRgb, Int) {
        let dark = pal.dark, soft = PumpRgb(pal.inkSoft)
        switch kind {
        case .less: return (PumpBands.less(dark), dark ? 0x40 : 0x2A)
        case .more: return (PumpBands.more(dark), dark ? 0x40 : 0x2A)
        case .sleep: return (PumpBands.sleep(dark), dark ? 0x40 : 0x2A)
        case .limited: return (soft, 0x17)
        case .manual: return (soft, dark ? 0x18 : 0x34)
        default: return (soft, dark ? 0x4C : 0x3C)
        }
    }

    /// THE picture of a status of the line in a settings row, `side` points square on the row's `ground`: a tile with the
    /// status's own colour and marks (the graph's own: `PumpBands`), kept clear of its icon, and its line under it.
    /// Without `shade` (*Only the line*): the tile's outline alone. `contrast`: macOS's increased contrast outlines it.
    public static func tile(
        _ kind: FloorKind, shade: Bool, side: CGFloat, scale: CGFloat, ground: CGColor, dark: Bool,
        contrast: Bool = false
    ) -> CGImage? {
        picture(side, side, scale) { ctx in
            let pal = GraphPalette.of(dark: dark), s = side, d = side / tileDp
            let lineY = s - PumpFloor.thickDp * d / 2
            let bottom = lineY - PumpFloor.thickDp * d / 2 - 1.6 * d
            func shape(_ inset: CGFloat) -> CGPath {
                tilePath(
                    CGRect(x: inset, y: inset, width: s - 2 * inset, height: bottom - 2 * inset),
                    top: tileTopDp * d - inset, low: tileBottomDp * d - inset)
            }
            let half = s * tileIcon / 2
            let at = CGRect(x: s / 2 - half, y: bottom / 2 - half, width: 2 * half, height: 2 * half)
            if shade {
                let (colour, alpha) = tileGround(kind, pal)
                let rows = [PumpBands.Row(top: 0, bottom: s, color: colour.cg, alpha: CGFloat(alpha) / 255)]
                let bands = [PumpBands.Drawn(kind: kind, a: 0, b: s)]
                ctx.saveGState()
                ctx.addPath(shape(0))
                ctx.clip()
                PumpBands.fillRows(ctx, rows, bands: bands, left: 0, right: s, dark: dark)
                ctx.beginTransparencyLayer(auxiliaryInfo: nil)
                PumpBands.drawOver(
                    ctx, bands, rows: rows, left: 0, top: 0, floor: s, pal, d: kind == .limited ? d * tileDots : d)
                if marked.contains(kind) {
                    // the marks stop short of the icon
                    ctx.setBlendMode(.destinationOut)
                    ctx.beginTransparencyLayer(auxiliaryInfo: nil)
                    ctx.setBlendMode(.normal)
                    for i in 0..<16 {
                        let a = CGFloat(i) * .pi / 8, by = tileClearDp * d
                        PumpArea.floorIcon(ctx, kind, box: at.offsetBy(dx: by * cos(a), dy: by * sin(a)), pal, d: d)
                    }
                    ctx.endTransparencyLayer()
                }
                ctx.endTransparencyLayer()
                ctx.restoreGState()
            }
            if !shade || contrast {
                ctx.setStrokeColor(contrast ? pal.ink : pal.inkSoft.a(dark ? 0x80 : 0x66))
                ctx.setLineWidth(d)
                ctx.addPath(shape(d / 2))
                ctx.strokePath()
            }
            let g = PumpRgb(ground)
            PumpArea.drawSegments(
                ctx, [PumpFloor.Drawn(kind: kind, a: 0, b: s, percent: nil, iconX: nil)], ly: lineY, pal, ground: g,
                d: d)
            // nothing shows through the stop sign's mark
            if kind == .stopped {
                ctx.setFillColor(ground)
                ctx.fillEllipse(in: at.insetBy(dx: half * 0.4, dy: half * 0.4))
            }
            PumpArea.floorIcon(ctx, kind, box: at, pal, d: d)
        }
    }

    /// A status's icon alone in its own colour, `side` points square, where it says what the pump does now and not what the
    /// graph draws (there: `tile`).
    public static func icon(_ kind: FloorKind, side: CGFloat, scale: CGFloat, dark: Bool) -> CGImage? {
        picture(side, side, scale) { ctx in
            PumpArea.floorIcon(
                ctx, kind, box: CGRect(x: 0, y: 0, width: side, height: side), .of(dark: dark),
                d: side / PumpFloor.iconDp)
        }
    }

    /// A rectangle with its two top corners `top` round and its two bottom ones `low`.
    private static func tilePath(_ r: CGRect, top: CGFloat, low: CGFloat) -> CGPath {
        let p = CGMutablePath()
        p.move(to: CGPoint(x: r.minX + top, y: r.minY))
        p.addArc(
            tangent1End: CGPoint(x: r.maxX, y: r.minY), tangent2End: CGPoint(x: r.maxX, y: r.maxY), radius: top)
        p.addArc(
            tangent1End: CGPoint(x: r.maxX, y: r.maxY), tangent2End: CGPoint(x: r.minX, y: r.maxY), radius: low)
        p.addArc(
            tangent1End: CGPoint(x: r.minX, y: r.maxY), tangent2End: CGPoint(x: r.minX, y: r.minY), radius: low)
        p.addArc(
            tangent1End: CGPoint(x: r.minX, y: r.minY), tangent2End: CGPoint(x: r.maxX, y: r.minY), radius: top)
        p.closeSubpath()
        return p
    }

    /// The size a `stretch` is laid out for, dp.
    private static let stretchW: CGFloat = 280
    private static let stretchH: CGFloat = 46
    /// The stretch's ranges, dp tall; the status's icon and its line stand under them.
    private static let stretchPlotDp: CGFloat = 30

    /// A wide piece of the graph with `kind` in its middle, `width` points wide, as the choice between *Line and shading*
    /// (`shade`) and *Only the line* shows it: the ranges and readings, the status's icon and its line.
    public static func stretch(
        _ kind: FloorKind, shade: Bool, width w: CGFloat, scale: CGFloat, ground: CGColor, dark: Bool
    ) -> CGImage? {
        let d = w / stretchW, h = stretchH * d
        return picture(w, h, scale) { ctx in
            let pal = GraphPalette.of(dark: dark)
            let lineY = h - PumpFloor.thickDp * d / 2, plot = stretchPlotDp * d
            let from = w * 0.28, to = w * 0.72
            let rows = [
                PumpBands.Row(top: 0, bottom: plot * 0.34, color: pal.target, alpha: (dark ? 0x30 : 0x24) / 255),
                PumpBands.Row(top: plot * 0.34, bottom: plot, color: pal.tight, alpha: (dark ? 0x4C : 0x3C) / 255),
            ]
            let bands = shade ? [PumpBands.Drawn(kind: kind, a: from, b: to)] : []
            PumpBands.fillRows(ctx, rows, bands: bands, left: 0, right: w, dark: dark)
            PumpBands.drawOver(ctx, bands, rows: rows, left: 0, top: 0, floor: plot, pal, d: d)
            ctx.setFillColor(pal.tight)
            let n = Int(w / (4.6 * d)), r = 1.2 * d
            for i in 0...n {
                let x = w * CGFloat(i) / CGFloat(n)
                let y = plot * (0.66 - 0.12 * sin(6.4 * CGFloat(i) / CGFloat(n) + 0.4))
                ctx.fillEllipse(in: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r))
            }
            PumpArea.drawSegments(
                ctx, [PumpFloor.Drawn(kind: kind, a: from, b: to, percent: nil, iconX: nil)], ly: lineY, pal,
                ground: PumpRgb(ground), d: d)
            let gh = PumpFloor.iconDp * d
            let top = lineY - PumpFloor.thickDp * d / 2 - gh - 1 * d
            PumpArea.floorIcon(ctx, kind, box: CGRect(x: from, y: top, width: gh, height: gh), pal, d: d)
        }
    }

    /// What `draw` puts on a clear picture `w` × `h` points at `scale`, top-down as the card draws.
    private static func picture(_ w: CGFloat, _ h: CGFloat, _ scale: CGFloat, _ draw: (CGContext) -> Void) -> CGImage? {
        let pw = Int((w * scale).rounded()), ph = Int((h * scale).rounded())
        guard
            let ctx = CGContext(
                data: nil, width: pw, height: ph, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.translateBy(x: 0, y: CGFloat(ph))
        ctx.scaleBy(x: scale, y: -scale)
        draw(ctx)
        return ctx.makeImage()
    }
}
