// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How a pump bolus reads in its row (`PumpList.bolus`).
public enum BolusLook: String, Sendable { case plain, short, extended, unconfirmed }

/// A pump bolus as its row says it: `units` given (unconfirmed: the programmed dose), `of` what was programmed when it
/// stopped short or is still going in, and an extended bolus's part `now` and the slow part `ext` over `minutes`.
public struct BolusText: Equatable, Sendable {
    public var look: BolusLook
    public var units: Double
    public var of: Double?
    public var now: Double?
    public var ext: Double?
    public var minutes: Int?

    public init(
        _ look: BolusLook, _ units: Double, of: Double? = nil, now: Double? = nil, ext: Double? = nil,
        minutes: Int? = nil
    ) {
        self.look = look
        self.units = units
        self.of = of
        self.now = now
        self.ext = ext
        self.minutes = minutes
    }
}

/// The pump's unconfirmed bolus in the list (the ball pile, "1.5u?"): never a treatment.
public struct PumpPile: Equatable, Sendable, Identifiable {
    public var record: String
    public var t: Int64
    public var units: Double
    public var id: String { record }
}

/// One stretch of automatic boluses in the list ("Automatic: 9 doses, 2.4u, 14:20–15:05"), its doses oldest first.
public struct PumpRun: Equatable, Sendable, Identifiable {
    public var from: Int64
    public var to: Int64
    public var doses: [AutoDose]
    public var count: Int { doses.count }
    public var units: Double { (doses.reduce(0) { $0 + $1.units } * 1000).rounded() / 1000 }
    public var id: String { "run-\(from)" }
}

/// What the pump adds to her entries in a list: `piles` and `runs`, each oldest first.
public struct PumpListRows: Equatable, Sendable {
    public var piles: [PumpPile] = []
    public var runs: [PumpRun] = []
    public init(piles: [PumpPile] = [], runs: [PumpRun] = []) {
        self.piles = piles
        self.runs = runs
    }
}

/// The treatment list for pump users (docs/50 "Treatments", contracts/pump/README.md "The treatment list",
/// cases/list.json; Android's `PumpList` the same): how a pump bolus reads, the unconfirmed piles and the automatic runs
/// a list shows beside her entries, the pump bolus near a dose she logs, and her boluses for the reservoir's daily use.
public enum PumpList {
    /// A dose she logs this close to a pump bolus may be the same insulin: Add Treatment asks first.
    public static let nearS: Int64 = 1800
    /// A longer gap between two automatic boluses starts a new run.
    public static let runGapS: Int64 = 3600
    static let eps = 0.0005

    /// How `d` reads in its row.
    public static func bolus(_ d: PumpBolusDetail) -> BolusText {
        let given = d.delivered ?? d.programmed ?? 0
        if d.unconfirmed { return BolusText(.unconfirmed, d.programmed ?? given) }
        let programmed = d.programmed
        let short = programmed.map { $0 - given > eps } ?? false
        if let ext = d.extUnits, ext > 0, let minutes = d.extMinutes, minutes > 0 {
            let total = programmed ?? given
            let now = max(0, ((total - ext) * 1000).rounded() / 1000)
            // an extended bolus still running is no stop: only one that ended short says *of*
            let ended = d.ended.map { $0 != .completed } ?? false
            return BolusText(
                .extended, given, of: short && ended ? programmed : nil, now: now, ext: ext, minutes: minutes)
        }
        return short ? BolusText(.short, given, of: programmed) : BolusText(.plain, given)
    }

    /// What the list adds between `from` and `to` (epoch s) beside `entries` (the listed treatments' times by id): the
    /// pump's unconfirmed boluses as piles and its automatic boluses as runs. A run ends after a gap over `runGapS`, at
    /// any listed row between two doses, and at local midnight in `zone`.
    public static func rows(
        entries: [String: Int64], boluses: [PumpBolusDetail], doses: [AutoDose], zone: TimeZone, from: Int64,
        to: Int64
    ) -> PumpListRows {
        let piles =
            boluses
            .filter { $0.treatment == nil && $0.unconfirmed && $0.t >= from && $0.t <= to }
            .sorted { ($0.t, $0.record) < ($1.t, $1.record) }
            .map { PumpPile(record: $0.record, t: $0.t, units: bolus($0).units) }
        let marks = Array(entries.values) + piles.map(\.t)
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        func day(_ t: Int64) -> Date { cal.startOfDay(for: Date(timeIntervalSince1970: TimeInterval(t))) }
        let auto = doses.filter { $0.bolus && $0.t >= from && $0.t <= to }.sorted { $0.t < $1.t }
        var runs: [PumpRun] = []
        var current: [AutoDose] = []
        for d in auto {
            if let prev = current.last,
                d.t - prev.t > runGapS || marks.contains(where: { $0 >= prev.t && $0 < d.t }) || day(prev.t) != day(d.t)
            {
                runs.append(PumpRun(from: current[0].t, to: prev.t, doses: current))
                current = []
            }
            current.append(d)
        }
        if let last = current.last { runs.append(PumpRun(from: current[0].t, to: last.t, doses: current)) }
        return PumpListRows(piles: piles, runs: runs)
    }

    /// The pump bolus within `nearS` of `t` (the nearest; a tie: the later) as (time, units), else nil.
    public static func near(_ boluses: [PumpBolusDetail], t: Int64) -> (t: Int64, units: Double)? {
        boluses
            .filter { abs($0.t - t) <= nearS && ($0.treatment != nil || $0.unconfirmed) }
            .min { (abs($0.t - t), -$0.t) < (abs($1.t - t), -$1.t) }
            .map { ($0.t, bolus($0).units) }
    }

    /// Her boluses for the reservoir's daily use: with bolus details from the pump its boluses only (what she injected
    /// never came from the reservoir; an unconfirmed one as programmed, the safe side), else the `rapid` she logged.
    public static func given(
        rapid: [(t: Int64, units: Double)], boluses: [PumpBolusDetail]
    ) -> [(t: Int64, units: Double)] {
        let pump = boluses.filter { $0.treatment != nil || $0.unconfirmed }
        if pump.isEmpty { return rapid }
        return pump.sorted { $0.t < $1.t }.map { (t: $0.t, units: bolus($0).units) }
    }
}
