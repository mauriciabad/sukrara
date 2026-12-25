// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import SukraraCore
import Testing

/// A number that doesn't fit is the largest or the smallest that does, and no number is 0 (Windows' `NumTests`).
@Suite struct WholeNumberTests {
    @Test func whatFitsIsAsSwiftHasIt() {
        #expect([2.9, -2.9, 0, 0.5].map { Int(clamping: $0) } == [2, -2, 0, 0])
        #expect([2.5, -2.5, 0.5].map { Int64(clamping: $0.rounded()) } == [3, -3, 1])
        #expect(Int64(clamping: 9_007_199_254_740_992.0) == 9_007_199_254_740_992)
        #expect(Int64(clamping: -0x1p63) == .min)
        #expect(Int(clamping: CGFloat(12.7)) == 12)
    }

    @Test func whatDoesntFitIsTheNearestThatDoes() {
        #expect([1e300, 0x1p63, .infinity].map { Int64(clamping: $0) } == [.max, .max, .max])
        #expect([-1e300, -1e19, -.infinity].map { Int64(clamping: $0) } == [.min, .min, .min])
        #expect((Int32(clamping: 3e9), Int32(clamping: -3e9)) == (.max, .min))
        #expect((Int(clamping: Double.nan), Int32(clamping: Double.nan)) == (0, 0))
    }
}
