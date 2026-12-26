// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
@preconcurrency import UserNotifications

/// What the alert controller asks of the notification layer.
protocol AlertNotifying {
    /// A follower's notification for the wearer's pump alarm (SPEC §8): `kind`'s headline, `cause`'s words; `sound` false
    /// = shown again without sound (another cause, a relaunch).
    func postPump(_ kind: PumpAlertKind, cause: PumpAlarm, sound: Bool)
    func clearPump(_ kind: PumpAlertKind)
    /// *Sensor ended* (SPEC §10): `sure` false = only that no readings come past the last end known; `sound` false = shown
    /// again without sound (a relaunch).
    func postSensorEnded(sure: Bool, sound: Bool)
    func clearSensorEnded()
    /// The unexplained-high checklist (SPEC §9): `sound` false = shown without sound (a relaunch, or her Alert sources
    /// quiet highs).
    func postHighCheck(sound: Bool)
    func clearHighCheck()
    /// Posts `firing`, replacing its group's notification. `sound` false = a silent re-show after a relaunch.
    /// `escalated` (#39): the wearer's very low nobody answered there: "· no response", Time Sensitive when entitled.
    func post(_ firing: AlertFiring, sound: Bool, category: String, escalated: Bool)
    func clear(_ group: AlertGroup)
    /// The silent "Low alerts muted / Until 10:42" note with Unmute (`category`: with Treatment first or not,
    /// `AlertNotificationIDs.mutedCategory(_:canLog:)`).
    func postMuted(_ side: AlertSide, until: Date, category: String)
    func removeMuted(_ side: AlertSide)
    /// Settings › Alerts › Send Test Alert: `kind`'s notification with its sound and alarm level, titled "Test", with
    /// no actions (it mutes nothing) and its own identifier (it never replaces a real alert).
    func postTest(_ kind: AlertKind)
    /// An `AlertLog` line for the event log (a mute, an unmute, Mute all and its end…).
    func log(_ line: String)
    /// The passive "Sukrara stopped monitoring" note with why (`reason`, the panel's line); nil removes it.
    func monitoringStopped(_ reason: String?)
    /// The person let go of the sensor themselves: the same note, `what` as it is.
    func monitoringEnded(_ what: String)
    /// Everything that rings from now on if nothing new comes, whole, soonest first (`RingsAhead`): the iPhone hands it to
    /// iOS, which rings with the app dead. The Mac never plans.
    func plan(_ rings: [RingAhead])
}

extension AlertNotifying {
    func plan(_ rings: [RingAhead]) {}
    func monitoringEnded(_ what: String) {}
    func postHighCheck(sound: Bool) {}
    func clearHighCheck() {}
    func postSensorEnded(sure: Bool, sound: Bool) {}
    func clearSensorEnded() {}

    func post(_ firing: AlertFiring, sound: Bool, category: String) {
        post(firing, sound: sound, category: category, escalated: false)
    }

    func postMuted(_ side: AlertSide, until: Date) {
        postMuted(side, until: until, category: AlertNotificationIDs.mutedCategory)
    }
}

/// The part of `UNUserNotificationCenter` the notifier uses (tests record requests instead of posting).
protocol NotificationPosting {
    /// Posts `request`; `done` gets macOS's answer on the main actor: nil = posted, else why it refused.
    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void)
    func removeDelivered(ids: [String])
    /// Whether Time Sensitive delivery is on for the app (System Settings > Notifications).
    var timeSensitiveAllowed: Bool { get }
    /// What rings later if nothing new comes, whole: what was planned before and isn't here goes.
    func plan(_ notes: [PlannedNote])
}

extension NotificationPosting {
    func plan(_ notes: [PlannedNote]) {}
}

/// A notification that rings at a time to come (the iPhone's; `RingsAhead`).
struct PlannedNote {
    let at: Date
    /// The same ring planned again has the same id.
    let id: String
    let content: UNNotificationContent
}

/// Whether macOS lets Sukrara post Time Sensitive notifications on this Mac. Decided from the build's entitlement
/// (`Entitlements.timeSensitive`: only a build with a provisioning profile has it) and what the person allows
/// (`UNNotificationSettings.timeSensitiveSetting`), re-read at launch, on activation and when the panel opens. Whether
/// Sukrara uses it is the person's choice ([FocusStatus], #184).
enum TimeSensitive: Equatable {
    /// Sukrara may post Time Sensitive notifications.
    case on
    /// The build may post Time Sensitive, but the person turned it off for Sukrara (System Settings › Notifications).
    case turnedOff
    /// The build has no Time Sensitive entitlement (built without a provisioning profile).
    case unavailable

