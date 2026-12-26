// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
@preconcurrency import UserNotifications
import WatchKit

/// The iPhone's notifications on this watch. Sukrara posts none of its own here.
///
/// With Sukrara open on the watch, watchOS asks it what to do with one that comes, and **silences it when nobody answers**: an alert must
/// come through all the same, with its taps. And what is pressed under an alert opens Sukrara here, with its answer.
final class WatchNotes: NSObject, WKApplicationDelegate, UNUserNotificationCenterDelegate {
    func applicationDidFinishLaunching() {
        // before anything can come
        UNUserNotificationCenter.current().delegate = self
    }

    // By their handlers, as on the iPhone (`PhoneAlerts`): watchOS calls them on threads of its own.

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        // the same alert with a newer value is silent, and rang already
        done(notification.request.content.interruptionLevel == .passive ? [.list] : [.banner, .sound, .list])
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler done: @escaping () -> Void
    ) {
        let note = WristNote(response.notification)
        let action = response.actionIdentifier
        nonisolated(unsafe) let done = done
        Task { @MainActor in
            WatchModel.atLaunch.pressed(action, on: note)
            done()
        }
    }
}
