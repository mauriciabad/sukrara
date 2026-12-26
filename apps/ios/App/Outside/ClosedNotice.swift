// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
@preconcurrency import UserNotifications

/// *Sukrara is closed*: swiped away in the app switcher, nothing reads the glucose any more, and most people don't know. While they
/// still have the iPhone in their hand a banner says so, without a sound; it goes once Sukrara is open or a reading comes.
///
/// iOS says goodbye only to an app that isn't asleep (`applicationWillTerminate`): swiped away soon after it was used, not hours later.
/// Then No Readings is the first to say it.
final class ClosedNotice {
    nonisolated static let id = "app.mauri.sukrara.closed"

    private let system: any SystemRings
    /// The run before this one may have left it there.
    private var mayBeThere = true

    init(system: any SystemRings) { self.system = system }

    /// The app ends in a moment.
    func closing() {
        mayBeThere = true
        let content = UNMutableNotificationContent()
        content.title = L10n.t("Sukrara is closed")
        content.body = L10n.t("No readings come, and nothing here warns you of a low, until you open it.")
        content.interruptionLevel = .active
        system.addAtTheEnd(
            UNNotificationRequest(
                identifier: Self.id, content: content,
                // only then is Sukrara gone: iOS asks an app that is there whether it may show a banner, and this one can't answer
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: 1, repeats: false)))
    }

    /// Sukrara is on the screen, or the glucose comes in again without that.
    func readsAgain() {
        guard mayBeThere else { return }
        mayBeThere = false
        system.removeWaiting([Self.id])
        system.removeDelivered([Self.id])
    }
}