    /// `setting` is the system's answer, `entitled` the build's entitlement, `permission` whether notifications were
    /// asked for yet: before that the system's answer means nothing, and an entitled build may post Time Sensitive. An
    /// entitled build the system still reports as not supported is told the truth: it can't.
    init(setting: UNNotificationSetting, entitled: Bool, permission: NotificationPermission) {
        if setting == .enabled {
            self = .on
        } else if !entitled {
            self = .unavailable
        } else if permission == .notAsked {
            self = .on
        } else {
            self = setting == .disabled ? .turnedOff : .unavailable
        }
    }
}

/// Builds the alert notifications: self-contained text in the user's language, the pack sound (copied where
/// Notification Center finds it), the actions' category, Time Sensitive for alarms when allowed.
final class Notifier: AlertNotifying {
    nonisolated static let sideKey = "side"
    nonisolated static let firingKey = "firing"
    /// A pump alarm's notification: its kind (`PumpAlertKind`).
    nonisolated static let pumpKey = "pump"
    /// The unexplained-high checklist's notification (SPEC §9): its value is `highCheckSide`.
    nonisolated static let highCheckKey = "highCheck"
    nonisolated static let highCheckSide = "high_check"
    /// *Sensor ended*'s notification (SPEC §10): its value is `sensorEndedSide`.
    nonisolated static let sensorEndedKey = "sensorEnded"
    nonisolated static let sensorEndedSide = "sensor_ended"
    /// Set (the alert's kind) on what rings like an alarm by the settings: the iPhone's center rings the system's alarm.
    nonisolated static let alarmKey = "alarm"
    /// What an alarm of the system says for it.
    nonisolated static let alarmTitleKey = "alarmTitle"
    /// The file the notification's sound is, when it is one of the packs' (a notification doesn't tell it).
    nonisolated static let soundKey = "sound"
    /// The one "Sukrara stopped monitoring" note (a new one replaces it).
    nonisolated static let monitoringStoppedID = "app.mauri.sukrara.monitoring-stopped"

    private let center: any NotificationPosting
    private let sounds: SoundLibrary?
    private let text: AlertText
    private let clock: any TimeSource
    /// Those a ring at a time goes by, now or one to come (`AlertController.ringSettings(at:)`).
    private let settings: (Date) -> AlertSettings
    /// The person lets Sukrara through a Focus (schema `alerts.throughFocus`, #184): read at each post.
    private let throughFocus: () -> Bool
    /// The glucose unit now (`general.unit`): the body writes the value in it.
    private let unit: () -> GlucoseUnit
    /// The time zone the night's hours are read in.
    private let zone: () -> TimeZone
    /// Why no data comes now, when the source knows and it isn't an error (LibreView's maintenance): the no-data
    /// alert's words say it (contracts/alerts/copy.json `why`); its timing never changes. Set by the app model.
    var why: () -> AlertText.Why? = { nil }
    /// What an alert's notification carries beside its words, for its look on an Apple Watch (the iPhone's).
    var carries: ((AlertFiring) -> [String: Any])?
    /// The age the newest reading turns old at (`GraphReading.stale`, nil = 5 min): the body's value ages as the card's.
    /// Set by the alert controller with each reading.
    var stale: TimeInterval?
    private var lastVariant: [AlertKind: Int] = [:]
    /// The bug-report log: which alert was posted or cleared, never a value.
    var eventLog: RotatingFileLog?
    /// The alert posts macOS refused on their last try, each with its error (`Show:level UNErrorDomain 1`, the plain
    /// re-post `Plain:level …`; never a value), until an alert of that group is posted.
    private var failed: [String: String] = [:]
    /// `failed` changed: the panel's "An alert couldn't be shown" (`AlertController.failedSteps`).
    var onFailedSteps: ((Set<String>) -> Void)?
    /// Counts each group's posts and clears: macOS's answer to an older one never re-posts over what came since.
    private var turn: [AlertGroup: Int] = [:]

