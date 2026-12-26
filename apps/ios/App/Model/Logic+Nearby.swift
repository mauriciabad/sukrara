// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.nearby`: the states they show are stored in `NearbyDoor`, what a person can do is a function of
// `NearbyAsks`. Its words: `Text(.nearby("…"))`, `String(localized: .nearby("…"))`, English and Spanish in Texts/Nearby.xcstrings.

/// Nearby over Bluetooth: what the screens see.
@Observable
final class NearbyDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any NearbyAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol NearbyAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func nearby(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Nearby")
    }
}
