// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.pens`: the states they show are stored in `PensDoor`, what a person can do is a function of
// `PensAsks`. Its words: `Text(.pens("…"))`, `String(localized: .pens("…"))`, English and Spanish in Texts/Pens.xcstrings.

/// Insulin pens by NFC: what the screens see.
@Observable
final class PensDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any PensAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol PensAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func pens(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Pens")
    }
}