    init(
        center: any NotificationPosting, sounds: SoundLibrary?, text: AlertText = .preferred(), clock: any TimeSource,
        unit: @escaping () -> GlucoseUnit = { .mgdl }, throughFocus: @escaping () -> Bool = { false },
        zone: @escaping () -> TimeZone = { .current }, settings: @escaping (Date) -> AlertSettings
    ) {
        self.unit = unit
        self.zone = zone
        self.throughFocus = throughFocus
        self.center = center
        self.sounds = sounds
        self.text = text
        self.clock = clock
        self.settings = settings
    }

    /// The settings an alert rings with at `t`: the night's rules in its hours (SPEC §1), then *like an alarm* only where her Alert
    /// sources leave it (§2). In this order: the night's rules replace every kind's, and what was softened with them (#385).
    private func rules(at t: Date) -> AlertSettings { settings(t).at(t, in: zone()).ringing() }

    func post(_ f: AlertFiring, sound: Bool, category: String, escalated: Bool) {
        let content = content(f, sound: sound, category: category, escalated: escalated, at: clock.now)
        let group = f.kind.group
        let mine = next(group)
        center.add(
            UNNotificationRequest(
                identifier: AlertNotificationIDs.notificationID(group), content: content, trigger: nil)
        ) { [weak self] error in
            guard let self else { return }
            guard let error else { return posted(group) }
            notPosted("Show", group, error)
            if turn[group] == mine {
                postPlain(f, sound: sound, escalated: escalated, interruption: content.interruptionLevel)
            }
        }
        eventLog?.write("alert \(f.kind.rawValue) n=\(f.n) \(sound ? "posted" : "resumed silently")")
    }

    /// `f`'s notification as it reads and rings at `now` (a planned ring's: its time).
    private func content(
        _ f: AlertFiring, sound: Bool, category: String, escalated: Bool, at now: Date, planned: Bool = false
    ) -> UNMutableNotificationContent {
        let s = rules(at: now)
        let content = UNMutableNotificationContent()
        let why = why()
        content.title = text.title(f, escalated: escalated, why: why)
        var words = text
        words.unit = unit()
        words.stale = stale
        content.body = words.body(f, now: now, why: why)
        content.categoryIdentifier = category + Self.suffix(f, why, now: now)
        content.threadIdentifier = AlertNotificationIDs.alertCategory
        content.userInfo = [Self.sideKey: f.kind.side.rawValue, Self.firingKey: f.id]
        let alarm = sound && (s[f.kind].alarm || escalated)
        if alarm {
            content.userInfo[Self.alarmKey] = f.kind.rawValue
            // its reason comes and goes, and an iPhone would have to set the alarm anew for each: only the notification says it
            content.userInfo[Self.alarmTitleKey] = text.title(f, escalated: escalated)
        }
        // a post without sound (its value updated, shown again silently, after an action or a relaunch, #195) never
        // presents a banner again: passive, it only replaces what the list shows; the ring already broke through
        content.interruptionLevel = !sound ? .passive : alarm && timeSensitive() ? .timeSensitive : .active
        if let carries { content.userInfo.merge(carries(f)) { own, _ in own } }
        if sound { ring(content, f.kind, s, plannedAt: planned ? now : nil) }
        return content
    }

    /// What helps: *Update* when this Mac is the one to update (copy.json `why: update`), *Forget This Sensor* when another
    /// phone has, or may have, the iPhone's (`elsewhere`).
    private static func suffix(_ f: AlertFiring, _ why: AlertText.Why?, now: Date) -> String {
        if AlertText.mayBeElsewhere(f, why, now: now) { return AlertNotificationIDs.forgetSuffix }
        return f.kind == .noData && why == .update(thisApp: true) ? AlertNotificationIDs.updateSuffix : ""
    }

    func plan(_ rings: [RingAhead]) {
        center.plan(
            rings.map { ring in
                switch ring.what {
                case .alert(let f, let category):
                    PlannedNote(
                        at: ring.at, id: Self.plannedID(firing: f.id),
                        content: content(
                            f, sound: true, category: category, escalated: false, at: ring.at, planned: true))
                case .sensorEnded(let sure):
                    PlannedNote(
                        at: ring.at,
                        id: "\(Self.plannedID).\(Self.sensorEndedSide).\(Int(ring.at.timeIntervalSince1970))",
                        content: sensorEndedContent(sure: sure, sound: true, at: ring.at, planned: true))
                }
            })
    }

