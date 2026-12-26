// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.sharing`: the states they show are stored in `SharingDoor`, what a person can do is a function of
// `SharingAsks`. Its words: `Text(.sharing("…"))`, `String(localized: .sharing("…"))`, English and Spanish in Texts/Sharing.xcstrings.

/// Sharing, the rest: what the screens see.
@Observable
final class SharingDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any SharingAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol SharingAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func sharing(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Sharing")
    }
}
