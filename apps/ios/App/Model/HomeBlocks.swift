// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// What home is now, before any of its parts.
nonisolated enum HomePage: Equatable, Sendable {
    case starting
    /// Asked to follow someone who hasn't answered yet.
    case waiting(name: String?, code: String?)
    /// Following ended, or never began.
    case ended(LinkFacts.State, name: String?)
    case glucose

    static func of(isReady: Bool, link: LinkFacts, source: SourceFacts = SourceFacts()) -> HomePage {
        guard isReady else { return .starting }
        // a request beside another source: its glucose goes on, and Settings › Source has the request
        if let kind = source.kind, kind != .sukrara { return .glucose }
        return switch link.state {
        case .requested(let code): .waiting(name: link.name, code: code)
        case .declined, .revoked, .inviteUsed, .inviteExpired, .broken: .ended(link.state, name: link.name)
        case .none, .following: .glucose
        }
    }
}

/// *15g carbs* and *20g carbs* of a low's block.
nonisolated enum QuickCarbs: Equatable, Sendable {
    /// Not a low, or not the wearer's phone.
    case none
    case offered
    /// Just logged with one of them, and the alert goes on: the same carbs aren't offered as if nothing had happened.
    case logged(LogChange)
}

/// The blocks between the card and the log, each with its way out. Only a choice of what to show: the alert rules
/// decided before what is active and what is quiet.
nonisolated enum HomeBlock: Equatable, Identifiable, Sendable {
    /// An alert rings: what helps, *Repeat Less*, *Mute*. `everyMin` = 0: it doesn't repeat.
    case alert(AlertKind, everyMin: Int, relaxed: Bool, quickCarbs: QuickCarbs)
    /// It is quiet because of what was logged.
    case treated(AlertKind, Treatment, until: Date, undo: LogChange?)
    /// This side is muted: by hand, or while glucose is on its way back (nil: no end of its own). Also while nothing of it
    /// rings, so that a mute never goes on unseen.
    case sideMuted(AlertKind, until: Date?)
    case muted(MuteAll)
    /// Turned off in Settings › Alerts, for good: nothing rings.
    case alertsOff
    /// `isFirst`: the sensor was scanned and has given none yet.
    case noReadings(WhyFacts.State, canMute: Bool, isFirst: Bool = false)
    case warmUp(until: Date?)
    /// No sensor is paired: it was forgotten here.
    case noSensor
    /// iOS lets something through no more.
    /// `asks`: iOS hasn't asked yet, so the way isn't its Settings.
    case cantRing(notifications: Bool, alarms: Bool, asks: Bool)
    /// This build has no glucose.
    case noLogic

    /// What its buttons do. When it changes, others take their place under the finger (`IgnoresSecondTap`).
    var buttons: String {
        switch self {
        case .alert(let kind, _, let relaxed, let carbs):
            let quick =
                switch carbs {
                case .none: "none"
                case .offered: "offered"
                case .logged(let change): change.id.uuidString
                }
            return "alert \(kind.side.rawValue) \(relaxed) \(quick)"
        case .treated(let kind, _, _, let undo): return "treated \(kind.side.rawValue) \(undo?.id.uuidString ?? "")"
        case .noReadings(let state, let canMute, _): return "readings \(state) \(canMute)"
        case .cantRing(let notifications, _, _): return "phone \(notifications)"
        case .sideMuted, .muted, .alertsOff, .warmUp, .noSensor, .noLogic: return id
        }
    }

    /// The one-tap carbs whose *Undo* this block has.
    var undo: LogChange? {
        switch self {
        case .treated(_, _, _, let undo): undo
        case .alert(_, _, _, .logged(let change)): change
        case .alert, .sideMuted, .muted, .alertsOff, .noReadings, .warmUp, .noSensor, .cantRing, .noLogic: nil
        }
    }

    /// One block of a sort at a time: a low that gets treated turns its block into the other.
    var id: String {
        switch self {
        case .alert, .treated: "alert"
        case .sideMuted(let kind, _): "muted \(kind.side.rawValue)"
        case .muted, .alertsOff: "muted"
        case .noReadings, .warmUp, .noSensor, .noLogic: "readings"
        case .cantRing: "phone"
        }
    }

    static func of(
        why: WhyFacts, alerts: AlertFacts, phone: PhoneFacts, source: SourceFacts, treatments: [Treatment],
        oneTap: LogChange?, logsInOneTap: Bool, now: Date
    ) -> [HomeBlock] {
        if why.state == .noLogic { return [.noLogic] }
        if source.lacksSensor { return [.noSensor] }
        // at night an alert repeats by the night's rule
        var alerts = alerts
        alerts.rules = alerts.rules.at(now, in: .current)
        var blocks: [HomeBlock] = []
        let muteAll = alerts.muteAll.flatMap { $0.isOver(at: now) ? nil : $0 }
        // off, no mute matters: ending one would bring nothing back
        if !alerts.rules.on { blocks.append(.alertsOff) } else if let muteAll { blocks.append(.muted(muteAll)) }

        // the level before the trend: one alert block
        let active = alerts.active.filter { $0.kind != .noData }
            .min { $0.kind.group == .level && $1.kind.group != .level }
        let isHeard = alerts.rules.on && muteAll == nil
        if let kind = active?.kind, isHeard {
            blocks.append(
                ringing(kind, alerts, treatments: treatments, oneTap: oneTap, logsInOneTap: logsInOneTap, now: now))
        }
        if isHeard {
            for side in AlertSide.allCases where side != active?.kind.side {
                if let quiet = alerts.mutedByHand(side, at: now) { blocks.append(quiet) }
            }
        }

        // refused, nothing else about the readings helps: not that Bluetooth is off, nor *No Readings*
        let refused = source.readsSensor && phone.bluetooth == .denied
        let state = refused ? .bluetoothRefused : why.state(at: now)
        switch state {
        case .live:
            if alerts.active.contains(where: { $0.kind == .noData }) {
                blocks.append(.noReadings(.live, canMute: canMuteNoReadings(alerts, muteAll, now)))
            }
        case .warmUp: blocks.append(.warmUp(until: why.until))
        case .noLogic: break
        case .bluetoothRefused:
            blocks.append(
                .noReadings(
                    .bluetoothRefused, canMute: canMuteNoReadings(alerts, muteAll, now), isFirst: why.isFirst))
        case .otherSensor(let sensor) where sensor.state.isOnItsWay:
            blocks.append(.noReadings(state, canMute: false, isFirst: why.isFirst))
        // nothing rings for want of readings so soon after the scan
        case .connecting(let link) where !link.isLate:
            blocks.append(.noReadings(state, canMute: false, isFirst: true))
        case .connecting, .sensorQuiet, .sensorSilent, .sensorElsewhere, .sensorTaken, .bluetoothOff, .sensorEnded,
            .wearerQuiet,
            .offline, .maintenance,
            .account, .theirSource, .otherVersion, .otherSensor:
            blocks.append(
                .noReadings(state, canMute: canMuteNoReadings(alerts, muteAll, now), isFirst: why.isFirst))
        }

        let off = (notifications: phone.notifications == .denied, alarms: phone.alarms == .denied)
        if alerts.rules.on, off.notifications || off.alarms || phone.isUnasked {
            blocks.append(.cantRing(notifications: off.notifications, alarms: off.alarms, asks: phone.isUnasked))
        }
        return blocks
    }

    private static func ringing(
        _ kind: AlertKind, _ alerts: AlertFacts, treatments: [Treatment], oneTap: LogChange?, logsInOneTap: Bool,
        now: Date
    ) -> HomeBlock {
        switch alerts.quiet(kind, at: now)?.reason {
        case .treatment(let what, let at, let until):
            // the entry the rules named; without it (another device deleted it) only the mute is left to say
            guard let entry = treatments.first(where: { $0.k == what && $0.t == Int64(at.timeIntervalSince1970) })
            else { return .sideMuted(kind, until: until) }
            let mine = oneTap.flatMap { $0.entries.contains { $0.id == entry.id } ? $0 : nil }
            return .treated(kind, entry, until: until, undo: mine)
        case .muted(let until): return .sideMuted(kind, until: until)
        case .fallingBack, .risingBack: return .sideMuted(kind, until: nil)
        case nil:
            let less = alerts.relaxed[kind.side]
            return .alert(
                kind, everyMin: less ?? alerts.rules[kind].repeatMin, relaxed: less != nil,
                quickCarbs: kind.isLowSide && logsInOneTap ? quickCarbs(oneTap, alerts.rules, now) : .none)
        }
    }

    /// Carbs need a quarter of an hour to work: until then what was just logged stands in the buttons' place. Sooner when
    /// the person has lows quiet for less, for then the alert is back for more.
    private static func quickCarbs(_ oneTap: LogChange?, _ rules: AlertSettings, _ now: Date) -> QuickCarbs {
        guard let oneTap, let at = oneTap.entries.map(\.t).max() else { return .offered }
        let minutes = min(15, rules.muteAfterCarbs.min)
        return now.timeIntervalSince1970 - TimeInterval(at) < minutes * 60 ? .logged(oneTap) : .offered
    }

    private static func canMuteNoReadings(_ alerts: AlertFacts, _ muteAll: MuteAll?, _ now: Date) -> Bool {
        muteAll == nil && alerts.rules.on && alerts.rules[.noData].on && alerts.quiet(.noData, at: now) == nil
    }
}

nonisolated extension AlertFacts {
    /// The block of a side muted by hand that has nothing ringing.
    func mutedByHand(_ side: AlertSide, at now: Date) -> HomeBlock? {
        for quiet in quiets where quiet.kind.side == side {
            if case .muted(let until) = quiet.reason, until > now { return .sideMuted(quiet.kind, until: until) }
        }
        return nil
    }

    /// Why `kind` is quiet at `now`; nil = it isn't. A mute that ran out quiets nothing, whatever still says so.
    func quiet(_ kind: AlertKind, at now: Date) -> Quiet? {
        quiets.first { quiet in
            guard quiet.kind == kind else { return false }
            return switch quiet.reason {
            case .treatment(_, _, let until), .muted(let until): until > now
            case .fallingBack, .risingBack: true
            }
        }
    }
}
