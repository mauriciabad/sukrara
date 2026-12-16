// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SwiftUI

/// The things SF Symbols has no picture of, as line icons of its weight (Android's `ds_ic_dia_pump`, `ds_ic_dia_set` and
/// `ds_ic_label`, on their grid of 960): template images, so they take the toolbar's and the rows' colour.
enum PaneIcon {
    /// An insulin pump with its tube.
    case pump
    /// An infusion set: the pad, its connector and the tube.
    case set
    /// A label: names.
    case label

    /// What of the grid its lines' middles fill.
    private var bounds: CGRect {
        switch self {
        case .pump: CGRect(x: 160, y: 160, width: 640, height: 640)
        case .set: CGRect(x: 93, y: 190, width: 762, height: 608)
        case .label: CGRect(x: 178, y: 238, width: 644, height: 484)
        }
    }

    /// A settings pane's button: the toolbar draws a picture as large as it fits, so the icon stands in a box of that size,
    /// as tall as the symbols beside it.
    var toolbar: NSImage { image(CGSize(width: 29, height: 29), scale: 0.0285) }

    /// Alone, in a row.
    var row: NSImage { image(CGSize(width: 24, height: 20), scale: 0.0255) }

    /// The icon in the middle of `size` points, `scale` points per grid unit, its lines as thick as SF Symbols' regular ones.
    private func image(_ size: CGSize, scale k: CGFloat) -> NSImage {
        let box = bounds
        let image = NSImage(size: size, flipped: true) { _ in
            guard let ctx = NSGraphicsContext.current?.cgContext else { return false }
            ctx.translateBy(x: size.width / 2, y: size.height / 2)
            ctx.scaleBy(x: k, y: k)
            ctx.translateBy(x: -box.midX, y: -box.midY)
            ctx.setLineWidth(1.45 / k)
            ctx.setLineCap(.round)
            ctx.setLineJoin(.round)
            draw(ctx, line: 1.45 / k)
            return true
        }
        image.isTemplate = true
        return image
    }

    private func draw(_ ctx: CGContext, line: CGFloat) {
        switch self {
        case .pump:
            ctx.addPath(Self.round(CGRect(x: 160, y: 320, width: 560, height: 480), 90))
            ctx.move(to: CGPoint(x: 600, y: 320))
            ctx.addLine(to: CGPoint(x: 600, y: 240))
            ctx.addArc(
                center: CGPoint(x: 680, y: 240), radius: 80, startAngle: .pi, endAngle: 1.5 * .pi, clockwise: false)
            ctx.addLine(to: CGPoint(x: 800, y: 160))
            ctx.strokePath()
            ctx.addPath(Self.round(CGRect(x: 280, y: 440, width: 240, height: 150), 24))
            ctx.addEllipse(in: CGRect(x: 580, y: 620, width: 76, height: 76))
            ctx.fillPath()
        case .set:
            let middle = CGPoint(x: 328, y: 563)
            ctx.strokeEllipse(in: CGRect(x: middle.x - 235, y: middle.y - 235, width: 470, height: 470))
            let tube = CGMutablePath()
            tube.move(to: middle)
            tube.addCurve(
                to: CGPoint(x: 855, y: 190), control1: CGPoint(x: 800, y: 563), control2: CGPoint(x: 855, y: 440))
            // the pad's line stops at both sides of the tube
            ctx.saveGState()
            ctx.setBlendMode(.clear)
            ctx.setLineWidth(3 * line)
            ctx.setLineCap(.butt)
            ctx.addPath(tube)
            ctx.strokePath()
            ctx.restoreGState()
            ctx.addPath(tube)
            ctx.strokePath()
            ctx.addPath(Self.round(CGRect(x: middle.x - 80, y: middle.y - 80, width: 160, height: 160), 44))
            ctx.fillPath()
        case .label:
            ctx.addLines(between: [
                CGPoint(x: 178, y: 238), CGPoint(x: 604, y: 238), CGPoint(x: 822, y: 480), CGPoint(x: 604, y: 722),
                CGPoint(x: 178, y: 722),
            ])
            ctx.closePath()
            ctx.strokePath()
        }
    }

    private static func round(_ r: CGRect, _ radius: CGFloat) -> CGPath {
        CGPath(roundedRect: r, cornerWidth: radius, cornerHeight: radius, transform: nil)
    }
}

/// One of them before a row's words, in the place of a row's picture.
struct PaneIconPicture: View {
    let icon: PaneIcon

    var body: some View {
        Image(nsImage: icon.row)
            .foregroundStyle(.secondary)
            .frame(width: RowPicture.side, height: RowPicture.side)
            .accessibilityHidden(true)
    }
}
