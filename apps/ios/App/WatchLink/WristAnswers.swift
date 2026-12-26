// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
@preconcurrency import UserNotifications

/// An answer to an alert, from the watch, as Sukrara's own functions take it.
nonisolated enum WristAnswer: Equatable, Sendable {
    case mute(AlertSide, minutes: Int)
    case muteAll(MuteAll)
    case unmute(AlertSide)
    case unmuteAll
    case repeatLess(AlertSide)
    case repeatAsUsual(AlertSide)

    /// `what`, pressed at `at`, as it is done at `now`: a mute ends when it would have ended had it been done at once. nil = it can't be,
    /// or it would be over by now.
    init?(_ what: WatchAct.What, at: TimeInterval, now: TimeInterval) {
        guard let named = what.side else { return nil }
        let side = AlertSide(rawValue: named.rawValue)
        switch what {
        case .mute(_, let minutes):
            let end = min(at, now) + TimeInterval(minutes) * 60
            if let side {
                let left = Int(((end - now) / 60).rounded(.up))
                guard (1...Int(AlertLimits.longestMuteMin)).contains(minutes), left > 0 else { return nil }
                self = .mute(side, minutes: left)
            } else if minutes == 0 {
                self = .muteAll(.untilTurnedOff)
            } else {
                guard (1...Int(AlertLimits.longestMuteAllMin)).contains(minutes), end > now else { return nil }
                self = .muteAll(.until(Date(timeIntervalSince1970: end)))
            }
        case .unmute: self = side.map(Self.unmute) ?? .unmuteAll
        case .repeatLess:
            guard let side else { return nil }
            self = .repeatLess(side)
        case .repeatAsUsual:
            guard let side else { return nil }
            self = .repeatAsUsual(side)
        case .log, .edit, .delete, .undo, .heard: return nil
        }
    }

    /// The alerts it is about; nil = all.
    var side: AlertSide? {
        switch self {
        case .mute(let side, _), .unmute(let side), .repeatLess(let side), .repeatAsUsual(let side): side
        case .muteAll, .unmuteAll: nil
        }
    }

    /// Whether what `done` did still holds, so that taking it back means something.
    static func holds(_ done: WatchAct.What, _ bell: WatchBell, before: WatchBell?) -> Bool {
        guard let side = done.side else { return false }
        return switch done {
        case .mute: side == .all ? bell.all == before?.all : bell.side(side)?.quiet == before?.side(side)?.quiet
        case .repeatLess: bell.side(side)?.isLess == true
        case .repeatAsUsual: bell.side(side)?.isLess != true
        case .unmute, .log, .edit, .delete, .undo, .heard: false
        }
    }

    /// What takes `done` back; nil = nothing does (an *Unmute*: the mute's length was the person's).
    static func opposite(_ done: WatchAct.What) -> WatchAct.What? {
        switch done {
        case .mute(let side, _): .unmute(side)
        case .repeatLess(let side): .repeatAsUsual(side)
        case .repeatAsUsual(let side): .repeatLess(side)
        case .unmute, .log, .edit, .delete, .undo, .heard: nil
        }
    }
}

extension AppModel {
    /// The bell and the alerts' blocks do the same.
    func take(_ answer: WristAnswer) async -> Problem? {
        switch answer {
        case .mute(let side, let minutes): await mute(side, minutes: minutes)
        case .muteAll(let mute): await muteAll(mute)
        case .unmute(let side): await unmute(side)
        case .unmuteAll: await unmuteAll()
        case .repeatLess(let side): await repeatLess(side)
        case .repeatAsUsual(let side): await repeatAsUsual(side)
        }
    }

    /// When the person last answered the alerts of `side` (nil = all of them), here or on the watch; nil = not in the last day.
    func answered(_ side: AlertSide?) -> Date? {
        doors.history.pastAlerts?.lately(at: now).first { note in
            switch note.what {
            case .allMuted, .allUnmuted: true
            case .muted, .unmuted, .remindLess, .remindAsUsual: side == nil || note.kind?.side == side
            case .fired, .cleared, .back, .allBack, .escalated, .answered: false
            }
        }?.at
    }

    /// When *Repeat Less* of that side, or *Mute Alerts*, was last chosen, here or on the watch; nil = not in the last day, or another answer.
    func chosen(_ what: WatchAct.What) -> Date? {
        doors.history.pastAlerts?.lately(at: now).first { note in
            switch (what, note.what) {
            case (.repeatLess(let side), .remindLess): note.kind?.side.rawValue == side.rawValue
            case (.mute(.all, _), .allMuted): true
            default: false
            }
        }?.at
    }
}

