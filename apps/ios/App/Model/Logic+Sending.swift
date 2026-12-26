// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.sending`: the states they show are stored in `SendingDoor`, what a person can do is a function of
// `SendingAsks`. Its words: `Text(.sending("…"))`, `String(localized: .sending("…"))`, English and Spanish in Texts/Sending.xcstrings.

/// Sending to LibreView, Nightscout and Tidepool: what the screens see.
@Observable
final class SendingDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any SendingAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol SendingAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func sending(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Sending")
    }
}
