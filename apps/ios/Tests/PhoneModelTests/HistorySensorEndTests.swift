// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// What Settings › Sensor End says of a reminder while it is written: Android's `reminderFate`, and what iOS is really given.
struct HistorySensorEndTests {
    private static let utc = TimeZone(identifier: "UTC")!
    /// Friday 15 January 2027.
    private static let day = Date(timeIntervalSince1970: 1_799_971_200)

    private func sensor(endsAt hour: Double) -> SensorInfo {
        let end = Self.day.timeIntervalSince1970 + hour * 3600
        return SensorInfo(start: end - 14 * 86_400, end: end, warmupEnd: end - 14 * 86_400 + 3600)
    }

    private func fate(_ one: SensorEndSettings.Reminder, endsAt hour: Double, now: Date) -> SensorEndPlan.Fate? {
        SensorEndPlan.fate(of: one, sensor(endsAt: hour), now: now, zone: Self.utc)
    }

    @Test func aReminderSaysWhenItComes() {
        let now = Self.day.addingTimeInterval(-3 * 86_400)
        #expect(
            fate(.init(days: 2, minute: 540), endsAt: 14.5, now: now)
                == .comes(Self.day.addingTimeInterval(-2 * 86_400 + 9 * 3600)))
        #expect(fate(.init(hours: 6), endsAt: 14.5, now: now) == .comes(Self.day.addingTimeInterval(8.5 * 3600)))
        // three days before at 9:00, asked at 10:00 of that day
        #expect(fate(.init(days: 3, minute: 540), endsAt: 14.5, now: now.addingTimeInterval(10 * 3600)) == .passed)
        // it would come after the end
        #expect(fate(.init(days: 0, minute: 540), endsAt: 7.5, now: now) == .passed)
        // before the sensor was put on
        #expect(fate(.init(days: 14, minute: 0), endsAt: 14.5, now: now) == .passed)
    }

    @Test func withoutASensorNothingIsSaid() {
        #expect(SensorEndPlan.fate(of: .init(hours: 2), nil, now: Self.day) == nil)
        var ended = sensor(endsAt: 14)
        ended.endedAt = ended.end - 3600
        #expect(SensorEndPlan.fate(of: .init(hours: 2), ended, now: Self.day) == nil)
    }

    /// The page never promises what iOS isn't given, nor keeps quiet about what it is.
    @Test(arguments: [0.5, 3, 7.5, 14.5, 22.5])
    func thePageSaysWhatIsPlanned(_ hour: Double) {
        let all =
            (0...14).flatMap { days in [0, 540, 1320].map { SensorEndSettings.Reminder(days: days, minute: $0) } }
            + [1, 5, 12, 48, 72].map { .init(hours: $0) }
        let it = sensor(endsAt: hour)
        for now in stride(from: -4.0, through: 0, by: 0.37).map({ Self.day.addingTimeInterval($0 * 86_400) }) {
            for one in all {
                var settings = SensorEndSettings()
                settings.set([one])
                settings.evening = false
                let plan = SensorEndPlan(
                    start: Date(timeIntervalSince1970: it.start), end: Date(timeIntervalSince1970: it.end), ended: nil,
                    newest: nil, night: (1320, 420), zone: Self.utc, settings: settings)
                let planned: [SensorEndPlan.Fate] = plan.reminders(after: now).map { .comes($0.at) }
                let said = [SensorEndPlan.fate(of: one, it, now: now, zone: Self.utc)].compactMap(\.self)
                #expect(planned == said.filter { $0 != .passed })
            }
        }
    }
}
