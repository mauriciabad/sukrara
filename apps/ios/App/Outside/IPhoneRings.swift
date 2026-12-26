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

    func add(_ requests: [UNNotificationRequest], inPlaceOf old: [String]) async -> [(any Error)?] {
        guard !requests.isEmpty else { return [] }
        let answers = Answers(requests.count)
        await withCheckedContinuation { all in
            for (i, request) in requests.enumerated() {
                Self.note(request)
                // heard on a thread of iOS's
                center.add(request) { error in
                    guard answers.take(error, of: i) else { return }
                    if !old.isEmpty, answers.all.allSatisfy({ $0 == nil }) {
                        let center = UNUserNotificationCenter.current()
                        center.removePendingNotificationRequests(withIdentifiers: old)
                        center.removeDeliveredNotifications(withIdentifiers: old)
                    }
                    all.resume()
                }
            }
        }
        for case let error? in answers.all {
            AppLog.alerts.error("notification not taken: \(error.localizedDescription, privacy: .public)")
        }
        return answers.all
    }

    /// What iOS said of each request, from any thread.
    private nonisolated final class Answers: @unchecked Sendable {
        private let lock = NSLock()
        private var said: [(any Error)?]
        private var open: Int

        init(_ count: Int) { (said, open) = (Array(repeating: nil, count: count), count) }

        var all: [(any Error)?] { lock.withLock { said } }

        /// Whether it was the last one.
        func take(_ error: (any Error)?, of i: Int) -> Bool {
            lock.withLock {
                said[i] = error
                open -= 1
                return open == 0
            }
        }
    }

    func addAtTheEnd(_ request: UNNotificationRequest) {
        Self.note(request)
        let done = DispatchSemaphore(value: 0)
        center.add(request) { _ in done.signal() }
        // iOS gives some five seconds for everything
        _ = done.wait(timeout: .now() + 2)
    }

    /// Which sound it was given, for a debug build's log.
    private static func note(_ request: UNNotificationRequest) {
        #if DEBUG
            let content = request.content
            let sound =
                content.userInfo[Notifier.soundKey] as? String ?? (content.sound == nil ? "silent" : "iOS's own")
            AppLog.alerts.debug(
                "given to iOS: \(request.trigger == nil ? "" : "planned ", privacy: .public)notification, \(sound, privacy: .public)"
            )
        #endif
    }

    func waiting() async -> [UNNotificationRequest] { await center.pendingNotificationRequests() }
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
        #if DEBUG
            AppLog.alerts.debug("given to iOS: alarm, \(alarm.sound ?? "iOS's own", privacy: .public)")
        #endif
        do { _ = try await AlarmManager.shared.schedule(id: alarm.id, configuration: configuration) } catch {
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
        await PhoneAlerts.shared.alarmAnswered(UUID(uuidString: alarm))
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
        let id = UUID(uuidString: alarm)
        if let id { try? AlarmManager.shared.stop(id: id) }
        await PhoneAlerts.shared.alarmOpened(id)
        return .result()
    }
}
