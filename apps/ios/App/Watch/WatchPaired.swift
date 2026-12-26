// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
@preconcurrency import WatchConnectivity

/// Whether an Apple Watch is paired with this iPhone, for the pages that say what one changes. Sukrara needs no app on the watch for
/// it, and nothing is sent.
///
/// iOS is asked when the first of these pages opens, never at the start, and away from the main actor: `WCSession` has held up other
/// apps there, and an alert must not wait for it.
@Observable
final class WatchPaired {
    static let shared = WatchPaired()

    /// nil = iOS hasn't said.
    private(set) var isPaired: Bool?
    @ObservationIgnored private var ear: Ear?

    private init() {
        #if DEBUG
            // for a page's picture: no simulator has a watch
            if let made = UserDefaults.standard.string(forKey: "watch") {
                isPaired = made == "paired"
                return
            }
        #endif
        guard WCSession.isSupported() else { return }
        let ear = Ear { isPaired in Task { @MainActor in WatchPaired.shared.isPaired = isPaired } }
        self.ear = ear
        Task.detached(priority: .utility) {
            WCSession.default.delegate = ear
            WCSession.default.activate()
        }
    }

    /// iOS calls it on a thread of its own.
    private nonisolated final class Ear: NSObject, WCSessionDelegate, Sendable {
        private let tell: @Sendable (Bool) -> Void

        init(_ tell: @escaping @Sendable (Bool) -> Void) { self.tell = tell }

        private func look(_ session: WCSession) {
            // at any other time `isPaired` means nothing: what was known stays
            if session.activationState == .activated { tell(session.isPaired) }
        }

        func session(
            _ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: (any Error)?
        ) { look(session) }
        func sessionWatchStateDidChange(_ session: WCSession) { look(session) }
        func sessionDidBecomeInactive(_ session: WCSession) {}
        /// Another watch was put on.
        func sessionDidDeactivate(_ session: WCSession) { session.activate() }
    }
}
