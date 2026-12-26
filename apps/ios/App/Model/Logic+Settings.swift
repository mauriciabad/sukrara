// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

// Its part of the door, for the screens `model.doors.settings`: the states they show are stored in `SettingsDoor`, what a person can do is a function of
// `SettingsAsks`. Its words: `Text(.settings("…"))`, `String(localized: .settings("…"))`, English and Spanish in Texts/Settings.xcstrings.

/// Settings, first start, help: what the screens see.
@Observable
final class SettingsDoor {
    /// nil = nobody is there to ask: a made-up scene.
    @ObservationIgnored weak var hub: (any SettingsAsks)?

    #if DEBUG
        /// The states of a made-up scene (`-scene low`).
        func show(_ scene: DebugScene) {}
    #endif
}

/// What a person can ask of it.
protocol SettingsAsks: AnyObject {}

nonisolated extension LocalizedStringResource {
    static func settings(_ text: String.LocalizationValue) -> LocalizedStringResource {
        LocalizedStringResource(text, table: "Settings")
    }
}
