// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import Testing

@testable import SukraraGraph

/// The menu bar's sparkline (#219): Sukrara Aura's rules (contracts/watchface/aura/SPEC.md §6.5) at the menu bar's
/// size: the logarithmic axis, the fixed scale, the framed / panned window, the squeeze and fade, the gaps. The rules
/// themselves are contracts/graph/mini/mini.json, the file Android's MiniGraphTest runs too.
@Suite struct SparklineTests {
    static let file = GraphFixtures.object("mini/mini.json")
    /// How near the file's numbers are.
    static let near = 0.0002

    static func rows(_ o: JSON, _ key: String) -> [[Double]] {
        (o[key] as? [[NSNumber]] ?? []).map { $0.map(\.doubleValue) }
    }

    /// `y` (in the box's shares, 0 = its top) squeezed, and the strength there.
    static func squeezed(_ y: Double) -> (y: Double, strength: Double) {
        let s = Spark.squeeze(Spark.top + CGFloat(y) * Spark.h)
        return (Double((s.y - Spark.top) / Spark.h), Double(s.alpha))
    }

    @Test func theBoxIsTheContracts() {
        let box = Self.file.child("box")
        #expect(abs(Spark.span - (box.number("span") ?? 0)) < 1e-9)
        #expect(Spark.maxAge == box.number("maxAge"))
        #expect(Spark.step == box.number("step"))
        #expect(Spark.tolerance == box.number("tolerance"))
        #expect([Double(Spark.band), Double(Spark.h)] == (box["band"] as? [NSNumber])?.map(\.doubleValue))
    }

    @Test func theAxisAndTheSqueezeAreTheContracts() {
        let axis = Self.rows(Self.file, "axis"), squeeze = Self.rows(Self.file, "squeeze")
        #expect(axis.count >= 6 && squeeze.count >= 9)
        for r in axis { #expect(abs(Double(Spark.x(r[0]) / Spark.w) - r[1]) < Self.near, "\(r[0]) min") }
        for r in squeeze {
            let s = Self.squeezed(r[0])
            #expect(abs(s.y - r[1]) < Self.near && abs(s.strength - r[2]) < Self.near, "\(r[0])")
        }
    }

    @Test(arguments: GraphFixtures.cases("mini/mini.json"))
    func contractCase(_ c: JSON) throws {
        let age = try #require(c.number("age")), every = c.number("every") ?? 5
        let values = try #require(c["values"] as? [Any])
        let r = values.enumerated().compactMap { i, v in
            (v as? NSNumber).map { GraphReading(t: now - (age + Double(i) * every) * 60, v: $0.doubleValue) }
        }
        let series = Spark.series(r, now: now)
        let mid = Spark.mid(series, low: c.number("low") ?? 70, high: c.number("high") ?? 180)
        guard c["expect"] is [String: Any] else {
            #expect(mid == nil)
            return
        }
        #expect(Double(series.count) == c.expect.number("steps"))
        let oldest = (now - (r.map(\.t).min() ?? now)) / 60
        let missed = series.filter { $0.v == nil && $0.age <= oldest }.map(\.age)
        #expect(missed == (c.expect["missed"] as? [NSNumber])?.map(\.doubleValue))
        let m = try #require(mid)
        #expect(abs(m - (c.expect.number("mid") ?? 0)) < Self.near)
        let points = Self.rows(c.expect, "points")
        #expect(!points.isEmpty)
        for p in points {
            let step = series.first { $0.age == p[0] }
            #expect(step?.v == p[1], "\(p[0]) min")
            #expect(abs(Double(Spark.x(p[0]) / Spark.w) - p[2]) < Self.near, "x at \(p[0]) min")
            let s = Self.squeezed(Double((Spark.y0(p[1], mid: m) - Spark.top) / Spark.h))
            #expect(abs(s.y - p[3]) < Self.near && abs(s.strength - p[4]) < Self.near, "y at \(p[0]) min")
        }
    }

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