    /// Every planned notification's id starts with this.
    nonisolated static let plannedID = "app.mauri.sukrara.ahead"
    nonisolated static func plannedID(firing: String) -> String { "\(plannedID).\(firing)" }

    /// macOS refused the alert (0.14.1 on Android: an alert that failed was dropped silently): the same words again,
    /// plain, in the same place and with the same urgency, without what could have been refused (actions, the pack
    /// sound: the default one instead). Refused too: listed, and the next alert of the group tries again.
    private func postPlain(
        _ f: AlertFiring, sound: Bool, escalated: Bool, interruption: UNNotificationInterruptionLevel
    ) {
        let content = UNMutableNotificationContent()
        let why = why()
        content.title = text.title(f, escalated: escalated, why: why)
        var words = text
        words.unit = unit()
        words.stale = stale
        content.body = words.body(f, now: clock.now, why: why)
        content.interruptionLevel = interruption
        content.sound = sound ? .default : nil
        let group = f.kind.group
        center.add(
            UNNotificationRequest(
                identifier: AlertNotificationIDs.notificationID(group), content: content, trigger: nil)
        ) { [weak self] error in
            guard let self else { return }
            if let error { return notPosted("Plain", group, error) }
            eventLog?.write("alert \(f.kind.rawValue) posted plain")
        }
    }

    /// A new post or clear of `group`: its number.
    private func next(_ group: AlertGroup) -> Int {
        turn[group, default: 0] += 1
        return turn[group, default: 0]
    }

    /// An alert of `group` was posted: what failed for the group before goes.
    private func posted(_ group: AlertGroup) {
        let keys = ["Show", "Plain"].map { "\($0):\(group.rawValue)" }
        guard keys.contains(where: { failed[$0] != nil }) else { return }
        keys.forEach { failed[$0] = nil }
        onFailedSteps?(failedSteps)
    }

    /// `step` of `group` refused: written to the event log and listed (the step and macOS's error, never a value).
    private func notPosted(_ step: String, _ group: AlertGroup, _ error: any Error) {
        let e = error as NSError
        failed["\(step):\(group.rawValue)"] = "\(e.domain) \(e.code)"
        eventLog?.write(
            "alert \(group.rawValue) \(step == "Show" ? "not posted" : "plain not posted"): \(e.domain) \(e.code)")
        onFailedSteps?(failedSteps)
    }

    var failedSteps: Set<String> { Set(failed.map { "\($0.key) \($0.value)" }) }

    /// A post whose refusal only goes to the event log (the test alert, the muted and stopped notes).
    private func add(_ request: UNNotificationRequest, _ what: String) {
        center.add(request) { [weak self] error in
            guard let error else { return }
            let e = error as NSError
            self?.eventLog?.write("\(what) not posted: \(e.domain) \(e.code)")
        }
    }

    func postTest(_ kind: AlertKind) {
        let s = settings(clock.now)
        let f = Self.testFiring(kind, threshold: s[kind].threshold, at: clock.now)
        let content = UNMutableNotificationContent()
        content.title = text.testTitle(f)
        content.body = L10n.t("This is how this alert looks and sounds. Nothing was muted or logged.")
        content.interruptionLevel = s[kind].alarm && timeSensitive() ? .timeSensitive : .active
        content.sound = notificationSound(kind, s)
        add(UNNotificationRequest(identifier: "test-\(kind.rawValue)", content: content, trigger: nil), "test alert")
        eventLog?.write("alert \(kind.rawValue) test posted")
    }

    /// An alarm-level alert posts Time Sensitive only when the person lets Sukrara through a Focus and macOS allows it:
    /// by default a Focus holds Sukrara's alerts back like any app's (#184).
    private func timeSensitive() -> Bool { center.timeSensitiveAllowed && throughFocus() }

    /// The test notification's firing: a value just past the threshold, labelled as a test by its title.
    static func testFiring(_ kind: AlertKind, threshold: Double, at now: Date) -> AlertFiring {
        let mgdl: Double
        let rate: Double?
        switch kind {
        case .veryLow, .low: (mgdl, rate) = (threshold - 6, -0.6)
        case .high, .veryHigh, .extremelyHigh: (mgdl, rate) = (threshold + 12, 0.8)
        case .fallingFast: (mgdl, rate) = (120, -(threshold + 0.6))
        case .risingFast: (mgdl, rate) = (150, threshold + 0.4)
        case .noData: (mgdl, rate) = (110, nil)
        }
        let at = kind == .noData ? now.addingTimeInterval(-threshold * 60 - 300) : now
        return AlertFiring(
            id: "test", kind: kind, at: now, reading: GlucoseSample(at: at, mgdl: mgdl, rate: rate),
            threshold: threshold, n: 1, treated: 0)
    }

