// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

extension TreatmentForm {
    /// The minutes the *min ago* row offers.
    public static let agoMinutes = [5, 10, 15, 20, 30]

    /// A day of the calendar, whatever the clock or the time zone.
    public struct Day: Hashable, Sendable {
        public var year: Int, month: Int, day: Int

        public init(year: Int, month: Int, day: Int) {
            self.year = year
            self.month = month
            self.day = day
        }

        /// The day `at` falls on in `zone`.
        public init(_ at: Date, zone: TimeZone = .current) {
            let c = calendar(zone).dateComponents([.year, .month, .day], from: at)
            self.init(year: c.year ?? 1970, month: c.month ?? 1, day: c.day ?? 1)
        }

        /// Noon of the day, which no clock change moves.
        public func noon(zone: TimeZone = .current) -> Date {
            calendar(zone).date(from: DateComponents(year: year, month: month, day: day, hour: 12)) ?? .distantPast
        }

        /// `days` later (negative: before).
        public func adding(_ days: Int, zone: TimeZone = .current) -> Day {
            Day(calendar(zone).date(byAdding: .day, value: days, to: noon(zone: zone)) ?? noon(zone: zone), zone: zone)
        }
    }

    /// The window's day buttons.
    public enum DayChoice: Hashable, Sendable { case now, today, yesterday, other }

    /// When the entries happened, as the form holds it (the time button; `days` in treatment-form.json, Android's
    /// `Moment`): *now*, which is its own value and no clock time (saved a minute later it is still now), some minutes
    /// before the moment of saving, or a day and a time of it.
    public struct When: Equatable, Sendable {
        public enum Pick: Equatable, Sendable {
            case now
            /// Minutes before saving, 1 or more.
            case ago(Int)
            /// `minute` of the day, 0–1439.
            case at(Day, minute: Int)
        }

        public var pick: Pick
        /// The time the entry came with (a stored one's, a new reservoir's), epoch s: exact, to the second, while that
        /// minute is the one picked.
        public let own: Int64?

        /// *Now*, or an entry's `own` time.
        public init(own: Int64? = nil, zone: TimeZone = .current) {
            self.own = own
            pick = own.map { Self.minute(of: $0, zone: zone) } ?? .now
        }

        public init(_ pick: Pick) {
            self.pick = pick
            own = nil
        }

        /// The day and minute `t` (epoch s) shows as in `zone`.
        static func minute(of t: Int64, zone: TimeZone) -> Pick {
            let d = Date(timeIntervalSince1970: TimeInterval(t))
            let c = calendar(zone).dateComponents([.hour, .minute], from: d)
            return .at(Day(d, zone: zone), minute: (c.hour ?? 0) * 60 + (c.minute ?? 0))
        }

        /// The entries' time if saved at `now` (epoch s; `now` itself within the current minute); nil = later than now,
        /// which can't be saved and is never moved to another day.
        public func resolve(now: Int64, zone: TimeZone = .current) -> Int64? {
            switch pick {
            case .now: return now
            case .ago(let m): return now - Int64(m) * 60
            case .at(let day, let minute):
                if let own, Self.minute(of: own, zone: zone) == pick { return own }
                let been = Self.times(day, minute: minute, zone: zone).filter { $0 <= now }
                // in the hour a clock change repeats: the entry's side of it, else the last that has been
                let side = own.map { Self.offset($0, zone) }
                guard let at = been.first(where: { Self.offset($0, zone) == side }) ?? been.last else { return nil }
                return now - at < 60 ? now : at
            }
        }

        /// The picked time is later than `now`: no save until it is another, or the clock gets there.
        public func later(now: Int64, zone: TimeZone = .current) -> Bool { resolve(now: now, zone: zone) == nil }

        /// What the window shows: `resolve`, and a time later than now too.
        public func shown(now: Int64, zone: TimeZone = .current) -> Int64 {
            if let at = resolve(now: now, zone: zone) { return at }
            guard case .at(let day, let minute) = pick else { return now }
            return Self.times(day, minute: minute, zone: zone).first ?? now
        }

        /// The day button it is; nil = minutes ago, which has its own.
        public func choice(now: Int64, zone: TimeZone = .current) -> DayChoice? {
            switch pick {
            case .now: return .now
            case .ago: return nil
            case .at(let day, _):
                let today = Day(Date(timeIntervalSince1970: TimeInterval(now)), zone: zone)
                return day == today ? .today : day == today.adding(-1, zone: zone) ? .yesterday : .other
            }
        }

        /// The same time on `day`: its own time of day, *now*'s the present one, *20 min ago*'s what it was then.
        public mutating func move(to day: Day, now: Int64, zone: TimeZone = .current) {
            if case .at(_, let minute) = pick {
                pick = .at(day, minute: minute)
                return
            }
            let present = Self.minute(of: now, zone: zone)
            let then = Self.minute(of: resolve(now: now, zone: zone) ?? now, zone: zone)
            guard case .at(let today, let nowMinute) = present, case .at(let was, let minute) = then else { return }
            // ten past midnight, 20 min ago is yesterday's 23:50: today starts at the present time instead
            pick = .at(day, minute: day == today && was != day ? nowMinute : minute)
        }

        /// The times `minute` of `day` is in `zone`, in order: two in the hour a clock change repeats, and the moment it
        /// changed for a time the clock skipped.
        static func times(_ day: Day, minute: Int, zone: TimeZone) -> [Int64] {
            let noon = day.noon(zone: zone)
            return [Calendar.RepeatedTimePolicy.first, .last].compactMap {
                calendar(zone).date(
                    bySettingHour: minute / 60, minute: minute % 60, second: 0, of: noon, matchingPolicy: .nextTime,
                    repeatedTimePolicy: $0
                ).map { Int64($0.timeIntervalSince1970) }
            }
        }

        private static func offset(_ t: Int64, _ zone: TimeZone) -> Int {
            zone.secondsFromGMT(for: Date(timeIntervalSince1970: TimeInterval(t)))
        }
    }

    private static func calendar(_ zone: TimeZone) -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }
}
