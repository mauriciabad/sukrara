// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The active-insulin shape's body (Settings › Pump › Shape, not mirrored): the same states and layers, only the
/// outline differs (docs/50 "The active-insulin shape"; Android `PumpShapeKind`).
public enum PumpShapeKind: String, CaseIterable, Sendable, Codable {
    case drop, cookie
}

/// What the card's active-insulin shape shows: the renderer's pump input, decided by the caller from the pump model
/// (`PumpCard.of`, SukraraCore `Pump/`), so the renderer reads no store (docs/54 G1; Android `PumpCard` the same).
public struct PumpCard: Sendable, Equatable, Codable {
    /// A bolus going in: delivered of programmed (units), or only the share given (`percent`, 0–100: AAPS's progress).
    public struct Bolus: Sendable, Equatable, Codable {
        public var delivered: Double
        public var programmed: Double
        public var percent: Double?
        public init(delivered: Double, programmed: Double, percent: Double? = nil) {
            self.delivered = delivered
            self.programmed = programmed
            self.percent = percent
        }

        /// The ring's share: the percent said, else delivered of programmed.
        public var share: Double { percent.map { $0 / 100 } ?? delivered / max(programmed, 0.01) }
    }

    /// An extended bolus's slow part still going in: its end and its whole length (epoch s, s), and its units (nil =
    /// unknown): what is still to come is the share of them its time left says.
    public struct Extended: Sendable, Equatable, Codable {
        public var end: Int64
        public var length: Int64
        public var units: Double?
        public init(end: Int64, length: Int64, units: Double? = nil) {
            self.end = end
            self.length = length
            self.units = units
        }
    }

    /// The card with only the statuses she wants beside the glucose (`on`, `pump.statusMetrics`): the others take no slot
    /// and the shape doesn't wear them. Insulin stopped always stays, and so does `flow`: whatever is hidden, the shape
    /// never shows insulin going in while it isn't (PumpCard.kt `showing`).
    func showing(_ on: Set<OverrideKind>) -> PumpCard {
        var p = self
        p.states = states.filter { on.contains($0.kind) || $0.kind == .stopped || $0.kind == .pauseOver }
        if !on.contains(.bolus) { p.bolus = nil }
        if !on.contains(.extended) { p.extended = nil }
        return p
    }

    /// A state that takes a header slot (`PumpOverride`): since when, its set end (an end: a ring; none: a square), and
    /// a mode's own words: its `name` as her system says it ("Temp Target", "Boost"), its `target` (mg/dL) and its
    /// `percent` of normal insulin (70, 135).
    public struct State: Sendable, Equatable, Codable {
        public var kind: OverrideKind
        public var since: Int64?
        public var end: Int64?
        public var name: String?
        public var target: Double?
        public var percent: Double?
        public init(
            _ kind: OverrideKind, since: Int64? = nil, end: Int64? = nil, name: String? = nil, target: Double? = nil,
            percent: Double? = nil
        ) {
            self.kind = kind
            self.since = since
            self.end = end
            self.name = name
            self.target = target
            self.percent = percent
        }
    }

    /// A part she looks after, as the badge stack shows it (docs/50 "Badges and parts"; `PumpBadges` decides the text,
    /// the colour and the order): the set or pod's whole days left (day 0 = the day it went in), insulin left and its
    /// time, a battery's level and time; `alarm` = the pump's own level for it (its low / empty / expired alarm).
    public struct Part: Sendable, Equatable, Codable {
        public var kind: PartKind
        /// The site's icon: set D or Pod A.
        public var look: SiteLook?
        /// The site's whole days left ("3d" … "0d" … "−1d").
        public var days: Int?
        /// Insulin left (units) or only a floor the source says (">50u").
        public var units: Double?
        public var atLeast: Double?
        /// A battery's level (%), charging.
        public var pct: Double?
        public var charging: Bool
        /// Time left (s): insulin's supply or own life, a battery's drop; nil = not known.
        public var leftS: Int64?
        public var alarm: CareLevel?
        public init(
            kind: PartKind, look: SiteLook? = nil, days: Int? = nil, units: Double? = nil, atLeast: Double? = nil,
            pct: Double? = nil, charging: Bool = false, leftS: Int64? = nil, alarm: CareLevel? = nil
        ) {
            self.kind = kind
            self.look = look
            self.days = days
            self.units = units
            self.atLeast = atLeast
            self.pct = pct
            self.charging = charging
            self.leftS = leftS
            self.alarm = alarm
        }
    }

