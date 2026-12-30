// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Apple Health: on the screens.
enum HealthPlaces: Places {
    static func settings(_ model: AppModel) -> [SettingsRow] {
        [
            SettingsRow(
                "health", .after(.apps), title: .health("Apple Health"),
                line: Words.healthLine(model.doors.health.facts, model.source.healthLock), mark: .symbol("heart.fill"),
                colour: .tileMagenta, isWritten: model.doors.health.isHere, inside: [.health("Write to Apple Health")]
            ) { HealthView() }
        ]
    }
}
