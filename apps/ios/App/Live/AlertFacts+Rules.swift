// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

extension AlertFacts {
    /// What the rules decided, as the screens know it. `marks`: the live log; `recent`: the last readings,
    /// more than any source sends in the 5 min a fall is judged by.
    init(_ alerts: AlertController, marks: [GraphMark], recent: [Reading], shown: LastShown, now: Date) {
        self.init()
        let ui = alerts.ui
        rules = alerts.settings
        mirroring = alerts.mirroring
        settingsFromThem = alerts.settings.source == .wearer
        active = ui.active.values.compactMap { up in
            // one that still waits to ring (*Wait before alerting*) is nothing yet
            guard up.firedAt != nil || up.quiet != nil else { return nil }
            return Active(kind: up.kind, firedAt: up.firedAt ?? now)
        }
        .sorted { $0.kind.group.rawValue < $1.kind.group.rawValue }
        for quiet in ui.quiets {
            if quiet.relaxMin > 0 { relaxed[quiet.side] = quiet.relaxMin }
            switch quiet.quiet {
            case .treatment(let by, let at, let until):
                let what: Treatment.Kind = by == .carbs ? .carbs : .rapid
                quiets.append(Quiet(kind: quiet.kind, reason: .treatment(what, at: at, until: until)))
            case .fallingBack: quiets.append(Quiet(kind: quiet.kind, reason: .fallingBack))
            case .risingBack: quiets.append(Quiet(kind: quiet.kind, reason: .risingBack))
            case .sideMuted(let until): quiets += Self.muted(quiet.side, first: quiet.kind, until: until)
            case .allMuted, nil: break
            }
        }
        if mirroring {
            for (side, until) in alerts.mirroredSideMutes(at: now)
            where !quiets.contains(where: { $0.kind.side == side }) {
                quiets += Self.muted(side, first: side.mainKind, until: until)
            }
        }
        nightUntil = rules.on ? ui.nightUntil : nil
        muteAll = ui.muteAllUntil.map { $0 >= muteAllForever ? .untilTurnedOff : .until($0) }
        card =
            mirroring
            ? CardAlertsMapping.mirrored(
                recent: recent.map(GlucoseSample.init), settings: alerts.settings, marks: marks,
                sideMutes: alerts.mirroredSideMutes(at: now), muteAll: ui.muteAllUntil, now: now, shown: shown)
            : CardAlertsMapping.of(ui, settings: alerts.settings, marks: marks, now: now, shown: shown)
    }

    /// A mute is of a side: each of its kinds is quiet.
    private static func muted(_ side: AlertSide, first: AlertKind, until: Date) -> [Quiet] {
        ([first] + AlertKind.allCases.filter { $0.side == side && $0 != first })
            .map { Quiet(kind: $0, reason: .muted(until: until)) }
    }
}

nonisolated extension WhyFacts {
    /// What *No data* says of it (`AppModel.alertWhy` on the Mac): only the words, never when it rings.
    func inAlert(readsSensor: Bool) -> AlertText.Why? {
        func ends(_ at: Date?) -> AlertText.Why { .maintenance(ends: at.map { SukraraCore.Clock.time($0) }) }
        switch state {
        case .maintenance: return ends(until)
        case .otherVersion(let thisApp): return .update(thisApp: thisApp)
        case .wearerQuiet: return .wearer(from: "phone")
        case .sensorTaken: return .elsewhere(isSure: true)
        // what rings is always planned for a time when nothing has come since
        case .live, .sensorQuiet, .sensorSilent, .sensorElsewhere, .connecting:
            return isRefused ? .elsewhere(isSure: false) : readsSensor ? .silent : nil
        case .theirSource(let status):
            if status.st == "maintenance" {
                return ends(status.until.map { Date(timeIntervalSince1970: TimeInterval($0)) })
            }
            return WearerQuiet.source(status, heardAt: 0).alert.map { .wearer(from: $0) }
        default: return nil
        }
    }
}

extension AlertSettings {
    /// These rules, changed on a page that showed the followed person's (`shown`), as this iPhone's `own`: from the page comes
    /// what each device sets for itself, and one's own levels, repeats and hours stay.
    func keeping(_ own: AlertSettings, shown: AlertSettings) -> AlertSettings {
        guard let levels = WearerSettings(own) else { return own }
        var mine = mirroring(levels)
        mine.night = own.night
        let kinds = AlertKind.allCases
        // a night nobody set here isn't set by a change of something else
        guard night.isSet,
            kinds.contains(where: { Self.ownPart($0, of: night[$0], over: shown.night[$0]) != shown.night[$0] })
        else { return mine }
        mine.night = own.nightOrDay
        for kind in kinds { mine.night[kind] = Self.ownPart(kind, of: night[kind], over: mine.night[kind]) }
        mine.night.set = true
        return mine
    }

    /// `rule` with what each device sets for itself of `kind` as in `new`: how it rings, and all of no readings.
    private static func ownPart(_ kind: AlertKind, of new: AlertRule, over rule: AlertRule) -> AlertRule {
        guard mirroredKinds.contains(kind) else { return new }
        var rule = rule
        rule.alarm = new.alarm
        return rule
    }
}

extension WearerSettings {
    /// These alerts as a wearer's phone sends its own.
    init?(_ alerts: AlertSettings) {
        self.init(json: #"{"alerts":\#(String(decoding: alerts.encoded(), as: UTF8.self))}"#, wearer: nil)
    }
}
