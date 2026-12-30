// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A value as the sensor said it, by the minute of its life that it measured it in: what goes to LibreView is this, and never a
/// reading as Sukrara shows it.
public struct MinuteValue: Equatable, Sendable {
    public var minute: Int
    /// Over 400 too: the sensor's own number.
    public var mgdl: Int
    public var at: Date
    /// mg/dL a minute.
    public var rate: Double?

    public init(minute: Int, mgdl: Int, at: Date, rate: Double? = nil) {
        (self.minute, self.mgdl, self.at, self.rate) = (minute, mgdl, at, rate)
    }
}
