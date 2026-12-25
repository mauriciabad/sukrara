// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing
@preconcurrency import UserNotifications

@testable import PhoneModel

/// The end of the sensor this iPhone reads: what iOS is given to tell, and what it told by then.
@Suite struct SensorNoticesTests {
    /// iOS and one iPhone's disk; `again` starts Sukrara anew on it.
    final class Phone {
        let clock: FakeClock
        let ios: MadeUpIOS
        let home = URL.temporaryDirectory.appending(path: "ends-" + UUID().uuidString, directoryHint: .isDirectory)
        private(set) var notices: SensorNotices
        /// 14 days, and what is known of it.
        var sensor: SensorInfo?
        var newest: Date?
        var settings = SensorEndSettings()

        /// The sensor ends on Friday 15 January 2027 at `hour`, in UTC.
        init(daysBefore: Double, endsAt hour: Double) {
            let end = 1_799_971_200 + hour * 3600
            clock = FakeClock(Date(timeIntervalSince1970: end - daysBefore * 86_400), steady: true)
            ios = MadeUpIOS(clock)
            notices = Self.make(ios, clock, home)
            let start = end - 14 * 86_400
            sensor = SensorInfo(start: start, end: end, warmupEnd: start + 3600)
        }
        isolated deinit { try? FileManager.default.removeItem(at: home) }

        private static func make(_ ios: MadeUpIOS, _ clock: FakeClock, _ home: URL) -> SensorNotices {
            SensorNotices(system: ios, clock: clock, paths: SukraraPaths(home: home)) { TimeZone(identifier: "UTC")! }
        }
        func again() { notices = Self.make(ios, clock, home) }

        func look() async {
            notices.look(sensor, newest: newest, settings, night: (22 * 60, 7 * 60))
            await notices.settled()
        }
        /// Readings every `step` minutes for so long, each told.
        func read(hours: Double, step: Double = 5) async {
            for _ in 0..<Int(hours * 60 / step) {
                clock.advance(by: step * 60)
                ios.pass()
                newest = clock.now
                await look()
            }
        }
        /// Nothing comes and Sukrara isn't running.
        func silent(hours: Double) {
            for _ in 0..<Int(hours * 60) {
                clock.advance(by: 60)
                ios.pass()
                while told.count < ios.sounded.count {
                    told.append("\(Self.stamp(clock.now)) \(ios.sounded[told.count].dropFirst(13))")
                }
            }
        }
        var told: [String] = []
        static func stamp(_ t: Date) -> String {
            let c = Calendar.utc.dateComponents([.day, .hour, .minute], from: t)
            return String(format: "%02d %02d:%02d", c.day!, c.hour!, c.minute!)
        }
        var titles: [String] { ios.sounded.map { String($0.dropFirst(13)) } }
    }

    @Test func iOSRemindsWithTheAppDead() async {
        let p = Phone(daysBefore: 5, endsAt: 14.5)
        p.newest = p.clock.now
        await p.look()
        p.silent(hours: 5 * 24 + 10)
        #expect(p.told.map { String($0.prefix(8)) } == ["12 09:00", "14 09:00", "15 09:00"])
        #expect(p.titles[1].hasPrefix("Sensor ends tomorrow at"))
        #expect(p.titles[2].hasPrefix("Sensor ends today at"))
        #expect(p.ios.delivered.count == 3, "Sukrara wasn't there to take the older ones away")
        #expect(!p.titles.contains("Sensor ended"), "it hadn't read the sensor for days")
    }

    @Test func anEndInTheNightIsToldInTheEvening() async {
        let p = Phone(daysBefore: 1.5, endsAt: 3)
        p.newest = p.clock.now
        await p.look()
        p.silent(hours: 36)
        #expect(p.told.map { String($0.prefix(8)) } == ["14 09:00", "14 20:00"])
        #expect(p.titles.last?.hasPrefix("Sensor ends tonight at") == true)
    }

    /// Its readings go on for two hours past the end: only then it has ended, and that is told every 2 h but at night.
    @Test func itEndsWhenItsReadingsStop() async {
        let p = Phone(daysBefore: 1 / 24, endsAt: 14)
        await p.read(hours: 3)
        #expect(p.titles.isEmpty)
        p.silent(hours: 0.24)
        #expect(p.told.isEmpty)
        p.silent(hours: 9)
        #expect(p.told.map { String($0.prefix(8)) } == ["15 16:16", "15 18:16", "15 20:16"])
        #expect(Set(p.titles) == ["Sensor ended"])
        // started again: nothing is told twice, and the next ones come after the night
        p.again()
        await p.look()
        #expect(p.titles.count == 3)
        #expect(p.ios.delivered.count == 1)
        p.silent(hours: 8.8)
        #expect(p.told.map { String($0.prefix(8)) }.dropFirst(3) == ["16 07:00", "16 09:00"])
    }

