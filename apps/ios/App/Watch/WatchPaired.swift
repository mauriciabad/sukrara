// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

/// Whether an Apple Watch is paired with this iPhone, for the pages that say what one changes. Sukrara needs no app on the watch for
/// it, and nothing is sent.
///
/// `WatchLine` asks iOS: `WCSession` has one delegate, and it is that one. A build without the watch app asks when the first of
/// these pages opens, never at the start, and away from the main actor.
@Observable
final class WatchPaired {
    static let shared = WatchPaired()

    /// nil = iOS hasn't said.
    private(set) var isPaired: Bool?

    private init() {
        #if DEBUG
            // for a page's picture: no simulator has a watch
            if let made = UserDefaults.standard.string(forKey: "watch") {
                isPaired = made == "paired"
                return
            }
        #endif
        Task {
            await WatchLine.shared.tellPaired { isPaired in
                Task { @MainActor in WatchPaired.shared.isPaired = isPaired }
            }
        }
    }
}
