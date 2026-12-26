// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.history`: the states they show are stored in `HistoryDoor`, what a person can do is a function of
// `HistoryAsks`. Its words: `Text(.history("…"))`, `String(localized: .history("…"))`, English and Spanish in Texts/History.xcstrings.

/// History and past alerts: what the screens see.
@Observable
final class HistoryDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any HistoryAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol HistoryAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func history(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "History")
    }
}