    /// The pump data's own time (its active insulin's), epoch s: struck separately from glucose.
    public var t: Int64
    /// The pump's own active insulin (a minus only when the source sends one); nil = no data.
    public var iob: Double?
    /// false = the source sends no active insulin (iLet): no shape, the rings take the places.
    public var sendsIob: Bool
    /// What goes in now, u/h (`PumpRate.now`); nil = no live rate (the neutral form, no rate line).
    public var rate: Double?
    public var flow: PumpFlow
    /// Her usual automatic delivery, u/h (`PumpUsual.uh`); nil under a day of data.
    public var usual: Double?
    /// Her typical daily peak of active insulin (`PumpPeak.typical`): the fill's scale.
    public var peak: Double
    public var bolus: Bolus?
    public var extended: Extended?
    /// The states that take a header slot, most important first (`PumpOverrides.active`), with their times and the
    /// mode's own words (`PumpSlots` draws them).
    public var states: [State]
    /// The kinds of `states`, most important first.
    public var overrides: [OverrideKind] { states.map(\.kind) }
    /// The pump's alarm while not cleared (the action pills, `StatusBadge.pump`).
    public var alarm: AlarmKind?
    /// The age (s) from which the data is old: struck, "22m ago" (`PumpFresh.staleAfterS`: the source's cadence).
    public var stale: Int64
    /// The age (s) from which it is lost: the shape says "no data" (`PumpFresh.lostAfterS`).
    public var lost: Int64
    /// What the chart draws under its plot (`PumpChart`: the stored active insulin, the floor line); nil = none.
    public var chart: PumpChart?
    /// The automation level the source said (nil = it says none) and its own time (nil = `t`): while it is automatic,
    /// unsaid, unknown or old, the pump corrects highs itself or may, so the card hides *Take insulin* (`StatusBadge.card`).
    public var automation: Automation?
    public var automationT: Int64?
    /// The parts she looks after (the badge stack over the sensor badge, `PumpBadges`).
    public var parts: [Part]
    /// Active insulin's own time when it came after the rest (nil = `t`): `numberT`.
    public var iobT: Int64?

    /// Active insulin's own time: `iobT` when it is newer than the rest (`t`), else `t`. It alone decides whether the
    /// number is struck, gone or said old; the rate, the states and the bolus are live only by `t`. Last heard paused or
    /// stopped, the number never stands alone as fresh: it ages with the pause, so an old pause is never just left out.
    public var numberT: Int64 {
        switch flow {
        case .flowing, .holding: max(t, iobT ?? t)
        case .paused, .pauseOver, .stopped: t
        }
    }

    public init(
        t: Int64, iob: Double?, sendsIob: Bool = true, rate: Double?, flow: PumpFlow = .flowing, usual: Double? = nil,
        peak: Double = PumpPeak.untilWeek, bolus: Bolus? = nil, extended: Extended? = nil,
        states: [State] = [], alarm: AlarmKind? = nil, stale: Int64 = PumpFresh.floorS, lost: Int64 = PumpFresh.lostS,
        chart: PumpChart? = nil, automation: Automation? = nil, automationT: Int64? = nil, parts: [Part] = [],
        iobT: Int64? = nil
    ) {
        self.t = t
        self.iob = iob
        self.sendsIob = sendsIob
        self.rate = rate
        self.flow = flow
        self.usual = usual
        self.peak = peak
        self.bolus = bolus
        self.extended = extended
        self.states = states
        self.alarm = alarm
        self.stale = stale
        self.lost = lost
        self.chart = chart
        self.automation = automation
        self.automationT = automationT
        self.parts = parts
        self.iobT = iobT
    }

