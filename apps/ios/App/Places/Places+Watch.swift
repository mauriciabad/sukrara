// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The Apple Watch's app: its page in Settings. A build without the watch app has it among what isn't here yet.
enum WatchPlaces: Places {
    static func settings(_ model: AppModel) -> [SettingsRow] {
        [
            SettingsRow(
                "appleWatch", .after(.widgets), title: .watch("Apple Watch"),
                line: .watch("What Sukrara opens on there"), mark: .symbol("applewatch"), colour: .tileTeal,
                isWritten: WatchLink.isInThisBuild, inside: [.watch("Opens On")]
            ) { AppleWatchView() }
        ]
    }
}
