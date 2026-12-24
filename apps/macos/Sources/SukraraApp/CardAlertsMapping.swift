// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// The alert engine's state as the card's decision (`CardAlerts`): the badge under the value, each treatment's quiet
/// end (the chart's mute lines) and the last-treatment slot. Everything comes from the engine's state and the rules it
/// runs, so the card and the alerts can't disagree.
enum CardAlertsMapping {
    /// `settings` = the rules the engine runs (nil = no alert engine in this run: no mute lines, the slot shows the
    /// newest treatment without a mute). `marks` = the live (not deleted) treatments.
    static func of(
        _ ui: AlertUIState, settings: AlertSettings? = nil, marks: [GraphMark] = [], now: Date,
        shown: LastShown = LastShown()
    ) -> CardAlerts {
        var ends: [String: TimeInterval] = [:]
        if let settings {
            for m in marks { if let e = muteEnd(m, settings, lifted: ui.lifted) { ends[m.id] = e } }
        }
        let status = status(ui, marks: marks, now: now)
        let last = lastTreatment(marks, status: status, now: now.timeIntervalSince1970, shown: shown) { ends[$0.id] }
        var card = CardAlerts(status: status, last: last, muteEnds: ends)
        card.byTrend = status == ui.active[.level].flatMap { trend($0, now) }
        return card
    }

    /// The badge: what quiets the level alert (a treatment → Taken with its time left; Mute of the side / Mute all →
    /// paused; falling / rising back into range → paused for the minutes it needs), else Needed; Mute all in range → muted.
    static func status(_ ui: AlertUIState, marks: [GraphMark], now: Date) -> AlertStatus {
        let all = ui.muteAllUntil.map { min($0.timeIntervalSince1970, AlertStatus.never) }
        guard let level = ui.active[.level] else { return all.map { .muted(until: $0) } ?? .none }
        let side: AlertStatus.Side = level.kind.isLowSide ? .low : .high
        switch level.quiet {
        case .treatment(let kind, let at, let until)?:
            let k = kind == .carbs ? Treatment.Kind.carbs.rawValue : Treatment.Kind.rapid.rawValue
            let at = at.timeIntervalSince1970
            // the entry the engine counted (logged at `at`); without it on the chart the pill still says how long
            if let m = marks.filter({ $0.k == k && abs($0.t - at) < 1 }).last {
                return .taken(side, treatment: m, until: until.timeIntervalSince1970)
            }
            return .paused(side, until: until.timeIntervalSince1970)
        case .sideMuted(let until)?:
            return .paused(side, until: until.timeIntervalSince1970)
        case .allMuted(let until)?:
            return .paused(side, until: min(until.timeIntervalSince1970, AlertStatus.never))
        case .fallingBack?, .risingBack?, nil:
            // the engine names the trend before a Mute that runs too: the pill counts the Mute, as the line does
            let muted = ui.quiets.lazy.compactMap { q -> TimeInterval? in
                guard q.side == level.kind.side, case .sideMuted(let until)? = q.quiet else { return nil }
                return until.timeIntervalSince1970
            }.first
            if let until = [muted, all].compactMap({ $0 }).max() { return .paused(side, until: until) }
            return trend(level, now) ?? .needed(side)
        }
    }

    /// Paused for the minutes the trend that keeps `level` quiet still needs, counted from its newest reading.
    private static func trend(_ level: AlertUIState.Active, _ now: Date) -> AlertStatus? {
        switch level.quiet {
        case .fallingBack(let minutes)?, .risingBack(let minutes)?:
            back(level.kind.isLowSide ? .low : .high, in: minutes, from: level.trendAt ?? now)
        default: nil
        }
    }

    private static func back(_ side: AlertStatus.Side, in minutes: Int, from reading: Date) -> AlertStatus {
        .paused(side, until: reading.timeIntervalSince1970 + TimeInterval(minutes * 60))
    }

    /// Paused for the minutes a high that falls back into range still needs, by the readings alone (`mirroredStatus`).
    private static func fall(
        _ kind: AlertKind, _ recent: [GlucoseSample], _ settings: AlertSettings, _ now: Date
    ) -> AlertStatus? {
        guard let newest = recent.last,
            let minutes = AlertEngine.fallingBackMinutes(kind, recent, settings, at: now)
        else { return nil }
        return back(.high, in: minutes, from: newest.at)
    }

    /// The card's decision while this Mac mirrors the wearer's alerts: `mirroredStatus`, the mute lines of the rules in
    /// use and the slot from that status. `recent` = the readings of the last minutes, oldest first.
    static func mirrored(
        recent: [GlucoseSample], settings: AlertSettings, marks: [GraphMark], sideMutes: [AlertSide: Date],
        muteAll: Date?, now: Date, shown: LastShown = LastShown()
    ) -> CardAlerts {
        var card = of(.idle, settings: settings, marks: marks, now: now, shown: shown)
        card.status = mirroredStatus(
            recent: recent, settings: settings, marks: marks, sideMutes: sideMutes, muteAll: muteAll, now: now)
        let level = AlertEngine.level(of: recent.last, settings, at: now)
        card.byTrend = card.status == level.flatMap { fall($0, recent, settings, now) }
        card.last = lastTreatment(marks, status: card.status, now: now.timeIntervalSince1970, shown: shown) {
            card.muteEnds[$0.id]
        }
        return card
    }