    @Test func aSensorThatSaysItEndedIsToldAtOnceAndOnce() async {
        let p = Phone(daysBefore: 4, endsAt: 14)
        await p.read(hours: 1)
        p.sensor?.endedAt = p.clock.now.timeIntervalSince1970
        await p.look()
        p.silent(hours: 0.1)
        #expect(p.titles == ["Sensor ended"])
        for _ in 0..<5 {
            p.again()
            await p.look()
            p.silent(hours: 0.1)
        }
        #expect(p.titles == ["Sensor ended"])
        #expect(!p.ios.toCome.values.contains { $0.request.content.title.hasPrefix("Sensor ends") })
    }

    /// The iPhone was off as it ended: the readings get 15 min to come, however often Sukrara is started meanwhile.
    @Test func afterAStartTheReadingsComeFirst() async {
        let p = Phone(daysBefore: 1 / 24, endsAt: 14)
        await p.read(hours: 0.9)
        p.ios.toCome = [:]
        try? FileManager.default.removeItem(at: SukraraPaths(home: p.home).appSupport)
        p.clock.advance(by: 3 * 3600)
        for _ in 0..<2 {
            p.again()
            await p.look()
            p.silent(hours: 0.1)
        }
        #expect(p.titles.isEmpty)
        p.silent(hours: 0.1)
        #expect(p.titles == ["Sensor ended"])
    }

    @Test func aNewSensorOrNoneTakesEverythingAway() async {
        let p = Phone(daysBefore: 1 / 24, endsAt: 14)
        await p.read(hours: 1)
        p.silent(hours: 1)
        await p.look()
        #expect(p.ios.delivered.count == 1 && !p.ios.toCome.isEmpty)
        // another phone reads it now, or it was forgotten here
        let old = p.sensor
        p.sensor = nil
        await p.look()
        #expect(p.ios.delivered.isEmpty && p.ios.toCome.isEmpty)
        p.sensor = old
        let start = p.clock.now.timeIntervalSince1970
        p.sensor = SensorInfo(start: start, end: start + 14 * 86_400, warmupEnd: start + 3600)
        await p.look()
        #expect(p.ios.delivered.isEmpty)
        #expect(p.ios.toCome.count == 3 || p.ios.toCome.count == 4)
        #expect(p.ios.toCome.values.allSatisfy { $0.request.content.title.hasPrefix("Sensor ends") })
    }

    /// Settings › Sensor › Sensor End: what is turned off is taken back from iOS, what is added is given to it.
    @Test func thePersonChoosesTheReminders() async {
        let p = Phone(daysBefore: 0.6, endsAt: 3)
        await p.read(hours: 3)
        #expect(p.ios.toCome.values.contains { $0.request.content.title.hasPrefix("Sensor ended") })
        p.settings.set([])
        p.settings.evening = false
        p.settings.endedRepeatHours = 0
        await p.look()
        // that it has ended is told once, as on Android
        #expect(p.ios.toCome.values.map(\.request.content.title) == ["Sensor ended"])

        // 8 h before 3:00, and a day before at 8 PM: the evening's own words win over one of the same time
        p.settings.set([.init(hours: 8), .init(days: 1, minute: 20 * 60), .init(days: 1, minute: 20 * 60)])
        p.settings.evening = true
        await p.look()
        p.silent(hours: 24)
        #expect(p.told.map { String($0.prefix(8)) } == ["14 19:00", "14 20:00", "15 03:00"])
        #expect(p.titles[0].hasPrefix("Sensor ends tomorrow at"))
        #expect(p.titles[1].hasPrefix("Sensor ends tonight at"))
    }

    @Test func theLengthOfTheRepeatIsTheirs() async {
        let p = Phone(daysBefore: 1, endsAt: 9)
        p.settings.set([])
        p.settings.endedRepeatHours = 4
        await p.read(hours: 20)
        p.silent(hours: 27)
        // 1:00 is in the night: it waits for 7:00
        #expect(p.told.map { String($0.prefix(8)) } == ["15 09:00", "15 13:00", "15 17:00", "15 21:00", "16 07:00"])
    }

    /// With the rings of the alerts (`RingsAhead.most`) iOS never has more than its 64.
    @Test func thereIsRoomForAllInIOS() async {
        let p = Phone(daysBefore: 0.4, endsAt: 3)
        p.newest = p.clock.now
        await p.look()
        #expect(p.ios.toCome.count + RingsAhead.most <= 64)
    }
}

extension Calendar {
    fileprivate static let utc: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "UTC")!
        return c
    }()
}
