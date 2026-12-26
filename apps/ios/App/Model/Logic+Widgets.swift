// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.widgets`: the states they show are stored in `WidgetsDoor`, what a person can do is a function of
// `WidgetsAsks`. Its words: `Text(.widgets("…"))`, `String(localized: .widgets("…"))`, English and Spanish in Texts/Widgets.xcstrings.

/// Widgets, Lock Screen, StandBy, CarPlay: what the screens see.
@Observable
final class WidgetsDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any WidgetsAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol WidgetsAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func widgets(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Widgets")
    }
}
