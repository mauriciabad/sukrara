// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Her usual, *Full at* and the average daily dose (contracts/pump/README.md "Her usual, Full at, the daily dose";
/// cases/usual.json; Android's PumpUsual the same).
public enum PumpUsual {
    public static let weekS: Int64 = 7 * 86_400
    /// Under this much data there is no usual and no daily dose yet.
    public static let minS: Int64 = 86_400

    /// Her usual in u/h: the automatic insulin of the last 7 days ÷ the hours it covers; counts what the rate counts.
    public static func uh(
        _ now: Int64, slots: [AutoSlot], intervals: [DeliveryInterval], corrections: Bool
    ) -> Double? {
        guard let (units, span) = automatic(now, slots, intervals, corrections) else { return nil }
        return units * 3600 / Double(span)
    }

    /// *Full at*: the fixed rate, else twice her usual; nil = no scale yet.
    public static func full(usual: Double?, fixed: Double?) -> Double? { fixed ?? usual.map { $0 * 2 } }

    /// The average daily dose: her boluses (time, units) and all automatic insulin, per covered day.
    public static func daily(
        _ now: Int64, slots: [AutoSlot], intervals: [DeliveryInterval], boluses: [(t: Int64, units: Double)]
    ) -> Double? {
        guard let (units, span) = automatic(now, slots, intervals, true) else { return nil }
        let given = boluses.filter { $0.t > now - weekS && $0.t <= now }.reduce(0) { $0 + $1.units }
        return (units + given) * 86_400 / Double(span)
    }

    /// The automatic insulin of the last 7 days and the seconds it covers (nil under `minS`).
    private static func automatic(
        _ now: Int64, _ slots: [AutoSlot], _ intervals: [DeliveryInterval], _ corrections: Bool
    ) -> (Double, Int64)? {
        let from = now - weekS
        let ss = slots.filter { $0.start > from && $0.start <= now }
        let ivs = intervals.filter { $0.start < now && ($0.end ?? now) > from }
        var units = ss.reduce(0) { $0 + $1.basal + (corrections ? $1.bolus : 0) }
        for iv in ivs where iv.kind != .suspended && iv.kind != .unknown {
            let a = max(iv.start, from)
            let b = min(iv.end ?? now, now)
            guard b > a else { continue }
            let whole = (iv.end ?? now) - iv.start
            if let u = iv.units {
                units += whole > 0 ? u * Double(b - a) / Double(whole) : 0
            } else {
                units += (iv.rate ?? 0) * Double(b - a) / 3600
            }
        }
        let span = min(
            weekS,
            max(
                ss.map { now - $0.start + PumpRate.slotS }.max() ?? 0,
                ivs.map { now - max($0.start, from) }.max() ?? 0))
        guard span >= minS else { return nil }
        return (units, span)
    }
}

/// Her typical peak (contracts/pump/README.md "Her typical peak"; cases/peak.json; Android's PumpPeak the same).
public enum PumpPeak {
    public static let untilWeek = 5.0
    public static let atLeast = 2.0
    public static let days = 7
    public static let lookbackDays: Int64 = 14

    /// The median of the highest active insulin of her last 7 whole days with data, at least 2 u; 5 u before.
    public static func typical(_ iob: [IobPoint], now: Int64, dayStartMin: Int, zone: TimeZone) -> Double {
        let today = PumpDays.dayOf(now, dayStartMin: dayStartMin, zone: zone)
        let highs = Dictionary(grouping: iob) { PumpDays.dayOf($0.t, dayStartMin: dayStartMin, zone: zone) }
            .filter { $0.key < today && $0.key >= today - lookbackDays }
            .sorted { $0.key > $1.key }
            .prefix(days)
            .map { $0.value.map(\.units).max()! }
        guard highs.count >= days else { return untilWeek }
        return max(atLeast, highs.sorted()[days / 2])
    }
}
