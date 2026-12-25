// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

// Each goes as soon as the part it stands for is joined.

/// The Mac's, out of a file that needs AppKit.
enum TimeSensitive: Equatable {
    case on, turnedOff, unavailable
    init(setting: UNNotificationSetting, entitled: Bool, permission: NotificationPermission) { self = .unavailable }
}

/// Rings nothing.
final class SilentNotifier: AlertNotifying {
    func postPump(_ kind: PumpAlertKind, cause: PumpAlarm, sound: Bool) {}
    func clearPump(_ kind: PumpAlertKind) {}
    func post(_ firing: AlertFiring, sound: Bool, category: String, escalated: Bool) {}
    func clear(_ group: AlertGroup) {}
    func postMuted(_ side: AlertSide, until: Date, category: String) {}
    func removeMuted(_ side: AlertSide) {}
    func postTest(_ kind: AlertKind) {}
    func log(_ line: String) {}
    func monitoringStopped(_ reason: String?) {}
}

/// Reads nobody and can't be told to.
final class NoDesk: Desk {
    func start(newest: @escaping (String) async -> Date?, telling tell: @escaping (SourceNews) -> Void) {
        tell(.source(SourceFacts()))
        tell(.history(nil))
        tell(.why(WhyFacts(state: .noLogic)))
    }
    func look() {}
    func choose(_ person: Whose, _ kind: SourceKind) async -> Answer { .failure(.noLogic) }
    func lookUp(invite: String) async -> Result<InviteFacts, Refusal> { .failure(.noLogic) }
    func forgetInvite() async {}
    func join(_ invite: InviteFacts, whose: Whose, as name: String) async -> Answer { .failure(.noLogic) }
    func stopFollowing() async -> Answer { .failure(.noLogic) }
    func scanSensor() async -> Result<ScanOutcome, Refusal> { .failure(.noLogic) }
    func signInToLibreView(email: String, password: String) async -> Answer { .failure(.noLogic) }
    func log(_ entries: [Treatment]) async -> Answer? { .failure(.noLogic) }
    let accounts: any Accounts = NoAccounts()
}
