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
    /// A bolus going in: delivered of programmed (units).
    public struct Bolus: Sendable, Equatable, Codable {
        public var delivered: Double
        public var programmed: Double
        public init(delivered: Double, programmed: Double) {
            self.delivered = delivered
            self.programmed = programmed
        }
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
    /// The automation level the source said (nil = it says none) and its own time (nil = `t`): while it is automatic
    /// and fresh the pump corrects highs itself, so the card hides *Take insulin* (`StatusBadge.card`).
    public var automation: Automation?
    public var automationT: Int64?

    public init(
        t: Int64, iob: Double?, sendsIob: Bool = true, rate: Double?, flow: PumpFlow = .flowing, usual: Double? = nil,
        peak: Double = PumpPeak.untilWeek, bolus: Bolus? = nil, extended: Extended? = nil,
        states: [State] = [], alarm: AlarmKind? = nil, stale: Int64 = PumpFresh.floorS, lost: Int64 = PumpFresh.lostS,
        chart: PumpChart? = nil, automation: Automation? = nil, automationT: Int64? = nil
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
    }

    /// The card's pump input from the pump hub's state at `now` (`PumpState.now`: the rate and flow, her usual, her
    /// typical peak, the overrides, the bolus now, the source's freshness); nil = no pump source, or nothing heard yet.
    public static func of(_ state: PumpState, now: Int64, params: PumpParams = PumpParams()) -> PumpCard? {
        guard let src = state.source, let st = state.status, let n = state.now(now, params: params) else { return nil }
        let b = n.bolus
        let bolus: Bolus? =
            switch b?.phase {
            case .starting, .delivering: b.map { Bolus(delivered: $0.delivered ?? 0, programmed: $0.programmed ?? 0) }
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
            chart: PumpFloor.chart(state, now: now), automation: st.automation?.state, automationT: st.automation?.t)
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
