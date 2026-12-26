// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
@preconcurrency import UserNotifications

/// Everything between the alert rules and iOS: makes the `Notifier` that `AlertController` tells, and hands the person's
/// answers (a notification's buttons, the alarm's *Stop*) back to it. iOS may start Sukrara only for such an answer, with
/// no screen: `start` is called while the app starts, `answers` as soon as the rules are there.
final class PhoneAlerts: NSObject, UNUserNotificationCenterDelegate {
    static let shared = PhoneAlerts()

    private let rings = IPhoneRings.shared
    private var center: PhoneCenter?
    private weak var alerts: AlertController?
    private var sounds: SoundLibrary?
    /// Answers that came before the rules were there.
    private var early: [(AlertController) -> Void] = []
    /// The person logged a set change from the unexplained-high question, or turned that question off.
    var logSetChange: (() -> Void)?
    var turnHighCheckOff: (() -> Void)?
    /// An answer to a notification about the pump (`PumpNotices`), and one of them was opened: its page.
    var answerPump: ((PumpAnswer) async -> Void)?
    var openPump: ((PumpNotices.Subject) -> Void)?
    /// *Forget This Sensor* on a No data that says another phone may have it: it opened Sukrara, which asks.
    var forgetSensor: (() async -> Void)?
    /// The notification that somebody asks to follow (`SharingNotices`) was tapped: it isn't an alert.
    var openRequest: (() -> Void)?
    /// What is typed at an alert, and the answers to what became of it.
    var quick: QuickLog?
    /// What an alert carries for the watch (`WristNotes`).
    var carries: ((AlertFiring) -> [String: Any])?
    /// A person's tap opened the app: on a notification or the alarm's *Open* (a link: `AppModel.tellsOpened`).
    var opened: (() -> Void)?

    /// The notifier the rules tell. `settings`: `AlertController.ringSettings(at:)` once it exists.
    func start(
        paths: SukraraPaths, clock: any TimeSource, unit: @escaping () -> GlucoseUnit,
        settings: @escaping (Date) -> AlertSettings
    ) -> Notifier {
        let center = PhoneCenter(system: rings, clock: clock, store: BookFile(paths: paths))
        center.hold = { ThisApp.time.take("alerts") }
        self.center = center
        // the app's own folder, also for a debug build's files elsewhere: iOS looks for a sound nowhere else
        sounds = Bundle.main.resourceURL.map { SoundLibrary(source: $0, paths: .user) }
        sounds?.sync(settings(clock.now))
        // an alert that rings like an alarm goes through a Focus: the person chose it with those words
        let notifier = Notifier(
            center: center, sounds: sounds, clock: clock, unit: unit, throughFocus: { true }, settings: settings)
        notifier.eventLog = RotatingFileLog(directory: paths.logs)
        notifier.carries = { [weak self] in self?.carries?($0) ?? [:] }
        let system = UNUserNotificationCenter.current()
        system.delegate = self
        system.setNotificationCategories(
            QuickLog.categories(with: Notifier.categories(.preferred())).union(PumpNotices.categories))
        Task { await rings.refresh() }
        return notifier
    }

    /// The rules are there: they plan ahead from now on, and get what the person answered meanwhile.
    func answers(to alerts: AlertController) {
        self.alerts = alerts
        alerts.plansAhead = true
        early.forEach { $0(alerts) }
        early = []
    }

    /// When all that was asked of iOS is done, or it takes too long: a wake in the background may end.
    func settled() async {
        guard let center else { return }
        _ = await atMost(BackgroundTime.most) { await center.settled() }
    }

    /// What the person allows may have changed: the next rings go by it, those already planned too.
    func permissionsMayHaveChanged() async {
        await rings.refresh()
        alerts?.tick()
    }

    /// An alert of nothing, by the way a real one goes and with the sound chosen for it: it says *Test*. Without permission
    /// for alarms a notification says it, and so without a sound, for an alarm always has one.
    func tryAlert(_ kind: AlertKind, isAlarm: Bool, by rules: AlertSettings, in seconds: TimeInterval) async {
        let title = AlertText.preferred().testTitle(
            Notifier.testFiring(kind, threshold: rules[kind].threshold, at: .now))
        var numbers = SystemRandomNumberGenerator()
        let pick = SoundLibrary.pick(kind, rules, using: &numbers)
        let file: String? = if case .pack(let name) = pick { sounds?.install(name) } else { nil }
        stopTryingAlert()
        if isAlarm, pick != .none, await atMost(3, { [rings] in await rings.alarms() })?.allowed == true {
            let id = Self.newTryID()
            tried.append(id)
            let alarm = AlarmToSet(id: id, at: .now.addingTimeInterval(seconds), title: title, sound: file)
            if (try? await rings.setAlarm(alarm, orElse: nil)) != nil { return }
        }
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = L10n.t("This is how this alert looks and sounds. Nothing was muted or logged.")
        if pick != .none {
            content.sound = file.map { UNNotificationSound(named: UNNotificationSoundName($0)) } ?? .default
        }
        content.userInfo = file.map { [Notifier.soundKey: $0] } ?? [:]
        content.interruptionLevel = isAlarm && rings.timeSensitiveAllowed ? .timeSensitive : .active
        _ = await rings.add(
            UNNotificationRequest(
                identifier: Self.tryNote, content: content,
                trigger: UNTimeIntervalNotificationTrigger(timeInterval: seconds, repeats: false)))
    }

    func stopTryingAlert() {
        let ids = tried
        tried = []
        Task.immediate { await rings.endAlarms(ids) }
        rings.takeAway([Self.tryNote])
    }

    /// Those that may still come or ring: tried twice, it rings once.
    private var tried: [UUID] = []

