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

    private init() {
        seats = Seats(
            center: center,
            file: SourcePlaces.atLaunch.paths.appSupport.appending(path: "seats.json", directoryHint: .notDirectory),
            ends: [ClosedNotice.id, LockedStart.id])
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
        seats.addAtTheEnd(request) { done.signal() }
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

    var alarmsAllowed: Bool {
        Self.timed("authorizationState") { AlarmManager.shared.authorizationState } == .authorized
    }

    func alarms() -> [UUID: Bool]? {
        guard let alarms = Self.timed("alarms", { try? AlarmManager.shared.alarms }) else { return nil }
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
        let start = ContinuousClock.now
        defer { Self.note("schedule", since: start) }
        do { _ = try await AlarmManager.shared.schedule(id: alarm.id, configuration: configuration) } catch {
            AppLog.alerts.error("alarm not taken: \(String(describing: error), privacy: .public)")
            throw error
        }
    }

    func endAlarm(_ id: UUID) {
        // `stop` ends one that rings, `cancel` one to come; which of them it is may just have changed
        Self.timed("stop") { try? AlarmManager.shared.stop(id: id) }
        Self.timed("cancel") { try? AlarmManager.shared.cancel(id: id) }
    }

    private static func timed<T>(_ call: StaticString, _ ask: () -> T) -> T {
        let start = ContinuousClock.now
        defer { note(call, since: start) }
        return ask()
    }

    /// Everything of AlarmKit's but `schedule` keeps the main thread waiting, and every reading and alert with it. Once an iPhone writes
    /// this line about one of them, they need a thread of their own (written and left out for now: 7415b70a0, 3247d1531).
    private static func note(_ call: StaticString, since start: ContinuousClock.Instant) {
        let took = ContinuousClock.now - start
        guard took > .milliseconds(500) else { return }
        AppLog.alerts.error("AlarmKit's \(call, privacy: .public) took \(took.description, privacy: .public)")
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
