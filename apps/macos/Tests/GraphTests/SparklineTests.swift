// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import Testing

@testable import SukraraGraph

/// The menu bar's sparkline (#219): Sukrara Aura's rules (contracts/watchface/aura/SPEC.md §6.5) at the menu bar's
/// size: the logarithmic axis, the fixed scale, the framed / panned window, the squeeze and fade, the gaps.
@Suite struct SparklineTests {
    let now = 1_800_000_000.0

    func readings(_ values: [Double?], ageOfNewest: Double = 1) -> [GraphReading] {
        values.enumerated().compactMap { i, v in
            v.map { GraphReading(t: now - (ageOfNewest + 5 * Double(i)) * 60, v: $0) }
        }
    }

    @Test func theAxisIsLogarithmicAndEndsAtNow() {
        #expect(abs(Spark.x(0) - Spark.w) < 1e-9)
        #expect(abs(Spark.x(180)) < 1e-9)
        // the last hour takes about two thirds of the box, the newest 10 min about a quarter
        #expect(abs((Spark.w - Spark.x(60)) / Spark.w - log(7) / log(19)) < 1e-9)
        #expect(abs((Spark.w - Spark.x(10)) / Spark.w - log(2) / log(19)) < 1e-9)
    }

    @Test func aMissedReadingIsAGapAndTheSeriesStopsAt3Hours() {
        let s = Spark.series(readings([120, nil, 118, 117]), now: now)
        #expect(s.count == 36)  // ages 1, 6, … 176
        #expect(s[0].v == 120 && s[1].v == nil && s[2].v == 118)
        #expect(s.last!.age <= Spark.maxAge)
    }

    @Test func theWindowFramesTheRangeWhenTheHourFits() {
        let s = Spark.series(readings(Array(repeating: 110, count: 13)), now: now)
        #expect(Spark.mid(s, low: 70, high: 180) == 125)
    }

    @Test func theWindowPansOnTheHourAndKeepsTheNewestInside() {
        // a rise to 300: the hour 240…300 doesn't fit with 70–180 in a 140 mg/dL window
        let s = Spark.series(readings(stride(from: 300.0, to: 235, by: -5).map { $0 }), now: now)
        let mid = try! #require(Spark.mid(s, low: 70, high: 180))
        #expect(abs(mid - 270) < 1e-9)
        let y = Spark.y0(300, mid: mid)
        #expect(y >= Spark.top && y <= Spark.top + Spark.h)
    }

    /// A slope means the same speed whatever the values: the scale never changes.
    @Test func theScaleIsFixed() {
        #expect(abs(Spark.y0(100, mid: 125) - Spark.y0(110, mid: 125) - 10 * Spark.perMgdl) < 1e-9)
        #expect(abs(Spark.span - 140) < 1e-9)
    }

    @Test func overflowFadesInsteadOfBeingCut() {
        let inside = Spark.squeeze(Spark.top + 3)
        #expect(inside.y == Spark.top + 3 && inside.alpha == 1)
        let far = Spark.squeeze(Spark.top - 100)
        #expect(far.y >= Spark.top - Spark.band && far.y < Spark.top)
        #expect(abs(far.alpha - 0.15) < 0.01)
        let below = Spark.squeeze(Spark.top + Spark.h + 100)
        #expect(below.y <= Spark.top + Spark.h + Spark.band)
        // halfway into the band: 0.45
        let half = Spark.top - Spark.band * 0.5
        let y0 = Spark.top + Spark.band * log(1 - 0.5)  // y0 whose squeeze lands halfway
        #expect(abs(Spark.squeeze(y0).y - half) < 1e-9)
        #expect(abs(Spark.squeeze(y0).alpha - 0.45) < 1e-9)
    }

    @Test func drawsOnlyWithAReadingInTheLast3Hours() {
        let ink = CGColor(srgbRed: 0, green: 0, blue: 0, alpha: 1)
        let fresh = GlucoseCard.sparkline(
            readings([120, 118, nil, 115]), now: now, bands: Bands(), rate: 0.5, stale: false, ink: ink, dot: ink)
        #expect(fresh?.width == Int(GlucoseCard.sparkSize.width * 2))
        let old = GlucoseCard.sparkline(
            readings([120], ageOfNewest: 200), now: now, bands: Bands(), rate: nil, stale: true, ink: ink, dot: ink)
        #expect(old == nil)
    }
}
