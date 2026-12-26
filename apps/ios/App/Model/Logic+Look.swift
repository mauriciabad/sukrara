// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.look`: the states they show are stored in `LookDoor`, what a person can do is a function of
// `LookAsks`. Its words: `Text(.look("…"))`, `String(localized: .look("…"))`, English and Spanish in Texts/Look.xcstrings.

/// What the card shows: what the screens see.
@Observable
final class LookDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any LookAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol LookAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func look(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Look")
    }
}