    func log(_ line: String) { eventLog?.write(line) }

    /// Passive (no sound, no banner through a Focus): a Mac that stopped monitoring can't ring, so it says so once,
    /// in the Notification Center too. A click opens the panel (no actions), which shows the same line and its exits.
    func monitoringStopped(_ reason: String?) {
        guard let reason else {
            center.removeDelivered(ids: [Self.monitoringStoppedID])
            return
        }
        monitoringEnded(reason + "\n" + L10n.t("No glucose readings or alerts until it's back."))
    }

    func monitoringEnded(_ what: String) {
        let content = UNMutableNotificationContent()
        content.title = L10n.t("Sukrara stopped monitoring")
        content.body = what
        content.interruptionLevel = .passive
        content.sound = nil
        add(UNNotificationRequest(identifier: Self.monitoringStoppedID, content: content, trigger: nil), "stopped note")
        eventLog?.write("monitoring stopped: notice posted")
    }

    func clear(_ group: AlertGroup) {
        _ = next(group)
        eventLog?.write("alert \(group.rawValue) cleared")
        center.removeDelivered(ids: [AlertNotificationIDs.notificationID(group)])
    }

    func postMuted(_ side: AlertSide, until: Date, category: String) {
        let content = UNMutableNotificationContent()
        content.title = text.mutedTitle(side)
        content.body = text.mutedBody(until: SukraraCore.Clock.time(until))
        content.categoryIdentifier = category
        content.userInfo = [Self.sideKey: side.rawValue]
        content.interruptionLevel = .passive
        content.sound = nil
        add(
            UNNotificationRequest(
                identifier: AlertNotificationIDs.mutedNotificationID(side), content: content, trigger: nil),
            "muted note")
    }

    func removeMuted(_ side: AlertSide) {
        center.removeDelivered(ids: [AlertNotificationIDs.mutedNotificationID(side)])
    }

