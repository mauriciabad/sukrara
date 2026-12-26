// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
@preconcurrency import UserNotifications

/// *Sukrara hasn't looked for 2 hours*: for an account, a site or another phone, where nothing can ring while iOS doesn't let
/// Sukrara look. Off until the person turns it on. It has no sound and doesn't light the screen: it isn't an alert, and nobody knows
/// how the glucose is. iOS has it before Sukrara sleeps, and every look puts it off.
final class LookNotice {
    nonisolated static let id = "app.mauri.sukrara.unlooked"

    private let system: any SystemRings
    /// The run before this one may have left it there.
    private var mayBeThere = true

    init(system: any SystemRings) { self.system = system }

    /// Sukrara looks now. `after`: hours; nil = it isn't wanted, or the source wakes Sukrara by itself. `name`: of the person who is
    /// followed.
    func looks(sayAfter after: Int?, newest: Date?, name: String?) async {
        guard let after else {
            guard mayBeThere else { return }
            mayBeThere = false
            system.removeWaiting([Self.id])
            system.removeDelivered([Self.id])
            return
        }
        mayBeThere = true
        system.removeDelivered([Self.id])
        let content = UNMutableNotificationContent()
        content.title = String(
            localized: "Sukrara hasn't looked for \(Durations.text(after * 60))", table: "Running")
        content.body = Self.body(newest, name)
        content.interruptionLevel = .passive
        _ = await system.add(
            UNNotificationRequest(
                identifier: Self.id, content: content,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: TimeInterval(after) * 3600, repeats: false)))
    }

    private static func body(_ newest: Date?, _ name: String?) -> String {
        let open = String(localized: "Until you open it no alert rings here.", table: "Running")
        guard let newest else { return open }
        let at = Clock.time(newest)
        let last =
            name.map { String(localized: "\($0)'s last glucose is from \(at).", table: "Running") }
            ?? String(localized: "The last glucose is from \(at).", table: "Running")
        return last + " " + open
    }
}
