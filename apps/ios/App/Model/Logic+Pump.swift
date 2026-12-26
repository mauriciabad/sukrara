// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.pump`: the states they show are stored in `PumpDoor`, what a person can do is a function of
// `PumpAsks`. Its words: `Text(.pump("…"))`, `String(localized: .pump("…"))`, English and Spanish in Texts/Pump.xcstrings.

/// The pump's pages and alerts: what the screens see.
@Observable
final class PumpDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any PumpAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol PumpAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func pump(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Pump")
    }
}