    /// The one quiet heads-up for a LibreView maintenance window ahead (docs/45; contracts/sources/librelinkup/status.json
    /// `notify_s`): scheduled `LibreViewStatus.notifyBefore` before its start, passive and silent, under an id of its
    /// own per window so a window learned again replaces it (once per window, across restarts too). Only while that
    /// time is still ahead: a window learned later shows its line in the panel only. A click opens the panel.
    func scheduleMaintenance(_ w: MaintenanceWindow, now: Date) {
        let at = w.start.addingTimeInterval(-LibreViewStatus.notifyBefore)
        guard at > now else { return }
        let content = UNMutableNotificationContent()
        let start = SukraraCore.Clock.time(w.start)
        let end = SukraraCore.Clock.time(w.end)
        content.title = L10n.t("LibreView maintenance at \(start)")
        content.body = L10n.t(
            "No glucose from LibreLinkUp from \(start) to \(end). Readings come back by themselves after.")
        content.interruptionLevel = .passive
        content.sound = nil
        // the moment itself, wherever the Mac is by then: without its zone it would come by the clock of another place
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        let parts = calendar.dateComponents([.timeZone, .year, .month, .day, .hour, .minute, .second], from: at)
        let id = Self.maintenanceID + ".\(Int(w.start.timeIntervalSince1970))"
        add(
            UNNotificationRequest(
                identifier: id, content: content,
                trigger: UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)),
            "maintenance heads-up")
        eventLog?.write("maintenance heads-up scheduled")
    }

    /// A follower's notification for the wearer's pump alarm (SPEC §8): its own per kind, never through the glucose
    /// alerts' slots; `.active` (a ring) or `.passive` (shown again), the pack's no-data sound, no actions (the wearer
    /// acts on the pump); its dismissal reaches the app (`pumpCategory`). The click opens the panel.
    func postPump(_ kind: PumpAlertKind, cause: PumpAlarm, sound: Bool) {
        let content = UNMutableNotificationContent()
        content.title = text.pumpHeadline(kind)
        content.body = text.pumpBody(cause.kind) ?? ""
        content.categoryIdentifier = AlertNotificationIDs.pumpCategory
        content.threadIdentifier = AlertNotificationIDs.pumpCategory
        content.userInfo = [Self.pumpKey: kind.rawValue]
        content.interruptionLevel = sound ? .active : .passive
        content.sound = sound ? notificationSound(.noData, settings(clock.now)) : nil
        add(
            UNNotificationRequest(
                identifier: AlertNotificationIDs.pumpNotificationID(kind), content: content, trigger: nil),
            "pump alarm")
        eventLog?.write("pump alarm \(kind.rawValue) \(cause.kind.rawValue) \(sound ? "posted" : "shown silently")")
    }

    func clearPump(_ kind: PumpAlertKind) {
        eventLog?.write("pump alarm \(kind.rawValue) cleared")
        center.removeDelivered(ids: [AlertNotificationIDs.pumpNotificationID(kind)])
    }

    /// *Sensor ended* (SPEC §10) rings as no data does on this Mac, whose place it takes: its sound, and like an alarm through
    /// a Focus where the person lets Sukrara; `.passive` without sound when shown again or with no data off. No actions (a new sensor is started where it is read); the click opens the panel.
    func postSensorEnded(sure: Bool, sound: Bool) {
        let content = sensorEndedContent(sure: sure, sound: sound, at: clock.now)
        add(
            UNNotificationRequest(identifier: AlertNotificationIDs.sensorEndedID, content: content, trigger: nil),
            "sensor ended")
        eventLog?.write("sensor ended \(content.interruptionLevel != .passive ? "posted" : "shown silently")")
    }

    private func sensorEndedContent(sure: Bool, sound: Bool, at now: Date, planned: Bool = false)
        -> UNMutableNotificationContent
    {
        let content = UNMutableNotificationContent()
        content.title = text.sensorEnded(sure: sure)
        content.body = text.sensorEndedBody(sure: sure)
        content.categoryIdentifier = AlertNotificationIDs.sensorEndedCategory
        content.userInfo = [Self.sensorEndedKey: Self.sensorEndedSide]
        let s = rules(at: now)
        let rings = sound && s[.noData].on
        if rings, s[.noData].alarm { content.userInfo[Self.alarmKey] = AlertKind.noData.rawValue }
        content.interruptionLevel = !rings ? .passive : s[.noData].alarm && timeSensitive() ? .timeSensitive : .active
        if rings { ring(content, .noData, s, plannedAt: planned ? now : nil) }
        return content
    }

    func clearSensorEnded() {
        eventLog?.write("sensor ended cleared")
        center.removeDelivered(ids: [AlertNotificationIDs.sensorEndedID])
    }

    /// The unexplained-high checklist (SPEC §9): `.active` at notification volume (never Time Sensitive) with the pack's
    /// high sound, or `.passive` without sound; *Set Changed* and *Turn Off*; its dismissal reaches the app.
    func postHighCheck(sound: Bool) {
        let content = UNMutableNotificationContent()
        content.title = text.highCheckTitle
        content.body = text.highCheckBody
        content.categoryIdentifier = AlertNotificationIDs.highCheckCategory
        content.userInfo = [Self.highCheckKey: Self.highCheckSide]
        content.interruptionLevel = sound ? .active : .passive
        content.sound = sound ? notificationSound(.high, settings(clock.now)) : nil
        add(
            UNNotificationRequest(identifier: AlertNotificationIDs.highCheckID, content: content, trigger: nil),
            "high check")
        eventLog?.write("high check \(sound ? "posted" : "shown silently")")
    }

    func clearHighCheck() {
        eventLog?.write("high check cleared")
        center.removeDelivered(ids: [AlertNotificationIDs.highCheckID])
    }

    /// The heads-up's ids start with this (one per window, by its start).
    nonisolated static let maintenanceID = "app.mauri.sukrara.maintenance-ahead"

    private func notificationSound(_ kind: AlertKind, _ s: AlertSettings) -> UNNotificationSound? {
        let content = UNMutableNotificationContent()
        ring(content, kind, s)
        return content.sound
    }

    /// Gives `content` `kind`'s sound. A planned ring's variant hangs on its time alone: the same each time it is planned.
    private func ring(
        _ content: UNMutableNotificationContent, _ kind: AlertKind, _ s: AlertSettings, plannedAt: Date? = nil
    ) {
        let sound: AlertSound
        if let plannedAt {
            var numbers = SeededNumbers(plannedAt)
            sound = SoundLibrary.pick(kind, s, using: &numbers)
        } else {
            var numbers = SystemRandomNumberGenerator()
            sound = SoundLibrary.pick(kind, s, last: lastVariant[kind], using: &numbers)
        }
        switch sound {
        case .none: content.sound = nil
        case .system: content.sound = .default
        case .pack(let name):
            if plannedAt == nil { lastVariant[kind] = name.split(separator: "_").last.flatMap { Int($0) } }
            // a sound that can't be copied rings the default one, never silence
            guard let file = sounds?.install(name) else { return content.sound = .default }
            content.userInfo[Self.soundKey] = file
            content.sound = UNNotificationSound(named: UNNotificationSoundName(file))
        }
    }

    /// The categories (SPEC §2), actions in this order: *Remind Less* / *Remind as Usual*, then *Mute* (typed length,
    /// empty = the default); one whose repeats Remind Less wouldn't slow has Mute alone. The muted note: *Unmute* only
    /// (the person unmutes and mutes again for another length). Each also with *Treatment* first (`treatmentSuffix`: a
    /// kind a treatment answers, on a Mac that can add entries), which brings Sukrara forward with Add Treatment, or with
    /// *Update* first (`updateSuffix`: a follower's no data while this Mac must update, docs/48), or on an iPhone with *Forget
    /// This Sensor* last (`forgetSuffix`: it ends every alert, so it never stands where *Mute* did, and Sukrara opens to ask).
    /// No title has an ellipsis (the owner's review, 2026-11-14).
    static func categories(_ text: AlertText) -> Set<UNNotificationCategory> {
        let treatment = UNNotificationAction(
            identifier: AlertNotificationIDs.treatmentAction, title: text.treatment, options: [.foreground])
        let mute = UNTextInputNotificationAction(
            identifier: AlertNotificationIDs.muteAction, title: text.mute, options: [],
            textInputButtonTitle: text.muteButton, textInputPlaceholder: text.mutePlaceholder)
        let less = UNNotificationAction(identifier: AlertNotificationIDs.remindLessAction, title: text.remindLess)
        let usual = UNNotificationAction(
            identifier: AlertNotificationIDs.remindAsUsualAction, title: text.remindAsUsual)
        let unmute = UNNotificationAction(identifier: AlertNotificationIDs.unmuteAction, title: text.unmute)
        let update = UNNotificationAction(
            identifier: AlertNotificationIDs.updateAction, title: text.update, options: [.foreground])
        let forget = UNNotificationAction(
            identifier: AlertNotificationIDs.forgetAction, title: text.forget,
            options: [.destructive, .foreground])
        let plain: [(String, [UNNotificationAction])] = [
            (AlertNotificationIDs.alertCategory, [less, mute]),
            (AlertNotificationIDs.alertRelaxedCategory, [usual, mute]),
            (AlertNotificationIDs.alertMuteOnlyCategory, [mute]),
            (AlertNotificationIDs.mutedCategory, [unmute]),
        ]
        // a pump alarm (SPEC §8): no actions, its dismissal reaches the app
        let pump = UNNotificationCategory(
            identifier: AlertNotificationIDs.pumpCategory, actions: [], intentIdentifiers: [],
            options: [.customDismissAction])
        // *Sensor ended* (SPEC §10): the same
        let ended = UNNotificationCategory(
            identifier: AlertNotificationIDs.sensorEndedCategory, actions: [], intentIdentifiers: [],
            options: [.customDismissAction])
        // the unexplained-high checklist (SPEC §9): Set Changed, Turn Off; its dismissal reaches the app
        let check = UNNotificationCategory(
            identifier: AlertNotificationIDs.highCheckCategory,
            actions: [
                UNNotificationAction(
                    identifier: AlertNotificationIDs.highCheckChangedAction, title: text.highCheckChanged),
                UNNotificationAction(identifier: AlertNotificationIDs.highCheckOffAction, title: text.highCheckOff),
            ], intentIdentifiers: [], options: [.customDismissAction])
        return Set(
            [pump, ended, check]
                + plain.flatMap { id, actions in
                    // an alert's dismissal reaches the app (#195: dismissed, it stays away until its next ring)
                    let options: UNNotificationCategoryOptions =
                        id == AlertNotificationIDs.mutedCategory ? [] : [.customDismissAction]
                    let sets: [(String, [UNNotificationAction])] =
                        [("", actions), (AlertNotificationIDs.treatmentSuffix, [treatment] + actions)]
                        + (id == AlertNotificationIDs.mutedCategory
                            ? []
                            : [
                                (AlertNotificationIDs.updateSuffix, [update] + actions),
                                (AlertNotificationIDs.forgetSuffix, actions + [forget]),
                            ])
                    return sets.map { suffix, actions in
                        UNNotificationCategory(
                            identifier: id + suffix, actions: actions, intentIdentifiers: [], options: options)
                    }
                })
    }

    /// How a notification shows while Sukrara is in front: an alert posted again without sound (its value updated,
    /// shown again silently, #195: passive) goes to the list only, never a banner again; everything else as always. Not
    /// by its sound: a ringing alert whose sound is None has none, and must still show.
    nonisolated static func presentation(_ content: UNNotificationContent) -> UNNotificationPresentationOptions {
        let silentAlert =
            content.interruptionLevel == .passive
            && (content.userInfo[firingKey] != nil || content.userInfo[pumpKey] != nil
                || content.userInfo[highCheckKey] != nil || content.userInfo[sensorEndedKey] != nil)
        return silentAlert ? [.list] : [.banner, .sound, .list]
    }

    /// The side whose *Treatment* was chosen (it opens Add Treatment as an answer to the side's alert), or nil for any
    /// other answer.
    static func treatment(actionID: String, side rawSide: String?) -> AlertSide? {
        guard actionID == AlertNotificationIDs.treatmentAction, let rawSide else { return nil }
        return AlertSide(rawValue: rawSide)
    }

    /// The user's answer to a notification as an alert action, or nil (a tap on the body, an unknown side). Mute with
    /// nothing typed mutes for the default length; a typed length is clamped to the longest allowed; typed text that
    /// isn't a length changes nothing and shows the notification again (`reshow`).
    static func action(actionID: String, side rawSide: String?, typed: String?, settings: AlertSettings)
        -> AlertAction?
    {
        guard let rawSide, let side = AlertSide(rawValue: rawSide) else { return nil }
        switch actionID {
        case AlertNotificationIDs.muteAction:
            let input = typed?.trimmingCharacters(in: .whitespaces) ?? ""
            let minutes = input.isEmpty ? settings.notificationActions.muteMin : Durations.parse(input)
            guard let minutes, minutes > 0 else { return .reshow(side) }
            return .mute(side, minutes: min(minutes, Int(AlertLimits.longestMuteMin)))
        case AlertNotificationIDs.remindLessAction: return .remindLess(side)
        case AlertNotificationIDs.remindAsUsualAction: return .remindAsUsual(side)
        case AlertNotificationIDs.unmuteAction: return .unmute(side)
        default: return nil
        }
    }
}

