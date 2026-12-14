// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// Settings › Pump's pictures, drawn by the renderer itself (docs/50 "The active-insulin shape": the Shape tiles, the
/// "How to read it" grid, *Full at*'s previews, the floor line's icons): the shape exactly as a card draws it, alone on
/// the pane's ground. Android's `PumpPreview` the same; the prototype's `PumpStylePicker`.
public enum PumpPreview {
    /// Her usual when the pump hasn't said it yet (under a day of data): the prototype's made-up 780G's, u/h.
    public static let typicalUsual = 0.57
    /// The tiles' moment: 2u active, her usual going in.
    public static let tileIob = 2.0
    /// The grid's columns: active insulin, u.
    public static let columns = [0.0, 0.5, 2.0, 8.0]
    /// The grid's rows: what the pump gives now as a share of her usual (none, low, usual, a lot).
    public static let rows = [0.0, 0.5, 1.0, 2.4]

    /// The other states under the grid.
    public enum Other: CaseIterable, Sendable { case bolus, paused, stopped, noData }

    /// A shape's input at `now`: `iob` active (nil = no data), `rate` going in (u/h), her `usual`.
    public static func card(
        now: Int64, iob: Double?, rate: Double?, usual: Double, flow: PumpFlow = .flowing, state: OverrideKind? = nil,
        bolus: PumpCard.Bolus? = nil
    ) -> PumpCard {
        PumpCard(
            t: now - 60, iob: iob, rate: rate, flow: flow, usual: usual, bolus: bolus,
            states: state.map { [PumpCard.State($0)] } ?? [])
    }

    /// The grid's cell in row `row` (of `rows`) and column `col` (of `columns`).
    public static func cell(now: Int64, row: Int, col: Int, usual: Double) -> PumpCard {
        card(now: now, iob: columns[col], rate: rows[row] * usual, usual: usual)
    }

    /// One of the states under the grid, alone as the shape draws it alone.
    public static func other(now: Int64, _ o: Other, usual: Double) -> PumpCard {
        switch o {
        case .bolus:
            card(
                now: now, iob: 2, rate: usual, usual: usual, state: .bolus,
                bolus: PumpCard.Bolus(delivered: 3, programmed: 6.5))
        case .paused: card(now: now, iob: 0.9, rate: 0, usual: usual, flow: .paused, state: .paused)
        case .stopped: card(now: now, iob: 1.8, rate: 0, usual: usual, flow: .stopped, state: .stopped)
        case .noData: card(now: now, iob: nil, rate: nil, usual: usual)
        }
    }

    /// `card`'s shape in `kind` as an image `side` points square at `scale`, on `ground` (the pane's colour behind it),
    /// full at `fullFixed` u/h (nil = twice its usual); nil when the card has no shape.
    public static func image(
        _ card: PumpCard, kind: PumpShapeKind, fullFixed: Double?, now: Int64, words: CardWords, side: CGFloat,
        scale: CGFloat, ground: CGColor, dark: Bool
    ) -> CGImage? {
        let px = Int((side * scale).rounded())
        guard
            let face = PumpFace.of(
                card, kind: kind, now: now, full: PumpUsual.full(usual: card.usual, fixed: fullFixed), shown: [],
                words: words),
            let ctx = CGContext(
                data: nil, width: px, height: px, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        // the card's drawing is top-down
        ctx.translateBy(x: 0, y: CGFloat(px))
        ctx.scaleBy(x: scale, y: -scale)
        let pal = GraphPalette.of(dark: dark)
        let inks = PumpInks.of(face, peak: card.peak, ground: PumpRgb(ground), pal)
        _ = PumpShape.draw(
            ctx, face, inks, center: CGPoint(x: side / 2, y: side / 2), radius: side * 0.42, d: 1, words: words)
        return ctx.makeImage()
    }

    /// `kind`'s floor-line icon as an image `side` points square, in its colours on the dark or light card.
    public static func floorIcon(_ kind: FloorKind, side: CGFloat, scale: CGFloat, dark: Bool) -> CGImage? {
        let px = Int((side * scale).rounded())
        guard
            let ctx = CGContext(
                data: nil, width: px, height: px, bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.translateBy(x: 0, y: CGFloat(px))
        ctx.scaleBy(x: scale, y: -scale)
        PumpArea.floorIcon(ctx, kind, box: CGRect(x: 0, y: 0, width: side, height: side), .of(dark: dark), d: 1)
        return ctx.makeImage()
    }
}
