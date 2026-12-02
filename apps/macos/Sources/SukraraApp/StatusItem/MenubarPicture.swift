// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreText
import SukraraGraph

/// The status item's picture beside the title: the value's pill, the trend arrow or ring, or the sparkline
/// (`MenubarTitle`). The pill is the battery's way (macOS and iOS draw the percentage cut out of the filled battery,
/// #258): a filled shape with the value cut out, so the digits show the bar itself on any bar, light, dark, tinted by
/// the wallpaper or solid with Reduce Transparency. With nothing in a range colour the whole picture is a template
/// image (black and clear: the system inks it like every other icon, highlights it when the panel is open and dims it
/// on an inactive display); with a range colour it is drawn in `MenubarInk`'s inks for the bar's appearance, each
/// readable at 4.5:1 on that bar, which is also what the cut-out digits get against the pill. Drawn when the bar
/// draws it, so each display's bar gets its own appearance's colours.
enum MenubarPicture {
    static let pillHeight: CGFloat = 17
    /// The room between the digits and the pill's sides where they are straight; round ends add what their curve
    /// takes at the digits' height (`pillPadding`).
    static let pillInset: CGFloat = 5
    static let arrowSize: CGFloat = 15
    static let gap: CGFloat = 3
    /// The room the sparkline keeps past its end dot for the ray, which it leaves out after the arrow: cut off.
    static let rayRoom: CGFloat = 3.5

    /// The digits cut out of the pill: bold, so the strokes stay open at menu bar size.
    static let pillFont = NSFont.monospacedDigitSystemFont(ofSize: 12.5, weight: .bold) as CTFont

    /// The picture for `title`: nil when the title is text alone; a SF Symbol stands alone (no readings, the sensor
    /// ended, warming up).
    static func image(_ title: MenubarTitle) -> NSImage? {
        if case .symbol(let name) = title.mark {
            let img = NSImage(systemSymbolName: name, accessibilityDescription: nil)?
                .withSymbolConfiguration(.init(pointSize: NSFont.systemFontSize, weight: .medium))
            img?.isTemplate = true
            return img
        }
        let size = self.size(title)
        guard size.width > 0 else { return nil }
        let img = NSImage(size: size, flipped: false) { rect in
            let dark = StatusItemController.isDark(NSAppearance.currentDrawing())
            guard let ctx = NSGraphicsContext.current?.cgContext,
                let cg = cgImage(title, dark: dark, scale: max(2, ctx.userSpaceToDeviceSpaceTransform.a))
            else { return false }
            ctx.draw(cg, in: rect)
            return true
        }
        img.isTemplate = template(title)
        return img
    }

    /// Nothing in a colour of its own: the system inks it (light / dark bar, the highlight, an inactive display).
    static func template(_ title: MenubarTitle) -> Bool { title.tint == .plain }

    /// The corner radius of each choice: square, rounded (5.5 pt), round (a capsule).
    static func pillRadius(_ c: MenubarStyle.Corners) -> CGFloat {
        switch c {
        case .square: 0
        case .rounded: 5.5
        case .round: pillHeight / 2
        }
    }

    /// The room on each side of the digits: `pillInset` plus how far the corner's curve reaches in at the digits'
    /// top and bottom (a capsule's half circle: about 1.4 pt; the rounded corners' barely anything), to the half
    /// point, so a capsule is only as much wider as its round ends need.
    static func pillPadding(_ c: MenubarStyle.Corners) -> CGFloat {
        let r = pillRadius(c)
        let d = max(0, CTFontGetCapHeight(pillFont) / 2 - (pillHeight / 2 - r))
        return ((pillInset + r - (r * r - d * d).squareRoot()) * 2).rounded(.up) / 2
    }

    static func pillWidth(_ text: String, _ c: MenubarStyle.Corners = .round) -> CGFloat {
        (CGFloat(CTLineGetTypographicBounds(pillLine(text), nil, nil, nil)) + 2 * pillPadding(c)).rounded(.up)
    }

    /// `text` in the pill's font, in black (drawn as a cut-out).
    static func pillLine(_ text: String) -> CTLine {
        CTLineCreateWithAttributedString(
            NSAttributedString(
                string: text,
                attributes: [
                    NSAttributedString.Key(kCTFontAttributeName as String): pillFont,
                    NSAttributedString.Key(kCTForegroundColorAttributeName as String): CGColor(
                        srgbRed: 0, green: 0, blue: 0, alpha: 1),
                ]))
    }

