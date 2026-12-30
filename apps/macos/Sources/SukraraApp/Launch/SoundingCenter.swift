// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import UserNotifications

/// Notification Center, which also says when something of Sukrara's is given to it with a sound: an alert of this Mac's own rules or the
/// wearer's, one that rings again, the pump's, *Sensor ended*, a test. A microphone that is open closes then. It is said after the
/// notification is on its way: nothing stands in front of an alert.
final class SoundingCenter: NotificationPosting {
    private let center: any NotificationPosting
    private let sounded: () -> Void

    init(_ center: any NotificationPosting, sounded: @escaping () -> Void) {
        self.center = center
        self.sounded = sounded
    }

    var timeSensitiveAllowed: Bool { center.timeSensitiveAllowed }

    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) {
        center.add(request, done: done)
        if request.content.sound != nil { sounded() }
    }

    func removeDelivered(ids: [String]) { center.removeDelivered(ids: ids) }
    func plan(_ notes: [PlannedNote]) { center.plan(notes) }
}
