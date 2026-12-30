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
    /// When Sukrara was awake, for a source that can't wake it.
    var looks = Looks()
    /// *Say When It Hasn't Looked*.
    var sayUnlooked = SayUnlooked.off

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {
            for minutes in [1300.0, 1210, 1090, 940, 700, 655, 520, 410, 330, 240, 170, 95, 30] {
                looks.looked(at: .now.addingTimeInterval(-minutes * 60))
            }
        }
    #endif
}

/// What a person can ask of it.
protocol RunningAsks: AnyObject {
    /// false = it couldn't be kept, and nothing changed.
    func say(_ say: SayUnlooked) async -> Bool
}

nonisolated extension LocalizedStringResource {
    static func running(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Running")
    }
}