    /// The parts left to right: the pill (when the value is one), the mark right beside the value (the owner: a value
    /// and its arrow always side by side), then the sparkline after the arrow (`Trend.both`).
    static func size(_ title: MenubarTitle) -> CGSize {
        var w: CGFloat = 0, h: CGFloat = 0
        if title.pill, !title.value.isEmpty {
            w += pillWidth(title.value, title.corners)
            h = pillHeight
        }
        let mark: CGSize? =
            switch title.mark {
            case .arrow, .ring: CGSize(width: arrowSize, height: arrowSize)
            case .spark: GlucoseCard.sparkSize
            case .symbol, .none: nil
            }
        if let mark {
            w += (w > 0 ? gap : 0) + mark.width
            h = max(h, mark.height)
        }
        if title.spark != nil {
            w += (w > 0 ? gap : 0) + GlucoseCard.sparkSize.width - rayRoom
            h = max(h, GlucoseCard.sparkSize.height)
        }
        return CGSize(width: w, height: h)
    }

    /// The picture as pixels for a bar of that appearance (the app, the snapshots and the tests draw this one):
    /// black and clear for a template, else the inks of `MenubarInk`.
    static func cgImage(_ title: MenubarTitle, dark: Bool, scale: CGFloat = 2) -> CGImage? {
        let size = size(title)
        guard size.width > 0,
            let ctx = CGContext(
                data: nil, width: Int((size.width * scale).rounded(.up)),
                height: Int((size.height * scale).rounded(.up)), bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { return nil }
        ctx.scaleBy(x: scale, y: scale)
        let template = template(title)
        let black = CGColor(srgbRed: 0, green: 0, blue: 0, alpha: 1)
        // the bar's own ink (what its text is drawn in) and the value's
        let bar =
            template ? black : CGColor(srgbRed: dark ? 1 : 0, green: dark ? 1 : 0, blue: dark ? 1 : 0, alpha: 0.85)
        let ink =
            template
            ? black
            : MenubarInk.rgb(title.tint, dark: dark).map { CGColor(srgbRed: $0.r, green: $0.g, blue: $0.b, alpha: 1) }
                ?? bar
        // the line in the bar's ink (grey when stale), the end dot in the value's
        let line = title.tint == .grey ? ink : bar
        func spark(_ s: MenubarSpark) -> CGImage? {
            GlucoseCard.sparkline(
                s.readings, now: s.now, bands: s.bands, rate: s.rate, stale: title.strike, ink: line, dot: ink,
                ray: s.ray, scale: scale)
        }
        var x: CGFloat = 0
        if title.pill, !title.value.isEmpty {
            let w = pillWidth(title.value, title.corners)
            let rect = CGRect(x: 0, y: (size.height - pillHeight) / 2, width: w, height: pillHeight)
            drawPill(ctx, title.value, in: rect, fill: ink, radius: pillRadius(title.corners))
            x = w + gap
        }
        switch title.mark {
        case .arrow(let rate, let band):
            drawMark(
                ctx, GlucoseCard.trendImage(rate: rate, band: band, size: arrowSize, scale: scale, color: ink), x, size)
            x += arrowSize + gap
        case .ring:
            drawMark(
                ctx, GlucoseCard.trendImage(rate: nil, band: nil, size: arrowSize, scale: scale, color: ink), x, size)
            x += arrowSize + gap
        case .spark(let s):
            drawMark(ctx, spark(s), x, size)
        case .symbol, .none: break
        }
        if let s = title.spark { drawMark(ctx, spark(s), x, size) }
        return ctx.makeImage()
    }

    private static func drawMark(_ ctx: CGContext, _ img: CGImage?, _ x: CGFloat, _ size: CGSize) {
        guard let img else { return }
        let scale = ctx.ctm.a
        let w = CGFloat(img.width) / scale, h = CGFloat(img.height) / scale
        ctx.draw(img, in: CGRect(x: x, y: (size.height - h) / 2, width: w, height: h))
    }

    /// The filled pill with `text` cut out of it (the bar shows through the digits).
    private static func drawPill(_ ctx: CGContext, _ text: String, in rect: CGRect, fill: CGColor, radius: CGFloat) {
        ctx.saveGState()
        ctx.addPath(CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil))
        ctx.setFillColor(fill)
        ctx.fillPath()
        let line = pillLine(text)
        let width = CTLineGetTypographicBounds(line, nil, nil, nil)
        // centred on the digits' cap height, as the bar centres its own text
        let cap = CTFontGetCapHeight(pillFont)
        ctx.setBlendMode(.destinationOut)
        ctx.textPosition = CGPoint(x: rect.midX - CGFloat(width) / 2, y: rect.midY - cap / 2)
        CTLineDraw(line, ctx)
        ctx.restoreGState()
    }
}
