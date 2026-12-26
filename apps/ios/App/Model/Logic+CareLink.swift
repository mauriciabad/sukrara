// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.careLink`: the states they show are stored in `CareLinkDoor`, what a person can do is a function of
// `CareLinkAsks`. Its words: `Text(.careLink("…"))`, `String(localized: .careLink("…"))`, English and Spanish in Texts/CareLink.xcstrings.

/// CareLink, Medtrum, whose and which pump: what the screens see.
@Observable
final class CareLinkDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any CareLinkAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol CareLinkAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func careLink(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "CareLink")
    }
}
