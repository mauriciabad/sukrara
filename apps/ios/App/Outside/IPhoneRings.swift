// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import AlarmKit
import AppIntents
import SwiftUI
@preconcurrency import UserNotifications

/// The real iPhone behind `PhoneCenter` and every other notice: one of it, for iOS has one row of notifications and one of alarms.
final class IPhoneRings: SystemRings {
    static let shared = IPhoneRings()

    private let center = Notes()
    private let seats: Seats
    private(set) var timeSensitiveAllowed = true
    /// AlarmKit's calls that wait for iOS, one after another: no alert goes this way, for setting an alarm doesn't wait.
    nonisolated static let line = IOSLine("alarms", qos: .userInitiated)

    private init() {
        seats = Seats(
            center: center,
            file: SourcePlaces.atLaunch.paths.appSupport.appending(path: "seats.json", directoryHint: .notDirectory))
    }

    /// The app's own notifications.
    private nonisolated final class Notes: NoteCenter {
        private var center: UNUserNotificationCenter { .current() }

        func add(_ request: UNNotificationRequest, _ done: @escaping @Sendable ((any Error)?) -> Void) {
            IPhoneRings.note(request)
            center.add(request) { error in
                if let error {
                    AppLog.alerts.error("notification not taken: \(error.localizedDescription, privacy: .public)")
                }
                done(error)
            }
        }
        func removeDelivered(_ ids: [String]) { center.removeDeliveredNotifications(withIdentifiers: ids) }
        func pending() async -> [UNNotificationRequest] { await center.pendingNotificationRequests() }
        func removeWaiting(_ ids: [String]) { center.removePendingNotificationRequests(withIdentifiers: ids) }
    }

    /// Reads again what the person allows, for the next ring.
    func refresh() async {
        guard
            let setting = await atMost(
                3, { await UNUserNotificationCenter.current().notificationSettings().timeSensitiveSetting })
        else { return }
        timeSensitiveAllowed = setting == .enabled
    }

    func add(_ requests: [UNNotificationRequest], inPlaceOf old: [String]) async -> [(any Error)?] {
        await seats.add(requests, inPlaceOf: old)
    }

    func addAtTheEnd(_ request: UNNotificationRequest) {
        let done = DispatchSemaphore(value: 0)
        Task.immediate { _ = await seats.add([request], inPlaceOf: []) { done.signal() } }
        // iOS gives some five seconds for everything
        _ = done.wait(timeout: .now() + 2)
    }

    /// Which sound it was given, for a debug build's log.
    fileprivate nonisolated static func note(_ request: UNNotificationRequest) {
        #if DEBUG
            let content = request.content
            let sound =
                content.userInfo[Notifier.soundKey] as? String ?? (content.sound == nil ? "silent" : "iOS's own")
            AppLog.alerts.debug(
                "given to iOS: \(request.trigger == nil ? "" : "planned ", privacy: .public)notification, \(sound, privacy: .public)"
            )
        #endif
    }

    func waiting() async -> [UNNotificationRequest] { await seats.waiting() }
    func takeAway(_ ids: [String]) { seats.takeAway(ids) }
    func removeDelivered(_ ids: [String]) { seats.removeDelivered(ids) }

    func alarms() async -> AlarmsSaid {
        await Self.line.ask {
            guard AlarmManager.shared.authorizationState == .authorized else {
                return AlarmsSaid(allowed: false, now: [:])
            }
            let now = (try? AlarmManager.shared.alarms).map { alarms in
                Dictionary(alarms.filter { !PhoneAlerts.isTry($0.id) }.map { ($0.id, $0.state == .alerting) }) { $1 }
            }
            return AlarmsSaid(allowed: true, now: now)
        }
    }

    func setAlarm(_ alarm: AlarmToSet, orElse louder: Louder?) async throws {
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
        try await Self.schedule(alarm.id, configuration, orElse: louder, seats)
    }

    /// Refused: the notification sounds before Sukrara's main thread hears of it, which may get no turn any more.
    @concurrent private nonisolated static func schedule(
        _ id: UUID, _ alarm: sending AlarmManager.AlarmConfiguration<GlucoseAlarm>, orElse louder: Louder?,
        _ seats: Seats
    ) async throws {
        do { _ = try await AlarmManager.shared.schedule(id: id, configuration: alarm) } catch {
            AppLog.alerts.error("alarm not taken: \(String(describing: error), privacy: .public)")
            if let louder = louder?.take() { _ = await seats.add([louder], inPlaceOf: []) }
            throw error
        }
    }

    func endAlarms(_ ids: [UUID]) async {
        guard !ids.isEmpty else { return }
        await Self.line.ask {
            // a plan has dozens of rings, few of them alarms: one question tells which there are, and each end is a wait of its own
            let has = ids.count > 1 ? (try? AlarmManager.shared.alarms).map { Set($0.map(\.id)) } : nil
            for id in ids where has?.contains(id) != false { Self.end(id) }
        }
    }

    private nonisolated static func end(_ id: UUID) {
        // `stop` ends one that rings, `cancel` one to come; which of them it is may just have changed
        try? AlarmManager.shared.stop(id: id)
        try? AlarmManager.shared.cancel(id: id)
    }

    /// *Open* on the alarm: it is silent before Sukrara comes to the front, however long iOS takes for it.
    func silence(_ id: UUID) async { _ = await atMost(3) { await self.endAlarms([id]) } }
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
        if let id { Task.immediate { @MainActor in await IPhoneRings.shared.silence(id) } }
        await PhoneAlerts.shared.alarmOpened(id)
        return .result()
    }
}
