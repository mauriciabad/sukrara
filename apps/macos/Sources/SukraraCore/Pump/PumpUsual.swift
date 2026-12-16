// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Her usual and the average daily dose (contracts/pump/README.md "Her usual, the daily dose"; cases/usual.json;
/// Android's PumpUsual the same).
public enum PumpUsual {
    public static let weekDays = 7
    private static let dayS: Int64 = 86_400
    public static let weekS: Int64 = Int64(weekDays) * dayS
    /// Under this much data there is no usual and no daily dose yet.
    public static let minS: Int64 = 86_400

    /// Her usual in u/h: the automatic insulin of the last `days` ÷ the hours it covers; counts what the rate counts.
    public static func uh(
        _ now: Int64, slots: [AutoSlot], intervals: [DeliveryInterval], corrections: Bool, days: Int = weekDays
    ) -> Double? {
        guard let (units, span) = automatic(now, slots, intervals, corrections, Int64(days) * dayS) else { return nil }
        return units * 3600 / Double(span)
    }

    /// The average daily dose: her boluses (time, units) and all automatic insulin, per covered day.
    public static func daily(
        _ now: Int64, slots: [AutoSlot], intervals: [DeliveryInterval], boluses: [(t: Int64, units: Double)]
    ) -> Double? {
        guard let (units, span) = automatic(now, slots, intervals, true, weekS) else { return nil }
        let given = boluses.filter { $0.t > now - weekS && $0.t <= now }.reduce(0) { $0 + $1.units }
        return (units + given) * 86_400 / Double(span)
    }

    /// The automatic insulin of the last `length` s and the seconds it covers (nil under `minS`).
    private static func automatic(
        _ now: Int64, _ slots: [AutoSlot], _ intervals: [DeliveryInterval], _ corrections: Bool, _ length: Int64
    ) -> (Double, Int64)? {
        let from = now - length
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
            length,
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

    /// The median of the highest active insulin of her last `days` whole days with data, at least 2 u; 5 u until there
    /// are that many, or a week of them.
    public static func typical(
        _ iob: [IobPoint], now: Int64, dayStartMin: Int, zone: TimeZone, days: Int = PumpPeak.days
    ) -> Double {
        let today = PumpDays.dayOf(now, dayStartMin: dayStartMin, zone: zone)
        let highs = Dictionary(grouping: iob) { PumpDays.dayOf($0.t, dayStartMin: dayStartMin, zone: zone) }
            .filter { $0.key < today && $0.key >= today - lookbackDays }
            .sorted { $0.key > $1.key }
            .prefix(days)
            .map { $0.value.map(\.units).max()! }
        guard highs.count >= min(days, PumpPeak.days) else { return untilWeek }
        let sorted = highs.sorted(), n = sorted.count
        return max(atLeast, n % 2 == 1 ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2)
    }
}

/// The scale of the active insulin shape (contracts/pump/README.md "The scale"; cases/scale.json; Android's PumpScale the
/// same): the active insulin of the darkest colour and the rate of the longest tip (the cookie's deepest waves), each a
/// multiplier of what is typical for her over some days plus an extra. `auto`: the values below as they start.
public struct PumpScale: Hashable, Sendable, Codable {
    public var auto: Bool
    public var colourTimes: Double
    public var colourDays: Int
    public var colourExtra: Double
    public var tipTimes: Double
    public var tipDays: Int
    public var tipExtra: Double

    public init(
        auto: Bool = true, colourTimes: Double = 2.5, colourDays: Int = PumpPeak.days, colourExtra: Double = 0,
        tipTimes: Double = 2, tipDays: Int = PumpUsual.weekDays, tipExtra: Double = 0
    ) {
        self.auto = auto
        self.colourTimes = colourTimes
        self.colourDays = colourDays
        self.colourExtra = colourExtra
        self.tipTimes = tipTimes
        self.tipDays = tipDays
        self.tipExtra = tipExtra
    }

    /// The least the two highest values can be.
    public static let colourLeast = 0.5
    public static let tipLeast = 0.05
    private static let peakTimes = 2.5

    /// The values that count now.
    public var used: PumpScale { auto ? PumpScale() : self }

    /// The active insulin of the darkest colour, u, for her `typical` daily peak (`PumpPeak.typical`).
    public func colour(_ typical: Double) -> Double {
        max(Self.colourLeast, used.colourTimes * typical + used.colourExtra)
    }

    /// The peak the fill works from (`peakTimes` of it is the darkest colour).
    public func peak(_ typical: Double) -> Double { colour(typical) / Self.peakTimes }

    /// The rate of the longest tip, u/h, for her `usual` (`PumpUsual.uh`); nil = no scale yet.
    public func tip(_ usual: Double?) -> Double? {
        let u = used
        if u.tipTimes <= 0 { return u.tipExtra > 0 ? max(Self.tipLeast, u.tipExtra) : nil }
        return usual.map { max(Self.tipLeast, u.tipTimes * $0 + u.tipExtra) }
    }
}
