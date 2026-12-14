// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The rate the shape's point shows and the flow it comes with; `uh` nil = no live rate (the neutral form).
public struct PumpRateNow: Hashable, Sendable {
    public var uh: Double?
    public var flow: PumpFlow

    public init(uh: Double?, flow: PumpFlow) {
        self.uh = uh
        self.flow = flow
    }
}

/// THE rate and the flow now (contracts/pump/README.md "The rate", "Holding and the flow"; cases/rate.json,
/// holding.json; Android's PumpRate the same).
public enum PumpRate {
    public static let slotS: Int64 = 300
    /// Three whole empty slots with no automatic insulin: holding.
    public static let holdS: Int64 = 900
    /// A source with no automatic dose in this long sends none: no live rate from doses.
    public static let dosesS: Int64 = 86_400

    /// The start of `t`'s 5-minute slot.
    public static func slotOf(_ t: Int64) -> Int64 {
        let q = t / slotS
        return (t % slotS < 0 ? q - 1 : q) * slotS
    }

    /// Doses grouped into their 5-minute slots, oldest first.
    public static func slots(_ doses: [AutoDose]) -> [AutoSlot] {
        Dictionary(grouping: doses) { slotOf($0.t) }
            .map { s, ds in
                AutoSlot(
                    start: s, basal: ds.filter { !$0.bolus }.reduce(0) { $0 + $1.units },
                    bolus: ds.filter(\.bolus).reduce(0) { $0 + $1.units }, count: ds.count)
            }
            .sorted { $0.start < $1.start }
    }

    /// The rate and flow now: holding, paused, pause over and stopped show 0 at once, even with no live rate.
    public static func now(
        _ now: Int64, status: PumpStatus, modes: [PumpMode], slots: [AutoSlot], intervals: [DeliveryInterval],
        windowMin: Int, corrections: Bool, bolusWindowMin: Int? = nil, liveRate: Bool = false
    ) -> PumpRateNow {
        let flow = flow(now, status: status, modes: modes, slots: slots, intervals: intervals)
        // what the pump's state says is known even where the source sends no rate: 0 goes in
        if flow != .flowing { return PumpRateNow(uh: 0, flow: flow) }
        return PumpRateNow(
            uh: uh(
                now, status: status, slots: slots, windowMin: windowMin, corrections: corrections,
                bolusWindowMin: bolusWindowMin, liveRate: liveRate),
            flow: flow)
    }

    /// The rate before the flow: the reported rate plus the window's automatic boluses, or a dose-only window. A source
    /// that reports its rate (`liveRate`) but doesn't know it now has no live rate: its slots hold only boluses, never
    /// its basal.
    public static func uh(
        _ now: Int64, status: PumpStatus, slots: [AutoSlot], windowMin: Int, corrections: Bool,
        bolusWindowMin: Int? = nil, liveRate: Bool = false
    ) -> Double? {
        let bolusW = Int64(bolusWindowMin ?? windowMin) * 60
        let w = Int64(windowMin) * 60
        if let reported = status.delivery?.rate {
            if !corrections { return reported }
            return reported + inWindow(slots, now, bolusW).reduce(0) { $0 + $1.bolus } * 3600 / Double(bolusW)
        }
        if liveRate { return nil }
        let auto = status.automation?.state
        if auto == .manual || auto == .off { return nil }
        if !slots.contains(where: { $0.start > now - dosesS && $0.start <= now }) { return nil }
        let got = inWindow(slots, now, w)
        let units = got.reduce(0) { $0 + $1.basal } + (corrections ? got.reduce(0) { $0 + $1.bolus } : 0)
        return units * 3600 / Double(w)
    }

    /// Stopped, pause over, paused, holding, else flowing (contracts/pump/README.md "Holding and the flow").
    public static func flow(
        _ now: Int64, status: PumpStatus, modes: [PumpMode], slots: [AutoSlot], intervals: [DeliveryInterval]
    ) -> PumpFlow {
        stateFlow(now, status: status, modes: modes)
            ?? (holding(now, status: status, slots: slots, intervals: intervals) ? .holding : .flowing)
    }

    /// The flow the pump's state and the modes say (stopped, pause over, paused, holding), nil = none.
    public static func stateFlow(_ now: Int64, status: PumpStatus, modes: [PumpMode]) -> PumpFlow? {
        let running = modes.filter { $0.start <= now && ($0.end.map { $0 > now } ?? true) }
        let d = status.delivery
        let suspended = d?.kind == .suspended
        if running.contains(where: { $0.kind == .stopped }) || (suspended && d?.why == .fault) { return .stopped }
        let pause = running.first { $0.kind == .pause }
        let byHer = suspended && (d?.why == nil || d?.why == .person)
        if (pause?.expectedEnd.map { $0 <= now } ?? false) || (byHer && (d?.until.map { $0 <= now } ?? false)) {
            return .pauseOver
        }
        if pause != nil || byHer { return .paused }
        return suspended ? .holding : nil
    }

    /// Holding without the pump saying so: automation automatic, the source's rate unknown or 0, and no automatic
    /// insulin in the 15 min before the last contact, with something known before them.
    public static func holding(
        _ now: Int64, status: PumpStatus, slots: [AutoSlot], intervals: [DeliveryInterval]
    ) -> Bool {
        guard status.automation?.state == .automatic else { return false }
        if (status.delivery?.rate ?? 0) > 0 { return false }
        let cover = min(now, status.t)
        let from = cover - holdS
        let known = slots.contains { $0.start < from } || intervals.contains { $0.start < from }
        guard known else { return false }
        let slotInsulin = slots.contains { $0.units > 0 && $0.start + slotS > from && $0.start < cover }
        let ivInsulin = intervals.contains {
            $0.kind != .suspended && ($0.rate ?? 0) > 0 && $0.start < cover && ($0.end ?? .max) > from
        }
        return !slotInsulin && !ivInsulin
    }

    /// The slots whose start is in `(now − w, now]`.
    private static func inWindow(_ slots: [AutoSlot], _ now: Int64, _ w: Int64) -> [AutoSlot] {
        slots.filter { $0.start > now - w && $0.start <= now }
    }
}