    /// The badge while this Mac mirrors the wearer's alerts (its engine then runs only no data, so it has no level
    /// episode): the same rules over the readings and the rules in use (the wearer's): a covering treatment → Taken;
    /// this Mac's Mute of the side or Mute all → paused; a high falling back into range → paused; else Needed; in range
    /// with Mute all → muted.
    static func mirroredStatus(
        recent: [GlucoseSample], settings: AlertSettings, marks: [GraphMark], sideMutes: [AlertSide: Date],
        muteAll: Date?, now: Date
    ) -> AlertStatus {
        let t = now.timeIntervalSince1970
        let all = muteAll.map { min($0.timeIntervalSince1970, AlertStatus.never) }
        guard let kind = AlertEngine.level(of: recent.last, settings, at: now) else {
            return all.map { .muted(until: $0) } ?? .none
        }
        let side: AlertStatus.Side = kind.isLowSide ? .low : .high
        if let by = settings.quietedBy(kind) {
            let k = by == .carbs ? Treatment.Kind.carbs.rawValue : Treatment.Kind.rapid.rawValue
            let cover = marks.filter { $0.k == k && $0.t <= t }
                .compactMap { m in muteEnd(m, settings).map { (m, $0) } }
                .filter { $0.1 > t }
                .max { $0.0.t < $1.0.t }
            if let cover { return .taken(side, treatment: cover.0, until: cover.1) }
        }
        let paused = max(sideMutes[kind.side].map(\.timeIntervalSince1970) ?? 0, all ?? 0)
        if paused > t { return .paused(side, until: paused) }
        // never *Take insulin* while a high already falls back (#388): the wearer's alert is quiet then
        return fall(kind, recent, settings, now) ?? .needed(side)
    }

    /// When `m`'s quiet window ends, or nil when its kind quiets nothing (the rule is off, long-acting, a note).
    /// `lifted`: the engine's *Alert me anyway* per side (`AlertUIState.lifted`): an entry logged up to then stops
    /// quieting at that moment, as in the engine (insulin answers the high side, carbs the low one).
    static func muteEnd(_ m: GraphMark, _ s: AlertSettings, lifted: [AlertSide: Date] = [:]) -> TimeInterval? {
        let end: TimeInterval
        let side: AlertSide
        switch m.k {
        case Treatment.Kind.rapid.rawValue where s.muteAfterInsulin.on:
            (end, side) = (m.t + s.quietDuration(.rapidInsulin), .high)
        case Treatment.Kind.carbs.rawValue where s.muteAfterCarbs.on:
            (end, side) = (m.t + s.quietDuration(.carbs), .low)
        default: return nil
        }
        guard let l = lifted[side]?.timeIntervalSince1970, m.t <= l else { return end }
        return min(end, l)
    }

    /// How long an entry stays in the last-treatment slot: rapid insulin the person's hours (4 h), carbs 3 min per gram, at
    /// least 30 min and at most theirs (3 h); long-acting and notes never.
    static func keep(_ m: GraphMark, _ shown: LastShown = LastShown()) -> TimeInterval? {
        switch m.k {
        case Treatment.Kind.rapid.rawValue: shown.rapid
        case Treatment.Kind.carbs.rawValue: min(max(m.a * 180, 30 * 60), max(30 * 60, shown.carbs))
        default: nil
        }
    }

    /// The slot's entry: rapid insulin whose quiet still runs, for as long as the person shows it (`shown`), else the treatment quieting the current alert, else the
    /// newest rapid / carbs entry still kept (insulin wins a tie in the same minute); nil = nothing recent.
    /// Running insulin carries the newest kept carbs along.
    static func lastTreatment(
        _ marks: [GraphMark], status: AlertStatus, now: TimeInterval, shown: LastShown = LastShown(),
        muteEnd: (GraphMark) -> TimeInterval?
    ) -> LastTreatment.Info? {
        let rapid = Treatment.Kind.rapid.rawValue, carbsKind = Treatment.Kind.carbs.rawValue
        let live = marks.filter { $0.t <= now }
        func kept(_ m: GraphMark) -> Bool { keep(m, shown).map { now - m.t < $0 } == true }
        let tr: GraphMark
        if let r = live.filter({ $0.k == rapid && (muteEnd($0) ?? 0) > now && kept($0) }).max(by: { $0.t < $1.t }) {
            tr = r
        } else if case .taken(_, let t, _) = status {
            tr = t
        } else {
            func key(_ m: GraphMark) -> (Int, Int) { (Int((m.t / 60).rounded(.down)), m.k == rapid ? 1 : 0) }
            guard let t = live.filter(kept).max(by: { key($0) < key($1) }) else { return nil }
            tr = t
        }
        let until = muteEnd(tr)
        var carbs: LastTreatment.Companion?
        if tr.k == rapid, (until ?? 0) > now,
            let c = live.filter({ $0.k == carbsKind && kept($0) }).max(by: { $0.t < $1.t })
        {
            carbs = LastTreatment.Companion(tr: c, until: muteEnd(c))
        }
        return LastTreatment.Info(tr: tr, until: until, carbs: carbs)
    }

    /// The live treatments as the chart's marks, oldest first (a *Set changed* is the site badge's, never a mark).
    static func marks(_ treatments: [Treatment]) -> [GraphMark] {
        treatments.filter { !$0.del && $0.k != .site }.map {
            GraphMark(t: TimeInterval($0.t), k: $0.k.rawValue, a: $0.a, n: $0.n, id: $0.id)
        }.sorted { $0.t < $1.t }
    }
}
