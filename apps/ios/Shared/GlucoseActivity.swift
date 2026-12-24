// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import Foundation

/// The Live Activity (Lock Screen and Dynamic Island): what the renderer's value rule said (`GlucoseCard.face`), never a
/// value of its own.
nonisolated struct GlucoseActivity: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var value: String?
        var arrow: String?
        var unit: String
        /// The reading's time.
        var at: Date
    }
}
