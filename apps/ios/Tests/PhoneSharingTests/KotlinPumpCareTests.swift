// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Testing

@testable import PhoneModel

/// Android's rules of an infusion set's reminders and the pump's clock, called through the app's Swift.
struct KotlinPumpCareTests {
    private let rules = KotlinPumpCareRules()
    private let zone = TimeZone(identifier: "Europe/Madrid")!
    private let day: Int64 = 86_400

    /// `hour` of the day in Madrid, 2027.
    private func at(_ month: Int, _ day: Int, _ hour: Int, _ minute: Int = 0) -> Int64 {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let parts = DateComponents(year: 2027, month: month, day: day, hour: hour, minute: minute)
        return Int64(calendar.date(from: parts)!.timeIntervalSince1970)
    }

    private func slots(
        _ start: Int64, days: Int, now: Int64, reminded: Int64 = 0, _ config: SetReminders = .init()
    )
        -> [Int64]
    {
        rules.slots(
            start: start, lifeDays: days, config, dayStartMin: 420, zone: zone, now: now,
            reminded: reminded)
    }

    @Test func theDueEveningThenEveryEvening() {
        let start = at(1, 11, 20)
        #expect(slots(start, days: 3, now: start).first == at(1, 14, 20))
        let late = slots(start, days: 3, now: at(1, 15, 9))
        #expect(late.contains(at(1, 15, 20)) && late.contains(at(1, 16, 20)))
        // that day has had its one
        #expect(
            !slots(start, days: 3, now: at(1, 15, 9), reminded: at(1, 15, 8)).contains(at(1, 15, 20)))
        var off = SetReminders()
        off.on = false
        #expect(slots(start, days: 3, now: start, off).isEmpty)
    }

    /// The clocks go forward on 28 March 2027: 20:00 stays 20:00.
    @Test func summerTimeKeepsTheHour() {
        #expect(slots(at(3, 26, 20), days: 3, now: at(3, 26, 21)).first == at(3, 29, 20))
    }

    @Test func snoozeNeverEndsInTheNight() {
        let night = Night(from: 1320, to: 420)
        #expect(rules.snoozed(at: at(1, 11, 20), night: night, zone: zone) == at(1, 11, 21))
        #expect(rules.snoozed(at: at(1, 11, 21, 30), night: night, zone: zone) == at(1, 12, 7))
    }

    @Test func thePumpsClockAfterATrip() {
        let now = at(1, 11, 12)
        func clock(_ pump: PumpClock?, _ asked: ClockAsked, phone: Int64) -> ClockAsked {
            rules.clock(pump, asked, phoneOffsetS: phone, now: now, on: true, apartS: 1800)
        }
        let home = PumpClock(offsetS: 3600, t: now - 300)
        #expect(clock(home, ClockAsked(), phone: 3600) == ClockAsked())
        let away = clock(home, ClockAsked(), phone: -18_000)
        #expect(away.apartS == -21_600 && !away.asked.isEmpty)
        // swiped away it is still so, and isn't told again
        let seen = clock(
            home, ClockAsked(asked: "", seen: away.asked, apartS: away.apartS), phone: -18_000)
        #expect(seen.asked.isEmpty && seen.apartS == -21_600)
        // set to the time here
        #expect(clock(PumpClock(offsetS: -18_000, t: now), seen, phone: -18_000) == ClockAsked())
        #expect(clock(nil, away, phone: -18_000) == ClockAsked())
    }
}
