// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.running`: the states they show are stored in `RunningDoor`, what a person can do is a function of
// `RunningAsks`. Its words: `Text(.running("…"))`, `String(localized: .running("…"))`, English and Spanish in Texts/Running.xcstrings.

/// Juggluco, running: what the screens see.
@Observable
final class RunningDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any RunningAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol RunningAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func running(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Running")
    }
}
