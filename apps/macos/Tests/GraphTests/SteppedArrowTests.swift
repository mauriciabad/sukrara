// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import Testing

@testable import SukraraGraph

/// *Arrow style › Arrow in steps* (contracts/trend `bands.json` `step`; Android SteppedArrowTest): each band's angle is
/// the contract's, and the drawn mark is Sukrara's arrow at that angle whatever the rate inside the band.
@Suite struct SteppedArrowTests {
    static let doc = GraphFixtures.object("../trend/bands.json")

    @Test func eachBandsAngleIsTheContracts() {
        for a in (Self.doc["arrows"] as? [[String: Any]] ?? []) {
            guard let band = (a["band"] as? NSNumber)?.intValue else { continue }
            #expect((a["step"] as? NSNumber)?.doubleValue == TrendAngle.bandDeg(band: band), "band \(band)")
            #expect(
                TrendAngle.markDeg(rate: Double(band) * 0.7, band: band, .stepped) == TrendAngle.bandDeg(band: band))
        }
        #expect(TrendAngle.layoutInfo(band: 1, .stepped) == "stepped -45")
        #expect(TrendAngle.layoutInfo(band: 0, .stepped) == "stepped 0")
        #expect(TrendAngle.layoutInfo(band: -3, .stepped) == "stepped 90 double")
        #expect(TrendAngle.markDeg(rate: 1.1, band: 1, .turning) == TrendAngle.deg(1.1))
    }

    static func pixels(_ image: CGImage) -> [UInt8] {
        let w = image.width, h = image.height
        var px = [UInt8](repeating: 0, count: w * h * 4)
        let ctx = CGContext(
            data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        return px
    }

    static func image(_ rate: Double, _ band: Int, _ arrows: ArrowStyle, _ size: CGFloat) throws -> [UInt8] {
        pixels(
            try #require(
                GlucoseCard.trendImage(
                    rate: rate, band: band, arrows: arrows, size: size, color: CGColor(gray: 0, alpha: 1))))
    }

    @Test(arguments: [CGFloat(13), 15, 22])
    func theDrawnArrowIsTheTurningOneAtTheBandsAngle(_ size: CGFloat) throws {
        // the rate where the turning arrow sits at each band's step: 0, 1.5 (45°), 3 (90°)
        let at: [Int: Double] = [-3: -3, -2: -3, -1: -1.5, 0: 0, 1: 1.5, 2: 3, 3: 3]
        for (band, rate) in at {
            for inside in [Double(band) * 0.7, Double(band) * 0.95] {
                #expect(
                    try Self.image(inside, band, .stepped, size) == Self.image(rate, band, .turning, size),
                    "\(size) pt, band \(band) at \(inside)")
            }
        }
        // the turning arrow between the steps is not the stepped one
        #expect(try Self.image(1.1, 1, .turning, 15) != Self.image(1.1, 1, .stepped, 15))
    }
}
