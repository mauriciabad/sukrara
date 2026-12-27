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
    /// The Mac's rules for each answer (`AppServices`), and whoever answers an alert has heard it: its alarm ends. One that hasn't sounded
    /// yet was heard only by whoever answered its own notification.
    func answered(_ a: AlertAnswer, by rules: AlertController) {
        let group = a.side.mainKind.group
        let place = AlertNotificationIDs.notificationID(group)
        switch a.action {
        case UNNotificationDismissActionIdentifier:
            if let firing = a.firing { rules.dismissed(a.side, firing: firing) }
            showAgain(besides: a.side, by: rules)
            return alarmAnswered(of: a.side)
        case AlertNotificationIDs.unmuteAction, AlertNotificationIDs.remindAsUsualAction:
            // with these the rules may ring in this very turn: what was heard ends before it, for after it the new one would end too
            rules.tick()
            showAgain(besides: a.side, by: rules)
            endRung(place, of: a.side)
            alarmAnswered(of: a.side, onlyIfHeard: true)
            return perform(a, by: rules)
        case UNNotificationDefaultActionIdentifier:
            // a muted note says nothing to them, but they first take what iOS rang meanwhile as rung here too
            if let firing = a.firing { rules.dismissed(a.side, firing: firing) } else { rules.tick() }
        case AlertNotificationIDs.treatmentAction: rules.perform(.treatment(a.side))
        default: perform(a, by: rules)
        }
        showAgain(besides: a.side, by: rules)
        // another ring may have come while its notification was under a finger
        let isItsOwn = a.firing != nil && rules.onScreen(group)?.id == a.firing
        endRung(place, of: a.side)
        alarmAnswered(of: a.side, onlyIfHeard: !isItsOwn)
    }

    private func perform(_ a: AlertAnswer, by rules: AlertController) {
        let action = Notifier.action(
            actionID: a.action, side: a.side.rawValue, typed: a.typed, settings: rules.settings)
        if let action { rules.perform(action) }
    }

    /// *Sensor ended* was opened or swiped away. Opened, its alarm ends (No Data's, which it rings like).
    func sensorEndedAnswered(_ action: String, by rules: AlertController) {
        rules.sensorEndedSeen()
        guard action == UNNotificationDefaultActionIdentifier else { return }
        endRung(AlertNotificationIDs.sensorEndedID)
        alarmAnswered(AlertNotificationIDs.sensorEndedID)
    }
}
