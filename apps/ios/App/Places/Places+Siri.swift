// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Siri, Shortcuts, controls, the Action button: on the screens.
enum SiriPlaces: Places {
    static func settings(_ model: AppModel) -> [SettingsRow] {
        [
            SettingsRow(
                "siri", .after(.widgets), title: .siri("Siri and Controls"),
                line: .siri("Siri, Control Center, Action button"), mark: .symbol("waveform"), colour: .tileGrey,
                inside: [.siri("Action button"), .siri("Control Center"), .siri("With the iPhone Locked")]
            ) { SiriPage() }
        ]
    }
}
