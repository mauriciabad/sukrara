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

    static func of(isReady: Bool, link: LinkFacts) -> HomePage {
        guard isReady else { return .starting }
        return switch link.state {
        case .requested(let code): .waiting(name: link.name, code: code)
        case .declined, .revoked, .inviteUsed, .inviteExpired: .ended(link.state, name: link.name)
        case .none, .following: .glucose
        }
    }
}

/// The blocks between the card and the log, each with its way out. Only a choice of what to show: the alert rules
/// decided before what is active and what is quiet.
nonisolated enum HomeBlock: Equatable, Identifiable, Sendable {
    /// An alert rings: what helps, *Repeat Less*, *Mute*. `everyMin` = 0: it doesn't repeat.
    case alert(AlertKind, everyMin: Int, relaxed: Bool, quickCarbs: Bool)
    /// It is quiet because of what was logged.
    case treated(AlertKind, Treatment, until: Date, undo: LogChange?)
    /// This side is muted: by hand, or while glucose is on its way back (nil: no end of its own). Also while nothing of it
    /// rings, so that a mute never goes on unseen.
    case sideMuted(AlertKind, until: Date?)
    case muted(MuteAll)
    case noReadings(WhyFacts.State, canMute: Bool)
    case warmUp(until: Date?)
    /// iOS lets something through no more.
    case cantRing(notifications: Bool, alarms: Bool)
    /// This build has no glucose.
    case noLogic

    /// One block of a sort at a time: a low that gets treated turns its block into the other.
    var id: String {
        switch self {
        case .alert, .treated: "alert"
        case .sideMuted(let kind, _): "muted \(kind.side.rawValue)"
        case .muted: "muted"
        case .noReadings, .warmUp, .noLogic: "readings"
        case .cantRing: "phone"
        }
    }

    static func of(
        why: WhyFacts, alerts: AlertFacts, phone: PhoneFacts, treatments: [Treatment], oneTap: LogChange?,
        logsInOneTap: Bool, now: Date
    ) -> [HomeBlock] {
        if why.state == .noLogic { return [.noLogic] }
        var blocks: [HomeBlock] = []
        let muteAll = alerts.muteAll.flatMap { $0.isOver(at: now) ? nil : $0 }
        if let muteAll { blocks.append(.muted(muteAll)) }

        // the level before the trend: one alert block
        let active = alerts.active.filter { $0.kind != .noData }
            .min { $0.kind.group == .level && $1.kind.group != .level }
        if let kind = active?.kind, muteAll == nil {
            blocks.append(
                ringing(kind, alerts, treatments: treatments, oneTap: oneTap, logsInOneTap: logsInOneTap, now: now))
        }
        if muteAll == nil {
            for side in AlertSide.allCases where side != active?.kind.side {
                if let quiet = alerts.mutedByHand(side, at: now) { blocks.append(quiet) }
            }
        }

        switch why.state {
        case .live:
            if alerts.active.contains(where: { $0.kind == .noData }) {
                blocks.append(.noReadings(.live, canMute: canMuteNoReadings(alerts, muteAll, now)))
            }
        case .warmUp: blocks.append(.warmUp(until: why.until))
        case .noLogic: break
        case .sensorQuiet, .bluetoothOff, .sensorEnded, .wearerQuiet, .offline:
            blocks.append(.noReadings(why.state, canMute: canMuteNoReadings(alerts, muteAll, now)))
        }

        let off = (notifications: phone.notifications == .denied, alarms: phone.alarms == .denied)
        if alerts.rules.on, off.notifications || off.alarms {
            blocks.append(.cantRing(notifications: off.notifications, alarms: off.alarms))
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
                quickCarbs: kind.isLowSide && logsInOneTap)
        }
    }

    private static func canMuteNoReadings(_ alerts: AlertFacts, _ muteAll: MuteAll?, _ now: Date) -> Bool {
        muteAll == nil && alerts.rules[.noData].on && alerts.quiet(.noData, at: now) == nil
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