    private static let tryNote = "test"
    /// The center leaves it alone (`isTry`).
    private static func newTryID() -> UUID {
        var id = UUID().uuid
        (id.0, id.1, id.2, id.3, id.4, id.5) = (0x5A, 0xC4, 0, 0, 0, 0)
        return UUID(uuid: id)
    }
    nonisolated static func isTry(_ id: UUID) -> Bool { id.uuidString.hasPrefix("5AC40000-0000-") }

    /// *Open* on the alarm `id`: silent as after *Stop*, and somebody is there.
    func alarmOpened(_ id: UUID?) async {
        opened?()
        await alarmAnswered(id)
    }

    /// *Stop* on the alarm `id`.
    func alarmAnswered(_ id: UUID?) async {
        tell { [self] in center?.alarmAnswered(id, by: $0) }
        await settled()
    }

    /// The alert of `side` was answered on the watch.
    func answeredOnWatch(_ side: AlertSide) {
        tell { [self] in center?.answeredOnWatch(side, by: $0) }
    }

    private func tell(_ answer: @escaping (AlertController) -> Void) {
        if let alerts { answer(alerts) } else { early.append(answer) }
    }

    // MARK: notifications

    // Both by their handlers, not `async`: UIKit ends the app if it is told *done* from another thread than the main one,
    // and an `async` one of a nonisolated class member tells it from any (seen: *Mute* on the Lock Screen).

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler done: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        let content = notification.request.content
        done(PhoneCenter.isBesideAlarm(content) ? [.list] : Notifier.presentation(content))
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler done: @escaping () -> Void
    ) {
        let info = response.notification.request.content.userInfo
        if info[SharingNotices.key] != nil {
            let isOpened = response.actionIdentifier == UNNotificationDefaultActionIdentifier
            nonisolated(unsafe) let done = done
            Task { @MainActor in
                if isOpened {
                    opened?()
                    openRequest?()
                }
                done()
            }
            return
        }
        if let typed = QuickLog.answer(response) {
            nonisolated(unsafe) let done = done
            Task { @MainActor in
                if typed.isOpening { opened?() }
                if let side = typed.side { tell { [self] in self.center?.typed(at: side, by: $0) } }
                await quick?.take(typed)
                await settled()
                done()
            }
            return
        }
        if let subject = (info[PumpNotices.key] as? String).flatMap(PumpNotices.Subject.init(rawValue:)) {
            let action = response.actionIdentifier
            nonisolated(unsafe) let done = done
            Task { @MainActor in
                if let answer = PumpNotices.answer(action, subject) { await answerPump?(answer) }
                if action == UNNotificationDefaultActionIdentifier {
                    opened?()
                    openPump?(subject)
                }
                done()
            }
            return
        }
        let answer = Answered(
            action: response.actionIdentifier, side: info[Notifier.sideKey] as? String,
            pump: (info[Notifier.pumpKey] as? String).flatMap(PumpAlertKind.init(rawValue:)),
            isHighCheck: info[Notifier.highCheckKey] != nil, isSensorEnded: info[Notifier.sensorEndedKey] != nil,
            firing: info[Notifier.firingKey] as? String,
            typed: (response as? UNTextInputNotificationResponse)?.userText)
        nonisolated(unsafe) let done = done
        Task { @MainActor in
            if answer.isOpening { opened?() }
            if answer.action == AlertNotificationIDs.forgetAction {
                // its alarm doesn't ring on behind the question
                tell { [self] in self.center?.heard(.noData, by: $0) }
                await forgetSensor?()
            } else {
                answered(answer)
            }
            // iOS may put the app back to sleep as soon as it is told
            await settled()
            done()
        }
    }

    private nonisolated struct Answered: Sendable {
        var action: String
        var side: String?
        var pump: PumpAlertKind?
        var isHighCheck: Bool
        var isSensorEnded: Bool
        var firing: String?
        var typed: String?

        /// It brings Sukrara to the front.
        var isOpening: Bool {
            action == UNNotificationDefaultActionIdentifier
                || action == AlertNotificationIDs.treatmentAction || action == AlertNotificationIDs.forgetAction
        }

        /// Opened or swiped away: it was seen.
        var isSeen: Bool {
            action == UNNotificationDefaultActionIdentifier || action == UNNotificationDismissActionIdentifier
        }
    }

    /// The Mac's rules for each answer (`AppServices`).
    private func answered(_ a: Answered) {
        if a.isHighCheck {
            switch a.action {
            case AlertNotificationIDs.highCheckChangedAction: logSetChange?()
            case AlertNotificationIDs.highCheckOffAction: turnHighCheckOff?()
            default: tell { $0.highCheckSeen() }
            }
            return
        }
        if a.isSensorEnded { return tell { $0.sensorEndedSeen() } }
        if let pump = a.pump {
            if a.isSeen { tell { $0.pumpSeen(pump) } }
            return
        }
        guard let side = a.side.flatMap(AlertSide.init(rawValue:)) else { return }
        // whoever answers an alert has heard it (last: the rules first take what iOS rang meanwhile as rung)
        defer {
            tell { [self] in center?.showAgain(besides: side, by: $0) }
            center?.alarmAnswered(of: side)
        }
        if a.isSeen {
            if let firing = a.firing { tell { $0.dismissed(side, firing: firing) } }
            return
        }
        if a.action == AlertNotificationIDs.treatmentAction { return tell { $0.perform(.treatment(side)) } }
        tell { alerts in
            if let action = Notifier.action(
                actionID: a.action, side: side.rawValue, typed: a.typed, settings: alerts.settings)
            {
                alerts.perform(action)
            }
        }
    }
}
