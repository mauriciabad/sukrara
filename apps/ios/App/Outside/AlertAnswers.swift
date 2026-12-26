// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

/// What the person did with an alert's notification, or with its muted note.
nonisolated struct AlertAnswer: Sendable {
    var action: String
    var side: AlertSide
    /// The ring that the notification was of; nil = a muted note.
    var firing: String?
    var typed: String?
}

extension PhoneCenter {
    /// The Mac's rules for each answer (`AppServices`), and whoever answers an alert has heard it: its alarm ends.
    func answered(_ a: AlertAnswer, by rules: AlertController) {
        // last: the rules first take what iOS rang meanwhile as rung
        defer {
            showAgain(besides: a.side, by: rules)
            alarmAnswered(of: a.side)
        }
        switch a.action {
        case UNNotificationDefaultActionIdentifier, UNNotificationDismissActionIdentifier:
            if let firing = a.firing { rules.dismissed(a.side, firing: firing) }
        case AlertNotificationIDs.treatmentAction: rules.perform(.treatment(a.side))
        default:
            if let action = Notifier.action(
                actionID: a.action, side: a.side.rawValue, typed: a.typed, settings: rules.settings)
            {
                rules.perform(action)
            }
        }
    }

    /// *Sensor ended* was opened or swiped away.
    func sensorEndedAnswered(_ action: String, by rules: AlertController) {
        rules.sensorEndedSeen()
    }
}
