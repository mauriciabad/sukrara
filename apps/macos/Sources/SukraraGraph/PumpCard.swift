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

    /// An extended bolus's slow part still going in: its end and its whole length (epoch s, s).
    public struct Extended: Sendable, Equatable, Codable {
        public var end: Int64
        public var length: Int64
        public init(end: Int64, length: Int64) {
            self.end = end
            self.length = length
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
    /// The states that take a header slot, most important first (`PumpOverrides.active`).
    public var overrides: [OverrideKind]
    /// The age (s) from which the data is old: struck, "22m ago" (`PumpFresh.staleAfterS`: the source's cadence).
    public var stale: Int64
    /// The age (s) from which it is lost: the shape says "no data" (`PumpFresh.lostAfterS`).
    public var lost: Int64

    public init(
        t: Int64, iob: Double?, sendsIob: Bool = true, rate: Double?, flow: PumpFlow = .flowing, usual: Double? = nil,
        peak: Double = PumpPeak.untilWeek, bolus: Bolus? = nil, extended: Extended? = nil,
        overrides: [OverrideKind] = [], stale: Int64 = PumpFresh.floorS, lost: Int64 = PumpFresh.lostS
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
        self.overrides = overrides
        self.stale = stale
        self.lost = lost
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
        let extended: Extended? =
            b?.phase == .extended
            ? b.flatMap { x in x.end.map { Extended(end: $0, length: Int64(x.extMinutes ?? 0) * 60) } } : nil
        let stale = PumpFresh.staleAfterS(everyS: src.everyS, delayS: src.delayS)
        return PumpCard(
            t: st.t, iob: n.iob?.units, sendsIob: src.caps.sendsIob, rate: n.rate.uh, flow: n.rate.flow,
            usual: n.usual, peak: n.peak, bolus: bolus, extended: extended, overrides: n.overrides.map(\.kind),
            stale: stale, lost: PumpFresh.lostAfterS(stale))
    }
}
