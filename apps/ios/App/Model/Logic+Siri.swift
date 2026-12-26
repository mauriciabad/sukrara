// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation
import SukraraCore

// Its part of the door, for the screens `model.doors.siri`: the states they show are stored in `SiriDoor`, what a person can do is a function of
// `SiriAsks`. Its words: `Text(.siri("…"))`, `String(localized: .siri("…"))`, English and Spanish in Texts/Siri.xcstrings.

/// Siri, Shortcuts, controls, the Action button: what the screens see.
@Observable
final class SiriDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any SiriAsks)?
    /// An entry of the log that *Undo* left alone, for it was changed since: home opens it.
    var opensEntry: Treatment?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol SiriAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func siri(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Siri")
    }
}
