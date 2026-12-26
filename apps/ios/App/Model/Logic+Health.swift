// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.health`: the states they show are stored in `HealthDoor`, what a person can do is a function of
// `HealthAsks`. Its words: `Text(.health("…"))`, `String(localized: .health("…"))`, English and Spanish in Texts/Health.xcstrings.

/// Apple Health: what the screens see.
@Observable
final class HealthDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any HealthAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol HealthAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func health(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Health")
    }
}
