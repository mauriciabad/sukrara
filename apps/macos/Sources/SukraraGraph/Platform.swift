// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import CoreText

// The only file of the renderer that knows which platform it draws on: the system font and the SF Symbols come from
// AppKit on the Mac and from UIKit on iOS and watchOS. Everything else is Core Graphics and Core Text.

#if canImport(AppKit)
    import AppKit

    typealias FontWeight = NSFont.Weight

    enum PlatformInk {
        static func systemFont(_ size: CGFloat, _ weight: FontWeight, rounded: Bool) -> CTFont {
            var f = NSFont.systemFont(ofSize: size, weight: weight)
            if rounded, let desc = f.fontDescriptor.withDesign(.rounded) {
                f = NSFont(descriptor: desc, size: size) ?? f
            }
            return f as CTFont
        }

        /// The SF Symbol `name` drawn `size` tall with its top-left at (`x`, `y`) of a y-down context; its width.
        static func symbol(
            _ ctx: CGContext, _ name: String, x: CGFloat, y: CGFloat, size: CGFloat, color: CGColor
        ) -> CGFloat {
            guard
                let sym = NSImage(systemSymbolName: name, accessibilityDescription: nil)?
                    .withSymbolConfiguration(NSImage.SymbolConfiguration(pointSize: size, weight: .semibold))
            else { return 0 }
            let k = size / max(sym.size.height, 1)
            let rect = NSRect(x: x, y: y, width: sym.size.width * k, height: size)
            // tinted opaque (a translucent tint over the black symbol let it show through), faded as a whole when drawn
            let solid = NSColor(cgColor: color.copy(alpha: 1) ?? color) ?? .gray
            let tinted = NSImage(size: sym.size, flipped: false) { r in
                sym.draw(in: r)
                solid.set()
                r.fill(using: .sourceAtop)
                return true
            }
            NSGraphicsContext.saveGraphicsState()
            NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: true)
            tinted.draw(
                in: rect, from: .zero, operation: .sourceOver, fraction: color.alpha, respectFlipped: true, hints: nil)
            NSGraphicsContext.restoreGraphicsState()
            return rect.width
        }
    }
#else
    import UIKit

    typealias FontWeight = UIFont.Weight

    enum PlatformInk {
        static func systemFont(_ size: CGFloat, _ weight: FontWeight, rounded: Bool) -> CTFont {
            var f = UIFont.systemFont(ofSize: size, weight: weight)
            if rounded, let desc = f.fontDescriptor.withDesign(.rounded) { f = UIFont(descriptor: desc, size: size) }
            return f as CTFont
        }

        /// The SF Symbol `name` drawn `size` tall with its top-left at (`x`, `y`) of a y-down context; its width.
        static func symbol(
            _ ctx: CGContext, _ name: String, x: CGFloat, y: CGFloat, size: CGFloat, color: CGColor
        ) -> CGFloat {
            guard
                let sym = UIImage(
                    systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: size, weight: .semibold)
                )?
                .withTintColor(UIColor(cgColor: color.copy(alpha: 1) ?? color), renderingMode: .alwaysOriginal)
            else { return 0 }
            let rect = CGRect(x: x, y: y, width: sym.size.width * size / max(sym.size.height, 1), height: size)
            UIGraphicsPushContext(ctx)
            sym.draw(in: rect, blendMode: .normal, alpha: color.alpha)
            UIGraphicsPopContext()
            return rect.width
        }
    }
#endif
