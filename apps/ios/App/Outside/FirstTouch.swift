// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import UIKit

/// Says that somebody touches Sukrara, or presses a key: the one sure sign that a person is there (contracts/alerts/SPEC.md §4). It
/// looks at the whole window, so sheets too, and takes no touch away from anything. VoiceOver keeps the touches to itself, and what it
/// presses comes as one only for some controls: where it goes is told apart (`focusMoved`; `FocusMoves` says who moved it). Switch
/// Control isn't: it goes from one thing to the next by itself.
struct FirstTouch: UIViewRepresentable {
    let touched: () -> Void
    let focusMoved: () -> Void

    func makeUIView(context: Context) -> Place { Place() }
    func updateUIView(_ place: Place, context: Context) {
        place.watcher.touched = touched
        place.focusMoved = focusMoved
    }

    /// Where the window is known.
    final class Place: UIView {
        let watcher = Watcher()
        var focusMoved: () -> Void = {}

        init() {
            super.init(frame: .zero)
            NotificationCenter.default.addObserver(
                self, selector: #selector(focus), name: UIAccessibility.elementFocusedNotification, object: nil)
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { nil }

        /// iOS tells it on the main thread.
        @objc private func focus(_ news: Notification) {
            let by = news.userInfo?[UIAccessibility.assistiveTechnologyUserInfoKey] as? String
            if by == UIAccessibility.AssistiveTechnologyIdentifier.notificationVoiceOver.rawValue { focusMoved() }
        }

        override func willMove(toWindow new: UIWindow?) {
            super.willMove(toWindow: new)
            watcher.view?.removeGestureRecognizer(watcher)
            new?.addGestureRecognizer(watcher)
        }
    }

    /// Sees a touch begin, and is out of the way before anything else asks about it.
    final class Watcher: UIGestureRecognizer {
        var touched: () -> Void = {}

        init() {
            super.init(target: nil, action: nil)
            cancelsTouchesInView = false
            delaysTouchesEnded = false
        }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) { see() }
        override func pressesBegan(_ presses: Set<UIPress>, with event: UIPressesEvent) { see() }

        private func see() {
            touched()
            state = .failed
        }

        override func canPrevent(_ other: UIGestureRecognizer) -> Bool { false }
        override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }
    }
}