    /// The card's pump input from the pump hub's state at `now` (`PumpState.now`: the rate and flow, her usual, her
    /// typical peak, the overrides, the bolus now, the source's freshness, the parts); nil = no pump source, or nothing
    /// heard yet. `boluses` = her boluses (time, units) of the last 7 days: insulin's time left counts them in her
    /// average daily dose; `sites` = her *Set changed* entries (the site's clock, `PumpSets.site`).
    public static func of(
        _ state: PumpState, now: Int64, params: PumpParams = PumpParams(), boluses: [(t: Int64, units: Double)] = [],
        sites: [SiteEntry] = []
    ) -> PumpCard? {
        guard let src = state.source, let st = state.status, let n = state.now(now, params: params) else { return nil }
        let b = n.bolus
        let bolus: Bolus? =
            switch b?.phase {
            // a bolus with neither its dose nor its share (a follower of AAPS's: the wire carries no share) draws no ring
            case .starting, .delivering:
                b.flatMap { (x: PumpBolus) -> Bolus? in
                    if x.programmed == nil && x.percent == nil { return nil }
                    return Bolus(
                        delivered: x.delivered ?? 0, programmed: x.programmed ?? 0,
                        percent: x.programmed == nil ? x.percent : nil)
                }
            default: nil
            }
        // a dual wave's slow part hasn't started: its whole length to come, from its end when the source says it
        let slow: Int64? = b.flatMap { x in
            (x.extUnits ?? 0) > 0 && (x.extMinutes ?? 0) > 0 ? Int64(x.extMinutes!) * 60 : nil
        }
        var extended: Extended? = nil
        if let b, let slow {
            switch b.phase {
            case .extended: extended = b.end.map { Extended(end: $0, length: slow, units: b.extUnits) }
            case .starting, .delivering: extended = Extended(end: b.end ?? now + slow, length: slow, units: b.extUnits)
            default: break
            }
        }
        let stale = PumpFresh.staleAfterS(everyS: src.everyS, delayS: src.delayS)
        return PumpCard(
            t: st.t, iob: n.iob?.units, sendsIob: src.caps.sendsIob, rate: n.rate.uh, flow: n.rate.flow,
            usual: n.usual, peak: n.peak, bolus: bolus, extended: extended,
            states: n.overrides.map { Self.state($0, modes: n.modes, automation: st.automation?.name) },
            alarm: n.alarm?.kind, stale: stale, lost: PumpFresh.lostAfterS(stale),
            chart: PumpFloor.chart(state, now: now), automation: st.automation?.state, automationT: st.automation?.t,
            parts: parts(state, now: now, params: params, boluses: boluses, sites: sites))
    }

    /// The next moment after `now` a card of `card` changes by itself without new pump data (Android
    /// `PumpCard.nextChangeAt`): the data turning old (struck, "22m ago") and then lost ("no data"), a state reaching its
    /// set end while the data is fresh (a pause turning into *Pause over*, a mode ending), an extended bolus's end. The
    /// widget's timeline carries these moments (`WidgetTimeline`), so it strikes old pump data by its own age; nil =
    /// nothing will change.
    public static func nextChangeAt(_ card: PumpCard?, now: Int64) -> Int64? {
        guard let card else { return nil }
        let old = card.t + card.stale
        var times = [old, card.numberT + card.stale, card.numberT + card.lost]
        // a state shows only while the data is fresh: an end after that changes nothing drawn
        times += card.states.compactMap { s in s.end.flatMap { $0 < old ? $0 : nil } }
        if let e = card.extended?.end, e < old { times.append(e) }
        return times.filter { $0 > now }.min()
    }

    /// The set she wears at `now`: `PumpSets.site` over the source's parts and `sites`, with her own sets. Through another
    /// Sukrara the pump's part comes with the wearer's own set and days (`PumpSets.told`), so this Mac's list says nothing.
    public static func site(_ state: PumpState, now: Int64, params: PumpParams, sites: [SiteEntry]) -> PumpPart? {
        PumpSets.site(
            parts: state.parts, entries: sites, now: now,
            config: state.source?.rank == .sukrara ? SetConfig() : params.sets)
    }

    /// The set or pod as its badge shows it (`parts`' site; the quick actions window's *Set* badge too, also without a
    /// live pump): its days left and the pump's own level; nil = no set known, or no length.
    public static func sitePart(_ state: PumpState, now: Int64, params: PumpParams, sites: [SiteEntry]) -> Part? {
        guard let site = site(state, now: now, params: params, sites: sites), let life = site.lifeDays else {
            return nil
        }
        return Part(
            kind: .site, look: site.look ?? .set,
            days: PumpDays.left(
                start: site.start, lifeDays: life, now: now, dayStartMin: params.dayStartMin, zone: params.zone),
            alarm: alarmLevel(state, now: now, error: [.podExpired, .siteDetached], warning: []))
    }

