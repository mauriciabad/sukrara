// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraTesting
import UserNotifications

// the iPhone app's tests compile this file too (apps/ios/Tests): the notifier is the same
#if PHONE
    @testable import PhoneModel
#else
    @testable import SukraraApp
#endif

/// Notification Center as the person has it: what is on screen, by its identifier. Using a button takes a notification away,
/// as macOS does; a restart of Sukrara takes none.
final class NotificationShade: NotificationPosting {
    private(set) var items: [String: UNNotificationContent] = [:]
    let timeSensitiveAllowed = true
    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) {
        items[request.identifier] = request.content
        done(nil)
    }
    func removeDelivered(ids: [String]) { for id in ids { items[id] = nil } }
}

/// The controller's way to the real notifier, noting what comes out of it.
final class AlertPost: AlertNotifying {
    var real: Notifier!
    var shade: NotificationShade!
    /// Now, on the clock that never jumps.
    var time: TimeInterval = 0
    var saw: [ScenarioSaw] = []
    /// Sukrara is opening: what was up is shown again.
    var opening = false
    /// The alerts are the wearer's.
    var mirrors = false
    /// The alert last posted per group, until it is taken away.
    private(set) var up: [AlertGroup: AlertFiring] = [:]
    private(set) var rangAt: [AlertGroup: TimeInterval] = [:]
    private var known: Set<String> = []
    /// The iPhone's: what iOS is given to ring by itself.
    var planned: ([RingAhead]) -> Void = { _ in }

    func plan(_ rings: [RingAhead]) {
        real.plan(rings)
        planned(rings)
    }

    /// iOS rang `f` by itself, as it was given it: it is on screen like any other.
    func rangByItself(_ f: AlertFiring, _ how: AlertRing) {
        up[f.kind.group] = f
        rangAt[f.kind.group] = time
        known.insert(f.id)
        saw.append(.rang(f.kind, id: f.id, treated: f.treated, escalated: false, how: how))
    }

    func wrong(_ what: String) { saw.append(.wrong(what)) }

    func post(_ f: AlertFiring, sound: Bool, category: String, escalated: Bool) {
        real.post(f, sound: sound, category: category, escalated: escalated)
        let group = f.kind.group
        guard let content = shade.items[AlertNotificationIDs.notificationID(group)] else {
            return wrong("\(f.kind.rawValue) wasn't posted")
        }
        let title = AlertText(language: .en).title(f, escalated: escalated)
        if content.title != title { wrong("\(title) says \(content.title)") }
        let rings = content.interruptionLevel != .passive
        if rings != sound || rings != (content.sound != nil) { wrong("\(title): rang \(rings), decided \(sound)") }
        let was = up[group]
        up[group] = f
        defer { known.insert(f.id) }
        if rings {
            rangAt[group] = time
            saw.append(
                .rang(
                    f.kind, id: f.id, treated: f.treated, escalated: escalated,
                    how: content.interruptionLevel == .timeSensitive ? .alarm : .notification))
        } else if opening || (was == nil && known.contains(f.id)) {
            // after a start, or once a glucose confirmed what the start had taken away
            saw.append(.resumed(f.kind, id: f.id))
        } else if !known.contains(f.id), !(mirrors && was?.kind == f.kind) {
            // (what is up takes the glucose of now, or looks late, as the wearer's newest: maybe a repeat that was skipped here)
            saw.append(.shown(f.kind, id: f.id, treated: f.treated))
        }
    }

    func clear(_ group: AlertGroup) {
        real.clear(group)
        guard let f = up.removeValue(forKey: group) else { return }
        saw.append(.gone(f.kind, id: f.id))
    }

    func postMuted(_ side: AlertSide, until: Date, category: String) {
        real.postMuted(side, until: until, category: category)
    }
    func removeMuted(_ side: AlertSide) { real.removeMuted(side) }
    func postTest(_ kind: AlertKind) { real.postTest(kind) }
    func monitoringStopped(_ reason: String?) { real.monitoringStopped(reason) }

    func log(_ line: String) {
        real.log(line)
        if let side = AlertSide.allCases.first(where: { AlertLog.back($0) == line }) { saw.append(.back(side)) }
        if let kind = AlertKind.allCases.first(where: { AlertLog.answered($0) == line }) {
            saw.append(.answered(kind))
        }
    }

    func postPump(_ kind: PumpAlertKind, cause: PumpAlarm, sound: Bool) {
        real.postPump(kind, cause: cause, sound: sound)
        let words = shade.items[AlertNotificationIDs.pumpNotificationID(kind)]?.title ?? "nothing"
        saw.append(sound ? .says(words) : opening ? .says("resume \(kind.rawValue)") : .pumpShown(words))
    }
    func clearPump(_ kind: PumpAlertKind) {
        real.clearPump(kind)
        saw.append(.says("clear \(kind.rawValue)"))
    }

    func postHighCheck(sound: Bool) {
        real.postHighCheck(sound: sound)
        saw.append(opening ? .says("resume set_check") : .asked(quiet: !sound))
    }
    func clearHighCheck() {
        real.clearHighCheck()
        saw.append(.says("clear set_check"))
    }

    func postSensorEnded(sure: Bool, sound: Bool) {
        real.postSensorEnded(sure: sure, sound: sound)
        let content = shade.items[AlertNotificationIDs.sensorEndedID]
        let rings = content.map { $0.interruptionLevel != .passive } ?? false
        saw.append(.says(rings ? "Sensor ended" : "resume sensor_ended"))
    }
    func clearSensorEnded() {
        real.clearSensorEnded()
        saw.append(.says("clear sensor_ended"))
    }
}