nonisolated extension WatchBell {
    /// How `alerts` stand at `now`, for the watch.
    init(_ alerts: AlertFacts, whose: String?, now: Date) {
        self.init(at: now.timeIntervalSince1970, whose: whose, isOn: alerts.rules.on)
        lengths = AlertLimits.mutePresets
        allLengths = AlertLimits.muteAllPresets
        guard alerts.rules.on else { return }
        night = alerts.nightUntil?.timeIntervalSince1970
        all =
            switch alerts.muteAll {
            case .until(let end)? where end > now: .until(end.timeIntervalSince1970)
            case .untilTurnedOff?: .untilTurnedOff
            default: nil
            }
        let rules = alerts.rules.at(now, in: .current)
        sides = AlertSide.allCases.compactMap { side in
            guard let named = WatchAct.Side(rawValue: side.rawValue) else { return nil }
            let up = alerts.active.first { $0.kind.side == side }?.kind
            let less = alerts.relaxed[side]
            let kinds = AlertKind.allCases.filter { $0.side == side }
            let quiet = ([up].compactMap(\.self) + kinds).lazy.compactMap { alerts.quiet($0, at: now) }.first
            guard up != nil || less != nil || quiet != nil else { return nil }
            let kind = up ?? quiet?.kind ?? side.mainKind
            return Side(
                side: named, kind: kind.rawValue, isUp: up != nil, quiet: quiet.map { Side.Why($0.reason) },
                every: less ?? rules[kind].repeatMin, isLess: less != nil, canLess: less == nil && rules.canRelax(kind))
        }
    }

    @MainActor init(_ model: AppModel) {
        self.init(model.alerts, whose: WatchOffer.whose(model.glucose.history), now: model.now)
    }
}

nonisolated extension WatchBell.Side.Why {
    init(_ reason: AlertFacts.Quiet.Reason) {
        self =
            switch reason {
            case .muted(let end): .muted(until: end.timeIntervalSince1970)
            case .treatment(.carbs, _, let end): .afterCarbs(until: end.timeIntervalSince1970)
            case .treatment(_, _, let end): .afterInsulin(until: end.timeIntervalSince1970)
            case .fallingBack, .risingBack: .comingBack
            }
    }
}

extension PhoneCenter {
    /// The alert of `side` was answered on the watch: as with its notification's own buttons, whoever answers it has heard it, so its
    /// alarm ends. An alert of the other side that rang meanwhile rings on.
    func answeredOnWatch(_ side: AlertSide, by rules: AlertController) {
        // they first take what iOS rang meanwhile as rung: until then nobody here knows that this alarm rings
        rules.tick()
        showAgain(besides: side, by: rules)
        endRung(AlertNotificationIDs.notificationID(side.mainKind.group), of: side)
        // one that hasn't sounded yet was heard by nobody
        alarmAnswered(of: side, onlyIfHeard: true)
    }
}

/// What the alerts' notifications carry for the watch (`WristAlert`), made once for each reading: a plan has dozens of them, and an alert
/// waits for nothing here. `card` = what stands now; nil = nobody's glucose.
final class WristNotes {
    private let isThere: () -> Bool
    private let card: () -> WristAlert?
    private var made: (of: WristAlert, bytes: Data?)?

    /// `isThere`: Sukrara is on a watch that is paired with this iPhone, by iOS's last word. Without one an alert carries nothing.
    init(isThere: @escaping () -> Bool, card: @escaping () -> WristAlert?) {
        (self.isThere, self.card) = (isThere, card)
    }

    func info(for firing: AlertFiring) -> [String: Any] {
        guard isThere() else { return [:] }
        var info: [String: Any] = [WristAlert.kindKey: firing.kind.rawValue]
        if let bytes = bytes() { info[WristAlert.key] = bytes }
        return info
    }

    private func bytes() -> Data? {
        guard let card = card() else { return nil }
        // the moment it is asked for isn't news
        var key = card
        (key.card.writtenAt, key.card.data.now) = (0, 0)
        if let made, made.of == key { return made.bytes }
        let bytes = try? card.packed()
        made = (key, bytes)
        return bytes
    }
}

extension UNNotificationRequest {
    /// The same without what it carries for the watch; nil = it carries nothing.
    var withoutWrist: UNNotificationRequest? {
        guard content.userInfo[WristAlert.key] != nil,
            let plain = content.mutableCopy() as? UNMutableNotificationContent
        else { return nil }
        plain.userInfo[WristAlert.key] = nil
        return UNNotificationRequest(identifier: identifier, content: plain, trigger: trigger)
    }
}

extension LiveLogic {
    /// The card of the last hours, as an alert that rings in this very turn sees it.
    func wristAlert(_ glucose: GlucoseFacts, inOneTap: Bool) -> WristAlert? {
        guard let newest = readings.graph.last else { return nil }
        let from = newest.t - TimeInterval(WristAlert.hours) * 3600 - 300
        let start = readings.graph.lastIndex { $0.t < from }.map { $0 + 1 } ?? 0
        let now = clock.now.timeIntervalSince1970
        return WristAlert(
            card: WidgetSnapshot(
                writtenAt: now, data: CardData(readings: Array(readings.graph[start...]), now: now),
                config: look.config,
                unit: look.unit, name: glucose.whose == .theirs ? glucose.name : nil),
            whose: WatchOffer.whose(glucose.history), inOneTap: inOneTap)
    }
}
