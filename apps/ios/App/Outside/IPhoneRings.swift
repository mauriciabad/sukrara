// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import AlarmKit
import AppIntents
import SwiftUI
@preconcurrency import UserNotifications

/// The real iPhone behind `PhoneCenter`.
final class IPhoneRings: SystemRings {
    private let center = UNUserNotificationCenter.current()
    private(set) var timeSensitiveAllowed = true

    /// Reads again what the person allows, for the next ring.
    func refresh() async {
        let center = center
        guard let setting = await atMost(3, { await center.notificationSettings().timeSensitiveSetting }) else {
            return
        }
        timeSensitiveAllowed = setting == .enabled
    }

    func add(_ request: UNNotificationRequest) async -> (any Error)? {
        let center = center
        let answer: Result<Void, any Error>? = await atMost(Self.patience) {
            do { return .success(try await center.add(request)) } catch { return .failure(error) }
        }
        switch answer {
        case .success: return nil
        case .failure(let error):
            AppLog.alerts.error("notification not taken: \(error.localizedDescription, privacy: .public)")
            return error
        case nil:
            AppLog.alerts.error("notification: no answer from iOS")
            return NoAnswer()
        }
    }

    /// How long iOS may take to answer before the next thing is asked.
    private static let patience = 4.0
    private struct NoAnswer: Error {}

    func waiting() async -> [UNNotificationRequest] {
        let center = center
        return await atMost(Self.patience) { await center.pendingNotificationRequests() } ?? []
    }
    func removeWaiting(_ ids: [String]) { center.removePendingNotificationRequests(withIdentifiers: ids) }
    func removeDelivered(_ ids: [String]) { center.removeDeliveredNotifications(withIdentifiers: ids) }

    var alarmsAllowed: Bool { AlarmManager.shared.authorizationState == .authorized }

    func alarms() -> [UUID: Bool]? {
        guard let alarms = try? AlarmManager.shared.alarms else { return nil }
        return Dictionary(
            alarms.filter { $0.id != PhoneAlerts.tryID }.map { ($0.id, $0.state == .alerting) }
        ) { $1 }
    }

    func setAlarm(_ alarm: AlarmToSet) async throws {
        let alert = AlarmPresentation.Alert(
            title: LocalizedStringResource(stringLiteral: alarm.title),
            secondaryButton: AlarmButton(text: "Open", textColor: .white, systemImageName: "arrow.up.forward"),
            secondaryButtonBehavior: .custom)
        let attributes = AlarmAttributes<GlucoseAlarm>(
            presentation: AlarmPresentation(alert: alert), metadata: GlucoseAlarm(),
            // iOS draws it, and doesn't know the app's own accent colour: *Prominent*, by its numbers
            tintColor: Color(red: 0, green: 0x70 / 255, blue: 0x8A / 255))
        // made here and only handed over
        nonisolated(unsafe) let configuration = AlarmManager.AlarmConfiguration<GlucoseAlarm>.alarm(
            schedule: .fixed(alarm.at), attributes: attributes, stopIntent: StopAlarm(id: alarm.id),
            secondaryIntent: OpenFromAlarm(id: alarm.id), sound: alarm.sound.map { .named($0) } ?? .default)
        let id = alarm.id
        let failure: (any Error)?? = await atMost(Self.patience) {
            do {
                _ = try await AlarmManager.shared.schedule(id: id, configuration: configuration)
                return nil
            } catch { return error }
        }
        if let error = failure ?? NoAnswer() {
            AppLog.alerts.error("alarm not taken: \(String(describing: error), privacy: .public)")
            throw error
        }
    }

    func endAlarm(_ id: UUID) {
        // `stop` ends one that rings, `cancel` one to come; which of them it is may just have changed
        try? AlarmManager.shared.stop(id: id)
        try? AlarmManager.shared.cancel(id: id)
    }
}

nonisolated struct GlucoseAlarm: AlarmMetadata {}

/// *Stop* on the system's alarm: iOS has silenced it. The alert goes on: its notification stays, up to date.
struct StopAlarm: LiveActivityIntent {
    static let title: LocalizedStringResource = "Stop"
    static let isDiscoverable = false

    @Parameter(title: "Alarm") var alarm: String

    init() {}
    init(id: UUID) { alarm = id.uuidString }

    func perform() async throws -> some IntentResult {
        await PhoneAlerts.shared.alarmAnswered()
        return .result()
    }
}

/// *Open*: the glucose, and the alarm is silent.
struct OpenFromAlarm: LiveActivityIntent {
    static let title: LocalizedStringResource = "Open"
    static let isDiscoverable = false
    static let supportedModes: IntentModes = .foreground(.immediate)

    @Parameter(title: "Alarm") var alarm: String

    init() {}
    init(id: UUID) { alarm = id.uuidString }

    func perform() async throws -> some IntentResult {
        if let id = UUID(uuidString: alarm) { try? AlarmManager.shared.stop(id: id) }
        await PhoneAlerts.shared.alarmAnswered()
        return .result()
    }
}
