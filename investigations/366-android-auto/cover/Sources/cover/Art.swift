// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import CoreGraphics

/// Four made-up covers, 100 × 100 units, y down: a light one, a dark one, a busy one, one with a face in the middle.
enum Art: String, CaseIterable {
    case light, dark, busy, face

    private static func c(_ v: UInt32, _ a: CGFloat = 1) -> CGColor {
        CGColor(
            srgbRed: CGFloat((v >> 16) & 0xFF) / 255, green: CGFloat((v >> 8) & 0xFF) / 255,
            blue: CGFloat(v & 0xFF) / 255, alpha: a)
    }

    func draw(_ g: CGContext) {
        func fill(_ v: UInt32, _ r: CGRect, _ a: CGFloat = 1) { g.setFillColor(Self.c(v, a)); g.fill(r) }
        func oval(_ v: UInt32, _ x: CGFloat, _ y: CGFloat, _ rx: CGFloat, _ ry: CGFloat, _ a: CGFloat = 1) {
            g.setFillColor(Self.c(v, a))
            g.fillEllipse(in: CGRect(x: x - rx, y: y - ry, width: 2 * rx, height: 2 * ry))
        }
        func text(_ s: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ v: UInt32, _ font: String) {
            let f = NSFont(name: font, size: size) ?? .boldSystemFont(ofSize: size)
            let line = CTLineCreateWithAttributedString(
                NSAttributedString(
                    string: s, attributes: [.font: f, .foregroundColor: NSColor(cgColor: Self.c(v))!, .kern: size * 0.04]))
            g.saveGState()
            g.textMatrix = CGAffineTransform(scaleX: 1, y: -1)
            g.textPosition = CGPoint(x: x, y: y)
            CTLineDraw(line, g)
            g.restoreGState()
        }
        g.saveGState()
        defer { g.restoreGState() }
        g.clip(to: CGRect(x: 0, y: 0, width: 100, height: 100))
        switch self {
        case .light:
            fill(0xF6EFE2, CGRect(x: 0, y: 0, width: 100, height: 100))
            oval(0xF2684A, 62, 46, 27, 27)
            g.saveGState()
            g.clip(to: CGRect(x: 0, y: 46, width: 100, height: 54))
            oval(0x2A9D8F, 40, 46, 30, 30)
            g.restoreGState()
            oval(0xF6EFE2, 40, 46, 9, 9)
            text("PAPER MOON", 7, 14, 9, 0x23303A, "Futura-Bold")
            text("The Slow Tide", 7, 94, 6, 0x23303A, "Futura-Medium")
        case .dark:
            fill(0x0B1020, CGRect(x: 0, y: 0, width: 100, height: 100))
            oval(0xE8E4D0, 70, 27, 12, 12)
            oval(0x0B1020, 65, 24, 11, 11)
            for i in 0..<9 {
                g.setStrokeColor(Self.c(0x4A6FA5, 0.9 - CGFloat(i) * 0.08))
                g.setLineWidth(0.8)
                let y = 56 + CGFloat(i) * 5
                g.move(to: CGPoint(x: 0, y: y))
                for x in stride(from: CGFloat(0), through: 100, by: 2) {
                    g.addLine(to: CGPoint(x: x, y: y + sin(x / 9 + CGFloat(i) * 1.1) * (1.2 + CGFloat(i) * 0.25)))
                }
                g.strokePath()
            }
            text("low light", 7, 15, 9, 0xE8E4D0, "Didot-Italic")
        case .busy:
            let inks: [UInt32] = [0xFF3B6B, 0xFFD23F, 0x3BCEAC, 0x0EAD69, 0x540D6E, 0xFFFFFF, 0x1F75FE, 0xFF7B00]
            fill(0xFFD23F, CGRect(x: 0, y: 0, width: 100, height: 100))
            var seed: UInt64 = 7
            func rnd() -> CGFloat {
                seed = seed &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
                return CGFloat((seed >> 33) % 10_000) / 10_000
            }
            for row in 0..<8 {
                for col in 0..<8 {
                    let x = CGFloat(col) * 12.5, y = CGFloat(row) * 12.5
                    let a = inks[Int(rnd() * 7.99)], b = inks[Int(rnd() * 7.99)]
                    fill(a, CGRect(x: x, y: y, width: 12.6, height: 12.6))
                    switch Int(rnd() * 4) {
                    case 0: oval(b, x + 6.25, y + 6.25, 5, 5)
                    case 1:
                        g.setFillColor(Self.c(b))
                        g.addLines(between: [CGPoint(x: x, y: y), CGPoint(x: x + 12.5, y: y), CGPoint(x: x, y: y + 12.5)])
                        g.fillPath()
                    case 2: for k in 0..<3 { fill(b, CGRect(x: x, y: y + CGFloat(k) * 4.4, width: 12.6, height: 2.2)) }
                    default:
                        g.setFillColor(Self.c(b))
                        g.addArc(center: CGPoint(x: x, y: y), radius: 12.5, startAngle: 0, endAngle: .pi / 2, clockwise: false)
                        g.addLine(to: CGPoint(x: x, y: y))
                        g.fillPath()
                    }
                }
            }
            fill(0x101010, CGRect(x: 12.5, y: 12.5, width: 75, height: 12.5))
            text("MARKET DAY", 16, 22, 9.4, 0xFFFFFF, "Futura-CondensedExtraBold")
        case .face:
            fill(0xC9683C, CGRect(x: 0, y: 0, width: 100, height: 100))
            oval(0xE9A15B, 50, 46, 40, 40)
            oval(0x2B1A17, 50, 44, 25, 30)
            fill(0x2B1A17, CGRect(x: 25, y: 44, width: 50, height: 34))
            fill(0xD9A07A, CGRect(x: 43, y: 62, width: 14, height: 18))
            oval(0x31506B, 50, 104, 38, 28)
            oval(0xE8B48F, 50, 48, 17, 22)
            g.saveGState()
            g.clip(to: CGRect(x: 30, y: 24, width: 40, height: 14))
            oval(0x2B1A17, 50, 36, 20, 12)
            g.restoreGState()
            for x in [CGFloat(43), 57] {
                oval(0xFFFFFF, x, 47, 3.6, 2.1)
                oval(0x2B1A17, x, 47, 1.7, 1.9)
                fill(0x2B1A17, CGRect(x: x - 4, y: 41.6, width: 8, height: 1.3))
            }
            g.setStrokeColor(Self.c(0xB97B58))
            g.setLineWidth(1)
            g.addLines(between: [CGPoint(x: 50, y: 48), CGPoint(x: 48, y: 55), CGPoint(x: 51, y: 55.4)])
            g.strokePath()
            oval(0xB23A3A, 50, 61, 5, 1.9)
            text("NOA VEGA", 7, 13, 8, 0xFFF3E2, "Futura-Bold")
        }
    }