    /// The pump's own level for a part: one of its `error` or `warning` alarms not cleared at `now`.
    private static func alarmLevel(
        _ state: PumpState, now: Int64, error: [AlarmKind], warning: [AlarmKind]
    ) -> CareLevel? {
        let alarms = Set(state.alarms.filter { $0.cleared == nil && $0.t <= now }.map(\.kind))
        return error.contains(where: alarms.contains)
            ? .error : warning.contains(where: alarms.contains) ? .warning : nil
    }

    /// The parts as the badge stack shows them (docs/50 "Badges and parts"; Android `PumpCard.parts` the same): the
    /// site's days (its type's life from the day it went in, `PumpDays`), insulin left with the sooner of her supply at
    /// her average daily dose and its own life (a cartridge's, else a pod's), the pump's battery with its drop since the
    /// part's start (a new or charged battery is full), the controller phone's battery; each with the pump's own level
    /// from its uncleared alarms. Insulin's and the battery's time count from the status's own time. The site is
    /// `PumpSets.site` over the source's site parts and her `sites` entries (a *Set changed* resets it).
    public static func parts(
        _ state: PumpState, now: Int64, params: PumpParams = PumpParams(), boluses: [(t: Int64, units: Double)] = [],
        sites: [SiteEntry] = []
    ) -> [Part] {
        guard let st = state.status else { return [] }
        var newest: [PartKind: PumpPart] = [:]
        for p in state.parts where p.start <= now && p.start >= (newest[p.kind]?.start ?? .min) { newest[p.kind] = p }
        func own(_ error: [AlarmKind], _ warning: [AlarmKind]) -> CareLevel? {
            alarmLevel(state, now: now, error: error, warning: warning)
        }
        var out: [Part] = []
        let site = site(state, now: now, params: params, sites: sites)
        if let part = sitePart(state, now: now, params: params, sites: sites) { out.append(part) }
        if let ins = st.insulin {
            let mine = newest[.insulin]
            let ownEnd: Int64? =
                mine?.lifeDays.map { mine!.start + Int64($0) * 86_400 }
                ?? (site?.look == .pod ? site?.lifeDays.map { site!.start + Int64($0) * 86_400 } : nil)
            let daily = PumpUsual.daily(now, slots: state.slots, intervals: state.intervals, boluses: boluses)
            let left = PumpTimeLeft.insulin(units: ins.units, dailyUnits: daily, ownEnd: ownEnd, now: ins.t)
                .map { max(0, $0 - max(0, now - ins.t)) }
            out.append(
                Part(
                    kind: .insulin, units: ins.units, atLeast: ins.atLeast, leftS: left,
                    alarm: own([.insulinEmpty], [.insulinLow])))
        }
        if let b = st.battery {
            let charging = b.charging == true
            // the drop since it was new or charged (full then), read as a straight line inside the 72 h it looks back
            let look = b.t - PumpTimeLeft.batteryLookbackS + 60
            let since: [(t: Int64, pct: Double)] =
                newest[.battery].flatMap { p in
                    guard p.start < b.t, b.pct < 100 else { return nil }
                    let t0 = max(p.start, look)
                    return [(t: t0, pct: 100 - (100 - b.pct) * Double(t0 - p.start) / Double(b.t - p.start))]
                } ?? []
            let left = PumpTimeLeft.battery(
                since + [(t: b.t, pct: b.pct)], now: b.t, charging: charging, typicalH: nil
            ).map { max(0, $0 - max(0, now - b.t)) }
            out.append(
                Part(
                    kind: .battery, pct: b.pct, charging: charging, leftS: left,
                    alarm: own([.batteryEmpty], [.batteryLow])))
        }
        if let c = st.controller {
            out.append(Part(kind: .controller, pct: c.pct, charging: c.charging == true))
        }
        return out
    }

    /// A slot's state with the running mode's own words (its name, target, percent) when one of its kind runs.
    private static func state(_ o: PumpOverride, modes: [PumpMode], automation: String?) -> State {
        let mk: ModeKind? =
            switch o.kind {
            case .limited: .limited
            case .manual: .manual
            case .more: .more
            case .less: .less
            case .sleep: .sleep
            default: nil
            }
        let m = mk.flatMap { k in modes.last { $0.kind == k } }
        let name = m?.name ?? (o.kind == .limited ? automation : nil)
        return State(o.kind, since: o.since, end: o.end, name: name, target: m?.target, percent: m?.percent)
    }
}