/// What the user allows, for the panel's warning row.
enum NotificationPermission: Equatable {
    case notAsked, allowed, denied
    /// Allowed, but with `down` off (`banners`, `sound`): alerts may go unnoticed (`QuietWarning`).
    case quiet(Set<String>)

    static let banners = "banners"
    static let sound = "sound"

    init(_ s: UNNotificationSettings) {
        switch s.authorizationStatus {
        case .notDetermined: self = .notAsked
        case .denied: self = .denied
        default:
            self = Self.of(banners: s.alertSetting == .enabled, sound: s.soundSetting == .enabled)
        }
    }

    /// Allowed, with banners and sound on or not.
    static func of(banners: Bool, sound: Bool) -> NotificationPermission {
        let down = Set([banners ? nil : Self.banners, sound ? nil : Self.sound].compactMap { $0 })
        return down.isEmpty ? .allowed : .quiet(down)
    }

    /// What macOS turned down for Sukrara (empty unless `.quiet`).
    var down: Set<String> {
        if case .quiet(let down) = self { return down }
        return []
    }

    /// The panel's warning shows: notifications off (never hidden), or something down the person didn't hide.
    func needsAttention(hidden: Set<String>) -> Bool {
        self == .denied || QuietWarning.shown(down: down, hidden: hidden)
    }
}
