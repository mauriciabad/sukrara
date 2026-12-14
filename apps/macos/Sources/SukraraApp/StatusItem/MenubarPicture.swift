// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreText
import SukraraGraph

/// The status item's picture beside the title: the value's pill, the trend arrow or ring and the sparkline, in the
/// person's layout (`MenubarStyle.Trend`, `parts`). The pill is the battery's way (macOS and iOS draw the percentage cut out of the filled battery,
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
    /// The room the sparkline keeps past its end dot for its ray, cut off when it has none (beside the arrow).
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

    /// One piece of the picture: active insulin is last (`iob`), after the value and everything that is the glucose's.
    enum Part: Equatable { case pill, mark, spark, iob }

    /// Active insulin's font: the title's (13 pt medium, tabular digits), so it reads as the title's own text.
    static let iobFont = NSFont.monospacedDigitSystemFont(ofSize: NSFont.systemFontSize, weight: .medium) as CTFont

    /// Active insulin goes in the picture (last): unless the picture is before the title, where the title writes it
    /// after the value's arrow (`MenubarItemView`, `StatusItemController.buttonTitle`).
    static func iobInPicture(_ title: MenubarTitle) -> Bool { title.iob != nil && !leading(title) }

    /// `text` in active insulin's font, in `ink`.
    static func iobLine(_ text: String, ink: CGColor) -> CTLine {
        CTLineCreateWithAttributedString(
            NSAttributedString(
                string: text,
                attributes: [
                    NSAttributedString.Key(kCTFontAttributeName as String): iobFont,
                    NSAttributedString.Key(kCTForegroundColorAttributeName as String): ink,
                ]))
    }

    static func iobWidth(_ text: String) -> CGFloat {
        CGFloat(CTLineGetTypographicBounds(iobLine(text, ink: CGColor(gray: 0, alpha: 1)), nil, nil, nil)).rounded(.up)
    }

    /// The picture's pieces left to right. The arrow (or ring) always follows the value: after the pill, or, when the
    /// value is text and the sparkline goes on its left, in the title right after the text (`attachedArrow`), the
    /// picture then being the sparkline alone before the title (`leading`).
    static func parts(_ title: MenubarTitle) -> [Part] {
        let pill = title.pill && !title.value.isEmpty
        let mark: Bool =
            switch title.mark {
            case .arrow, .ring: true
            case .symbol, .none: false
            }
        let spark = title.spark != nil
        let iob: [Part] = iobInPicture(title) ? [.iob] : []
        if pill {
            return (spark && title.sparkLeft ? [.spark] : []) + [.pill] + (mark ? [.mark] : [])
                + (spark && !title.sparkLeft ? [.spark] : []) + iob
        }
        if spark && title.sparkLeft { return [.spark] }
        return (mark ? [.mark] : []) + (spark ? [.spark] : []) + iob
    }

    /// The picture goes before the title (the sparkline on the left of a text value).
    static func leading(_ title: MenubarTitle) -> Bool {
        title.sparkLeft && title.spark != nil && !(title.pill && !title.value.isEmpty)
    }

    /// The arrow is in the title, right after the value's text (`arrowImage`): the picture is on the value's left.
    static func attachedArrow(_ title: MenubarTitle) -> Bool {
        guard leading(title) else { return false }
        if case .arrow = title.mark { return true }
        return title.mark == .ring
    }

    /// The sparkline's width: without its ray it leaves out the room the ray takes.
    static func sparkWidth(_ s: MenubarSpark) -> CGFloat { GlucoseCard.sparkSize.width - (s.ray ? 0 : rayRoom) }

    static func size(_ title: MenubarTitle) -> CGSize {
        var w: CGFloat = 0, h: CGFloat = 0
        for part in parts(title) {
            let size: CGSize =
                switch part {
                case .pill: CGSize(width: pillWidth(title.value, title.corners), height: pillHeight)
                case .mark: CGSize(width: arrowSize, height: arrowSize)
                case .spark:
                    CGSize(width: title.spark.map(sparkWidth) ?? 0, height: GlucoseCard.sparkSize.height)
                case .iob: CGSize(width: iobWidth(title.iob ?? ""), height: pillHeight)
                }
            w += (w > 0 ? gap : 0) + size.width
            h = max(h, size.height)
        }
        return CGSize(width: w, height: h)
    }

    /// The trend arrow (or ring) alone, as the title's attachment after the value's text: a template unless coloured.
    static func arrowImage(_ title: MenubarTitle) -> NSImage? {
        guard attachedArrow(title) else { return nil }
        let img = NSImage(size: NSSize(width: arrowSize, height: arrowSize), flipped: false) { rect in
            let dark = StatusItemController.isDark(NSAppearance.currentDrawing())
            guard let ctx = NSGraphicsContext.current?.cgContext,
                let cg = markImage(
                    title, ink: inks(title, dark: dark).ink, scale: max(2, ctx.userSpaceToDeviceSpaceTransform.a))
            else { return false }
            ctx.draw(cg, in: rect)
            return true
        }
        img.isTemplate = template(title)
        return img
    }

    /// The bar's own ink (what its text is drawn in) and the value's: black for a template.
    static func inks(_ title: MenubarTitle, dark: Bool) -> (bar: CGColor, ink: CGColor) {
        let black = CGColor(srgbRed: 0, green: 0, blue: 0, alpha: 1)
        if template(title) { return (black, black) }
        let bar = CGColor(srgbRed: dark ? 1 : 0, green: dark ? 1 : 0, blue: dark ? 1 : 0, alpha: 0.85)
        let ink =
            MenubarInk.rgb(title.tint, dark: dark).map { CGColor(srgbRed: $0.r, green: $0.g, blue: $0.b, alpha: 1) }
            ?? bar
        return (bar, ink)
    }

    private static func markImage(_ title: MenubarTitle, ink: CGColor, scale: CGFloat) -> CGImage? {
        switch title.mark {
        case .arrow(let rate, let band, let arrows):
            GlucoseCard.trendImage(rate: rate, band: band, arrows: arrows, size: arrowSize, scale: scale, color: ink)
        case .ring:
            GlucoseCard.trendImage(rate: nil, band: nil, arrows: .turning, size: arrowSize, scale: scale, color: ink)
        case .symbol, .none: nil
        }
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
        let (bar, ink) = inks(title, dark: dark)
        // the line in the bar's ink (grey when stale), its tip and end dot in the value's
        let line = title.tint == .grey ? ink : bar
        var x: CGFloat = 0
        for part in parts(title) {
            switch part {
            case .pill:
                let w = pillWidth(title.value, title.corners)
                let rect = CGRect(x: x, y: (size.height - pillHeight) / 2, width: w, height: pillHeight)
                drawPill(ctx, title.value, in: rect, fill: ink, radius: pillRadius(title.corners))
                x += w + gap
            case .mark:
                drawMark(ctx, markImage(title, ink: ink, scale: scale), x, size)
                x += arrowSize + gap
            case .spark:
                guard let s = title.spark else { continue }
                drawMark(
                    ctx,
                    GlucoseCard.sparkline(
                        s.readings, now: s.now, bands: s.bands, rate: s.rate, stale: title.strike, ink: line,
                        dot: ink, ray: s.ray, scale: scale), x, size)
                x += sparkWidth(s) + gap
            case .iob:
                guard let text = title.iob else { continue }
                drawIob(ctx, text, x: x, height: size.height, ink: bar, struck: title.iobStruck)
                x += iobWidth(text) + gap
            }
        }
        return ctx.makeImage()
    }

    private static func drawMark(_ ctx: CGContext, _ img: CGImage?, _ x: CGFloat, _ size: CGSize) {
        guard let img else { return }
        let scale = ctx.ctm.a
        let w = CGFloat(img.width) / scale, h = CGFloat(img.height) / scale
        ctx.draw(img, in: CGRect(x: x, y: (size.height - h) / 2, width: w, height: h))
    }

    /// Active insulin in the bar's own ink (never the value's range colour: it is the pump's), its digits centred on
    /// the cap height as the bar centres its text; struck through while old.
    private static func drawIob(
        _ ctx: CGContext, _ text: String, x: CGFloat, height: CGFloat, ink: CGColor, struck: Bool
    ) {
        let line = iobLine(text, ink: ink)
        let cap = CTFontGetCapHeight(iobFont)
        let y = (height - cap) / 2
        ctx.saveGState()
        ctx.textPosition = CGPoint(x: x, y: y)
        CTLineDraw(line, ctx)
        if struck {
            ctx.setFillColor(ink)
            ctx.fill(CGRect(x: x, y: y + cap / 2 - 0.5, width: iobWidth(text), height: 1))
        }
        ctx.restoreGState()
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
