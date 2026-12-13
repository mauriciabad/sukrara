// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import Testing

@testable import SukraraGraph

/// *Arrow style › Stacked arrows* (#295, contracts/trend `bands.json` `stack`; Android StackedArrowsTest): the band's
/// count and the geometry, and that the drawn arrows stay apart and inside their box on the smallest places that draw
/// them (the menu bar's 15 pt mark, the treatment rows' 13 pt one): three arrows, three shapes.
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

    @Test func theGeometryAndThePitchAreTheContracts() throws {
        let g = try #require(Self.doc["stack"] as? [String: Any])
        func n(_ k: String) -> CGFloat { CGFloat((g[k] as? NSNumber)?.doubleValue ?? -1) }
        #expect(n("length") == GlucoseCard.stackLength)
        #expect(n("headWidth") == GlucoseCard.stackHeadWidth)
        #expect(n("headLength") == GlucoseCard.stackHeadLength)
        #expect(n("notch") == GlucoseCard.stackNotch)
        #expect(n("shaft") == GlucoseCard.stackShaft)
        #expect(n("pitch") == GlucoseCard.stackPitch)
        #expect(n("pitchMax") == GlucoseCard.stackPitchMax)
        for f in (Self.doc["stackFits"] as? [[String: Any]] ?? []) {
            let w = CGFloat((f["w"] as? NSNumber)?.doubleValue ?? 0),
                h = CGFloat((f["h"] as? NSNumber)?.doubleValue ?? 0)
            let want = (f["pitch"] as? NSNumber)?.doubleValue ?? -1
            #expect(abs(Double(GlucoseCard.stackPitch(width: w, height: h)) - want) < 1e-4, "\(w) x \(h)")
        }
        // three fit a square box: the outer heads reach its edges, no further
        #expect(abs(2 * GlucoseCard.stackPitch(width: 1, height: 1) + GlucoseCard.stackHeadWidth - 1) < 1e-6)
    }

    /// The separate shapes along x in `image`: runs of columns with ink.
    static func shapes(_ image: CGImage) -> Int {
        let w = image.width, h = image.height
        var px = [UInt8](repeating: 0, count: w * h * 4)
        let ctx = CGContext(
            data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        var runs = 0, inRun = false
        for x in 0..<w {
            let ink = (0..<h).contains { y in px[(y * w + x) * 4 + 3] > 96 }
            if ink && !inRun { runs += 1 }
            inRun = ink
        }
        return runs
    }

    @Test(arguments: [CGFloat(13), 15, 22])
    func theMarksSquareDrawsNArrowsApart(_ size: CGFloat) throws {
        for band in -3...3 {
            let image = try #require(
                GlucoseCard.trendImage(
                    rate: 2, band: band, arrows: .stacked, size: size, scale: 2,
                    color: CGColor(gray: 0, alpha: 1)))
            #expect(Self.shapes(image) == abs(band), "\(size) pt, band \(band)")
        }
    }

    @Test func theTurningStyleIsUnchanged() throws {
        let image = try #require(
            GlucoseCard.trendImage(rate: 1.5, band: 1, arrows: .turning, size: 15, color: CGColor(gray: 0, alpha: 1)))
        #expect(Self.shapes(image) == 1)
    }
}
