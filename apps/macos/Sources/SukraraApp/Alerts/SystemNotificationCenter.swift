// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
@preconcurrency import UserNotifications

/// `UNUserNotificationCenter` behind `NotificationPosting`. Created only by `AppServices` (a launch whose plan allows
/// notifications), never by tests or offline runs.
final class SystemNotificationCenter: NotificationPosting {
    private let center = UNUserNotificationCenter.current()
    /// The build's Time Sensitive entitlement (`Entitlements.timeSensitive`).
    private let entitled: Bool
    /// Whether the alarms break through a Focus, as of the last `refresh`.
    private(set) var timeSensitive: TimeSensitive
    var timeSensitiveAllowed: Bool { timeSensitive == .on }

    init(entitled: Bool) {
        self.entitled = entitled
        timeSensitive = entitled ? .on : .unavailable
    }

    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) {
        center.add(request) { error in
            if let error {
                AppLog.alerts.error("notification not posted: \(error.localizedDescription, privacy: .public)")
            }
            Task { @MainActor in done(error) }
        }
    }

    func removeDelivered(ids: [String]) { center.removeDeliveredNotifications(withIdentifiers: ids) }

    /// Re-reads what the user allows (launch, app activation, panel open).
    func refresh() async -> NotificationPermission {
        let s = await center.notificationSettings()
        let permission = NotificationPermission(s)
        timeSensitive = TimeSensitive(setting: s.timeSensitiveSetting, entitled: entitled, permission: permission)
        return permission
    }
}
