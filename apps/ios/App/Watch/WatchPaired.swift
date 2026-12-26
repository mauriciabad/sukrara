// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Observation

/// How the Apple Watch of this iPhone stands, as iOS says it.
nonisolated struct WatchState: Equatable, Sendable {
    var isPaired = false
    /// Sukrara's app is on it.
    var hasSukrara = false
    /// When it last got something from here for sure; nil = never. What goes to the open app isn't confirmed, but what it asked for and
    /// what waited for it is.
    var got: Date?
}

/// Whether an Apple Watch is paired with this iPhone, for the pages that say what one changes. Sukrara needs no app on the watch for
/// it, and nothing is sent.
///
/// `WatchLine` asks iOS: `WCSession` has one delegate, and it is that one. A build without the watch app asks when the first of
/// these pages opens, never at the start, and away from the main actor.
@Observable
final class WatchPaired {
    static let shared = WatchPaired()

    /// nil = iOS hasn't said.
    private(set) var state: WatchState?
    var isPaired: Bool? { state?.isPaired }

    private init() {
        #if DEBUG
            // for a page's picture, for no simulator has a watch: `-watch paired`, `new` (nothing came yet), `without` (Sukrara), `none`
            if let made = UserDefaults.standard.string(forKey: "watch") {
                state = WatchState(
                    isPaired: made != "none", hasSukrara: made == "paired" || made == "new",
                    got: made == "paired" ? .now.addingTimeInterval(-40) : nil)
                return
            }
        #endif
        Task {
            await WatchLine.shared.tellState { state in
                Task { @MainActor in WatchPaired.shared.state = state }
            }
        }
    }
}
