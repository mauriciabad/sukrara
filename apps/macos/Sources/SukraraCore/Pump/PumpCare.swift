// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Set days (contracts/pump/README.md "Set days"; cases/days.json; Android's PumpDays the same).
public enum PumpDays {
    /// The pump's day of `t` (epoch day): a day starts `dayStartMin` after local midnight (THE night window's end).
    public static func dayOf(_ t: Int64, dayStartMin: Int, zone: TimeZone) -> Int64 {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        let c = cal.dateComponents(
            [.year, .month, .day, .hour, .minute], from: Date(timeIntervalSince1970: TimeInterval(t)))
        let day = epochDay(c.year!, c.month!, c.day!)
        return c.hour! * 60 + c.minute! < dayStartMin ? day - 1 : day
    }

    /// Days left: the type's days − the days since it went in (day 0); 0 on the due day, below 0 late.
    public static func left(start: Int64, lifeDays: Int, now: Int64, dayStartMin: Int, zone: TimeZone) -> Int {
        lifeDays
            - Int(dayOf(now, dayStartMin: dayStartMin, zone: zone) - dayOf(start, dayStartMin: dayStartMin, zone: zone))
    }

    /// The day (epoch day) a set that went in at `start` is due: day 0 + `lifeDays`.
    public static func due(start: Int64, lifeDays: Int, dayStartMin: Int, zone: TimeZone) -> Int64 {
        dayOf(start, dayStartMin: dayStartMin, zone: zone) + Int64(lifeDays)
    }

    public static func level(_ left: Int) -> CareLevel { left < 0 ? .error : left == 0 ? .warning : .ok }

    /// "3d", "0d", "−1d".
    public static func text(_ left: Int) -> String { (left < 0 ? PumpAmount.minus : "") + "\(abs(left))d" }

    /// The day (epoch day) the set and the sensor are both due (contracts/pump/README.md "Set days", cases/days.json
    /// `sameDay`): the set's due day (day 0 + `lifeDays`) is the pump day the sensor ends, and that day is today or
    /// later; nil = another day, or one of them unknown.
    public static func sameDay(
        start: Int64?, lifeDays: Int?, sensorEnd: Int64?, now: Int64, dayStartMin: Int, zone: TimeZone
    ) -> Int64? {
        guard let start, let lifeDays, let sensorEnd else { return nil }
        let due = due(start: start, lifeDays: lifeDays, dayStartMin: dayStartMin, zone: zone)
        guard due == dayOf(sensorEnd, dayStartMin: dayStartMin, zone: zone),
            due >= dayOf(now, dayStartMin: dayStartMin, zone: zone)
        else { return nil }
        return due
    }

    /// Days since 1970-01-01 of a civil date (Howard Hinnant's days_from_civil).
    static func epochDay(_ y0: Int, _ m: Int, _ d: Int) -> Int64 {
        let y = m <= 2 ? y0 - 1 : y0
        let era = (y >= 0 ? y : y - 399) / 400
        let yoe = y - era * 400
        let doy = (153 * (m > 2 ? m - 3 : m + 9) + 2) / 5 + d - 1
        let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return Int64(era * 146_097 + doe - 719_468)
    }
}

/// A part's time left (contracts/pump/README.md "Time left"; cases/timeleft.json; Android's PumpTimeLeft the same).
/// Its text is `Durations.whole` of the minutes, like the sensor badge ("2d", "5h", "30m").
public enum PumpTimeLeft {
    public static let batteryLookbackS: Int64 = 72 * 3600
    public static let batteryMinSpanS: Int64 = 6 * 3600

    /// Seconds: the sooner of `units` at `dailyUnits` a day and the part's own end; nil = neither known.
    public static func insulin(units: Double?, dailyUnits: Double?, ownEnd: Int64?, now: Int64) -> Int64? {
        var got: [Int64] = []
        if let units, let dailyUnits, dailyUnits > 0 {
            got.append(Int64(clamping: (units * 86_400 / dailyUnits).rounded()))
        }
        if let ownEnd { got.append(ownEnd - now) }
        guard let left = got.min() else { return nil }
        return max(0, left)
    }

    /// Seconds: from the recent drop (`readings`: time, %), else `typicalH` × the level; nil while charging.
    public static func battery(
        _ readings: [(t: Int64, pct: Double)], now: Int64, charging: Bool, typicalH: Double?
    ) -> Int64? {
        if charging { return nil }
        let recent = readings.filter { $0.t >= now - batteryLookbackS && $0.t <= now }.sorted { $0.t < $1.t }
        guard let last = recent.last else { return nil }
        let rise = recent.indices.last { $0 > 0 && recent[$0].pct > recent[$0 - 1].pct + 1 } ?? 0
        let first = recent[rise]
        let span = last.t - first.t
        let left: Double
        if span >= batteryMinSpanS && first.pct > last.pct {
            left = last.pct * Double(span) / (first.pct - last.pct)
        } else if let typicalH {
            left = typicalH * 3600 * last.pct / 100
        } else {
            return nil
        }
        return max(0, Int64(clamping: max(0, left).rounded()) - (now - last.t))
    }
}