    /// The cover as pixels.
    func image(_ px: Int) -> CGImage {
        let g = Canvas.make(px, px)
        g.scaleBy(x: CGFloat(px) / 100, y: CGFloat(px) / 100)
        draw(g)
        return g.makeImage()!
    }

    /// How bright its bright parts are (sRGB 0…1, the 95th percentile of the brightest channel mix) in the rows
    /// `from`…`to` (units).
    func bright(from: CGFloat = 0, to: CGFloat = 100) -> CGFloat {
        let n = 50
        let g = Canvas.make(n, n)
        g.scaleBy(x: CGFloat(n) / 100, y: CGFloat(n) / 100)
        draw(g)
        let p = g.data!.assumingMemoryBound(to: UInt8.self), row = g.bytesPerRow
        var all: [CGFloat] = []
        for y in Int(from / 2)..<Swift.min(n, Int(to / 2)) {
            for x in 0..<n {
                let i = y * row + x * 4
                all.append((0.3 * CGFloat(p[i]) + 0.59 * CGFloat(p[i + 1]) + 0.11 * CGFloat(p[i + 2])) / 255)
            }
        }
        all.sort()
        return all[Int(CGFloat(all.count - 1) * 0.95)]
    }
}

enum Canvas {
    /// A y-down sRGB context of `w` × `h` px.
    static func make(_ w: Int, _ h: Int) -> CGContext {
        let g = CGContext(
            data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        g.translateBy(x: 0, y: CGFloat(h))
        g.scaleBy(x: 1, y: -1)
        return g
    }

    static func save(_ g: CGContext, _ path: String) {
        let d = CGImageDestinationCreateWithURL(URL(fileURLWithPath: path) as CFURL, "public.png" as CFString, 1, nil)!
        CGImageDestinationAddImage(d, g.makeImage()!, nil)
        precondition(CGImageDestinationFinalize(d))
    }
}
