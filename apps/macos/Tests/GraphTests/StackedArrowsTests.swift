// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import Testing

@testable import SukraraGraph

/// *Arrow style › Number of arrows* (#295, #315, contracts/trend `bands.json` `stack`; Android StackedArrowsTest): the
/// band's count and the geometry, that a count stays countable on the smallest places that draw it (the menu bar's 15 pt
/// mark, the treatment rows' 13 pt one): three arrows, three shafts; and that their heads join in one shape.
@Suite struct StackedArrowsTests {
    static let doc = GraphFixtures.object("../trend/bands.json")

    @Test func eachBandsStackedArrowsAreTheContracts() {
        for a in (Self.doc["arrows"] as? [[String: Any]] ?? []) {
            guard let band = (a["band"] as? NSNumber)?.intValue else { continue }
            #expect((a["stack"] as? NSNumber)?.intValue == TrendAngle.stack(band: band), "band \(band)")
        }
        #expect(TrendAngle.layoutInfo(band: 0, .stacked) == "stacked 0")
        #expect(TrendAngle.layoutInfo(band: -3, .stacked) == "stacked 3 down")
        #expect(TrendAngle.layoutInfo(band: 3, .turning) == "arrow double")
    }

    @Test func theGeometryIsTheContracts() throws {
        let g = try #require(Self.doc["stack"] as? [String: Any])
        func n(_ k: String) -> CGFloat { CGFloat((g[k] as? NSNumber)?.doubleValue ?? -1) }
        #expect(n("length") == ArrowStack.length)
        #expect(n("headWidth") == ArrowStack.headWidth)
        #expect(n("headLength") == ArrowStack.headLength)
        #expect(n("notch") == ArrowStack.notch)
        #expect(n("shaft") == ArrowStack.shaft)
        #expect(n("pitch") == ArrowStack.pitch)
        #expect(n("narrowLength") == ArrowStack.narrowLength)
        #expect(n("narrowShaft") == ArrowStack.narrowShaft)
        let fits = try #require(Self.doc["stackFits"] as? [[String: Any]])
        for f in fits {
            func v(_ k: String) -> CGFloat { CGFloat((f[k] as? NSNumber)?.doubleValue ?? -1) }
            let p = ArrowStack.plan(v("n"), size: v("size"), room: v("room"))
            for (k, got) in [
                ("head", p.head), ("pitch", p.pitch), ("headLength", p.headLength), ("shaft", p.shaft),
                ("width", p.width),
            ] { #expect(abs(got - v(k)) < 1e-4, "\(f): \(k) \(got)") }
        }
    }

    /// The separate shapes along x in `image` between the rows `rows` (shares of its height from the top): runs of
    /// columns with ink.
    static func shapes(_ image: CGImage, _ rows: ClosedRange<Double> = 0...1) -> Int {
        let w = image.width, h = image.height
        var px = [UInt8](repeating: 0, count: w * h * 4)
        let ctx = CGContext(
            data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        var runs = 0, inRun = false
        for x in 0..<w {
            let ink = (Int(Double(h) * rows.lowerBound)..<Int(Double(h) * rows.upperBound)).contains { y in
                px[(y * w + x) * 4 + 3] > 96
            }
            if ink && !inRun { runs += 1 }
            inRun = ink
        }
        return runs
    }

    @Test(arguments: [CGFloat(13), 15, 22])
    func theMarksSquareDrawsNArrowsTogether(_ size: CGFloat) throws {
        for band in -3...3 {
            let image = try #require(
                GlucoseCard.trendImage(
                    rate: 2, band: band, arrows: .stacked, size: size, scale: 2,
                    color: CGColor(gray: 0, alpha: 1)))
            // the shafts, away from the tips: as many as arrows; the whole: one shape, the tips touching
            let shafts = band > 0 ? 0.6...0.9 : 0.1...0.4
            #expect(Self.shapes(image, shafts) == abs(band), "\(size) pt, band \(band)")
            #expect(Self.shapes(image) == min(1, abs(band)), "\(size) pt, band \(band)")
        }
    }

    @Test func theTurningStyleIsUnchanged() throws {
        let image = try #require(
            GlucoseCard.trendImage(rate: 1.5, band: 1, arrows: .turning, size: 15, color: CGColor(gray: 0, alpha: 1)))
        #expect(Self.shapes(image) == 1)
    }
}
