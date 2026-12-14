// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A state that takes a header slot: since when, and its set end (an end: a ring; none: a square).
public struct PumpOverride: Hashable, Sendable {
    public var kind: OverrideKind
    public var since: Int64?
    public var end: Int64?

    public init(kind: OverrideKind, since: Int64?, end: Int64?) {
        self.kind = kind
        self.since = since
        self.end = end
    }
}

/// The states that take a header slot, most important first (contracts/pump/README.md "Overrides";
/// cases/overrides.json; docs/50 "Slots and their priority"; Android's PumpOverrides the same). G2 draws them.
public enum PumpOverrides {
    /// `treatment`: the last treatment logged in Sukrara while it holds a slot (its kind becomes `.treatment`).
    public static func active(
        _ now: Int64, status: PumpStatus, modes: [PumpMode], treatment: PumpOverride? = nil
    ) -> [PumpOverride] {
        var out: [PumpOverride] = []
        let running = modes.filter { $0.start <= now && ($0.end.map { $0 > now } ?? true) }
            .sorted { $0.start > $1.start }
        let d = status.delivery
        let flow = PumpRate.stateFlow(now, status: status, modes: modes)
        switch flow {
        case .stopped:
            let m = running.first { $0.kind == .stopped }
            out.append(PumpOverride(kind: .stopped, since: m?.start, end: nil))
        case .pauseOver:
            let m = running.first { $0.kind == .pause }
            out.append(PumpOverride(kind: .pauseOver, since: m?.expectedEnd ?? d?.until, end: nil))
        case .paused:
            if let m = running.first(where: { $0.kind == .pause }) {
                out.append(PumpOverride(kind: .paused, since: m.start, end: m.expectedEnd))
            } else {
                out.append(PumpOverride(kind: .paused, since: nil, end: d?.until))
            }
        default: break
        }
        // a stop or a pause cancels any bolus on every pump: a bolus only beside insulin that flows
        if let b = status.bolus, flow == nil || flow == .holding {
            switch b.phase {
            case .starting, .delivering:
                out.append(PumpOverride(kind: .bolus, since: nil, end: nil))
                // a dual wave: its slow part to come takes its own place (until its end, when the source says it)
                if (b.extUnits ?? 0) > 0, (b.extMinutes ?? 0) > 0 {
                    out.append(PumpOverride(kind: .extended, since: nil, end: b.end))
                }
            case .extended:
                if b.end.map({ $0 > now }) ?? true { out.append(PumpOverride(kind: .extended, since: nil, end: b.end)) }
            default: break
            }
        }
        for m in running {
            if let e = m.expectedEnd, e <= now { continue }
            let kind: OverrideKind? =
                switch m.kind {
                case .limited: .limited
                case .manual: .manual
                case .more: .more
                case .less: .less
                case .sleep: .sleep
                case .pause, .stopped: nil
                }
            if let kind, !out.contains(where: { $0.kind == kind }) {
                out.append(PumpOverride(kind: kind, since: m.start, end: m.expectedEnd))
            }
        }
        let auto = status.automation
        let fromStatus: OverrideKind? =
            switch auto?.state {
            case .limited: .limited
            case .manual, .off: .manual
            default: nil
            }
        if let fromStatus, !out.contains(where: { $0.kind == fromStatus }) {
            out.append(PumpOverride(kind: fromStatus, since: auto?.since, end: nil))
        }
        if var treatment {
            treatment.kind = .treatment
            out.append(treatment)
        }
        return out.sorted { $0.kind < $1.kind }
    }
}
