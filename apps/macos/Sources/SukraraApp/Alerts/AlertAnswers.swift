// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import UserNotifications

/// What the person does on one of Sukrara's notifications: a button, a length typed, a click or a dismissal.
struct AlertAnswers {
    let alerts: () -> AlertController?
    /// A click on a notification's body.
    var openPanel: () -> Void = {}
    /// A follower's *No data* alarm's *Update* (docs/48).
    var updateSukrara: () -> Void = {}
    /// The unexplained-high checklist's *Set Changed* and *Turn Off* (SPEC §9).
    var logSetChange: () -> Void = {}
    var highCheckOff: () -> Void = {}
    /// *Follow* on the note that the person asked allows this Mac (#392).
    var follow: () -> Void = {}

    /// `actionID` on the notification of `side` (an alert's side, or which other notification it is), `typed` in its text
    /// field; `firing`: the alert it showed.
    func take(_ actionID: String, side: String?, typed: String?, firing: String?) {
        let clicked = actionID == UNNotificationDefaultActionIdentifier
        let dismissed = actionID == UNNotificationDismissActionIdentifier
        // the unexplained-high checklist (SPEC §9): dismissed or clicked = away for the rest of the high
        if side == Notifier.highCheckSide {
            switch actionID {
            case AlertNotificationIDs.highCheckChangedAction: logSetChange()
            case AlertNotificationIDs.highCheckOffAction: highCheckOff()
            default:
                alerts()?.highCheckSeen()
                if clicked { openPanel() }
            }
            return
        }
        // *Sensor ended* (SPEC §10): dismissed or clicked = seen; a click opens the panel
        if side == Notifier.sensorEndedSide {
            alerts()?.sensorEndedSeen()
            if clicked { openPanel() }
            return
        }
        // a pump alarm (SPEC §8): dismissed or clicked = seen until its next ring; a click opens the panel
        if let pump = side.flatMap(PumpAlertKind.init(rawValue:)) {
            if dismissed || clicked { alerts()?.pumpSeen(pump) }
            if clicked { openPanel() }
            return
        }
        // #195: an alert clicked or dismissed is seen: it stays away until its next ring
        if let firing, let side = side.flatMap(AlertSide.init(rawValue:)), clicked || dismissed {
            alerts()?.dismissed(side, firing: firing)
        }
        if dismissed { return }
        if clicked { return openPanel() }
        if actionID == AlertNotificationIDs.updateAction { return updateSukrara() }
        if actionID == AlertNotificationIDs.followAction { return follow() }
        if actionID == AlertNotificationIDs.notNowAction { return }
        guard let alerts = alerts() else { return }
        if let treated = Notifier.treatment(actionID: actionID, side: side) {
            alerts.perform(.treatment(treated))
            return
        }
        guard let action = Notifier.action(actionID: actionID, side: side, typed: typed, settings: alerts.settings)
        else { return }
        alerts.perform(action)
    }
}
