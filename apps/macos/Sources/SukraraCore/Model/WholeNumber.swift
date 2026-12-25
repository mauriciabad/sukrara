// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

extension FixedWidthInteger {
    /// `x` without its decimals, as `Self(x)`, for whatever comes of a number from outside: `Self(x)` ends the app when `x`
    /// doesn't fit, and then no alarm rings until it is opened again. Here one too large is the largest there is, one too
    /// small the smallest, and no number is 0, as Kotlin's `roundToLong` and Windows' `Num` have it. Only for what is counted
    /// or written: what a source says that can't be true is refused where it is read (`AnswerNumber`).
    public init(clamping x: some BinaryFloatingPoint) {
        self = x.isNaN ? 0 : Self(exactly: x.rounded(.towardZero)) ?? (x < 0 ? .min : .max)
    }
}
