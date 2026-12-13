// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import Testing

@testable import SukraraApp

/// The *Arrow style* previews' sweep (#295): one continuous rate, its band the card's. Android's ArrowSweepTest.
@Suite struct ArrowSweepTests {
    let n = ArrowSweep.readings
    var phases: [Double] { (0..<n).map { Double($0) / Double(n) } }

    @Test func rateSweepsContinuouslyBothWays() {
        #expect(abs(ArrowSweep.rate(0)) < 1e-9)
        #expect(abs(ArrowSweep.rate(0.25) - ArrowSweep.peak) < 1e-9)
        #expect(abs(ArrowSweep.rate(0.75) + ArrowSweep.peak) < 1e-9)
        #expect(abs(ArrowSweep.rate(1.1) - ArrowSweep.rate(0.1)) < 1e-9)
        // never jumps: at 60 frames a second it moves less than 0.05 mg/dL/min a frame
        let frame = 1 / (ArrowSweep.period * 60)
        #expect(
            (0..<600).allSatisfy { k in
                abs(ArrowSweep.rate(Double(k + 1) * frame) - ArrowSweep.rate(Double(k) * frame)) < 0.05
            })
        // the phase comes from the clock: every preview in step
        let d = Date(timeIntervalSinceReferenceDate: 1_000_002)
        #expect(abs(ArrowSweep.phase(d) - 0.25) < 1e-9)
    }

    @Test func everyBandOnceEachWayOneStepAtATime() {
        var runs: [Int] = []
        for b in phases.map(ArrowSweep.band) where runs.last != b { runs.append(b) }
        #expect(runs == [0, 1, 2, 3, 2, 1, 0, -1, -2, -3, -2, -1, 0])
    }

    @Test func bandChangesWhereTheCardsWould() throws {
        let bands = phases.map(ArrowSweep.band)
        let rates = phases.map(ArrowSweep.rate)
        // ↗ only 0.2 past 1, ↑ only 0.2 past 2; ⇈ once at least 3 for 2 min (5 readings 24 s apart)
        for (band, edge) in [(1, 1.2), (2, 2.2), (-1, -1.2), (-2, -2.2)] {
            let i = try #require(bands.firstIndex(of: band))
            #expect(abs(rates[i]) >= abs(edge) && abs(rates[i - 1]) < abs(edge), "band \(band)")
        }
        for band in [3, -3] {
            let i = try #require(bands.firstIndex(of: band))
            #expect((i - 5...i).allSatisfy { abs(rates[$0]) >= TrendRate.fullScale })
            #expect(abs(rates[i - 6]) < TrendRate.fullScale)
        }
        // on the way back each band is left only 0.2 past its edge: 3 below 2.8, 2 below 1.8, 1 below 0.8
        for (band, edge) in [(3, 2.8), (2, 1.8), (1, 0.8)] {
            let last = try #require((n / 4..<n / 2).last { bands[$0] == band })
            #expect(rates[last] >= edge - 1e-9 && rates[last + 1] < edge, "band \(band)")
        }
    }

    @Test func everyBandStaysLongEnoughToRead() throws {
        let bands = phases.map(ArrowSweep.band)
        let start = try #require(bands.firstIndex { $0 != 0 })
        let loop = Array(bands[start...] + bands[..<start])
        let edges = [0] + (1..<n).filter { loop[$0] != loop[$0 - 1] } + [n]
        let shortest = zip(edges, edges.dropFirst()).map { $1 - $0 }.min() ?? 0
        #expect(Double(shortest) * ArrowSweep.period / Double(n) >= 0.35)
    }
}
