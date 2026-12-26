// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import SukraraTesting
import Testing

@testable import PhoneModel

/// The sensor's end in the calendar: once per sensor, only one's own, and never asked for unasked.
struct HistoryCalendarTests {
    private final class HandCalendar: CalendarAdding {
        struct Refused: Error {}
        var access = CalendarAccess.notAsked
        var answers = CalendarAccess.allowed
        var refuses = false
        var asked = 0
        var events: [SensorEndEvent] = []
        func ask() async -> CalendarAccess {
            asked += 1
            access = answers
            return access
        }
        func add(_ event: SensorEndEvent) throws {
            if refuses { throw Refused() }
            events.append(event)
        }
    }

    private func sensor(_ world: LiveWorld, days: Double, started ago: Double = 1) -> SensorInfo {
        let now = world.clock.now.timeIntervalSince1970
        return SensorInfo(
            start: now - ago * 86_400, end: now + days * 86_400, warmupEnd: now - ago * 86_400 + 3600, renew: .here)
    }

    @Test func eachSensorOfOnesOwnGetsOneEvent() async throws {
        let calendar = HandCalendar()
        let world = LiveWorld()
        let file = world.home.appending(path: "sensor-calendar.json")
        try FileManager.default.createDirectory(at: world.home, withIntermediateDirectories: true)
        var book = SensorCalendar(file, calendar: calendar, clock: world.clock)
        // the hub makes one of its own first
        _ = world.logic.parts
        world.logic.doors.history.sensorCalendar = book
        await world.start()
        let first = sensor(world, days: 13)
        await world.tell(.sensor(first))
        #expect(calendar.events.isEmpty && calendar.asked == 0 && !book.isOn)

        #expect(await book.turn(on: true))
        #expect(calendar.events.map(\.start.timeIntervalSince1970) == [first.end])
        #expect(book.event?.timeIntervalSince1970 == first.end)
        // told again, its start corrected by a minute, the app started again, the switch off and on: the same event
        var again = first
        again.start += 60
        await world.tell(.sensor(again))
        book = SensorCalendar(file, calendar: calendar, clock: world.clock)
        #expect(book.isOn)
        book.sensor(first)
        _ = await book.turn(on: false)
        #expect(!book.isOn)
        _ = await book.turn(on: true)
        #expect(calendar.events.count == 1 && calendar.asked == 1)
        // the next one
        world.clock.advance(by: 13 * 86_400)
        book.sensor(sensor(world, days: 14, started: 0))
        #expect(calendar.events.count == 2)
    }

    @Test func nothingIsAddedForSomebodyElseAnEndedSensorOrWithoutAYes() async {
        let calendar = HandCalendar()
        calendar.answers = .refused
        let world = LiveWorld()
        let book = SensorCalendar(world.home.appending(path: "c.json"), calendar: calendar, clock: world.clock)
        // the hub makes one of its own first
        _ = world.logic.parts
        world.logic.doors.history.sensorCalendar = book
        await world.start(SourceFacts(person: .theirs, kind: .libreLinkUp), "ana")
        #expect(await book.turn(on: true) == false)
        #expect(!book.isOn && book.access == .refused)
        calendar.answers = .allowed
        calendar.access = .notAsked
        #expect(await book.turn(on: true))
        await world.tell(.sensor(sensor(world, days: 10)))
        #expect(calendar.events.isEmpty && book.event == nil)
        book.sensor(sensor(world, days: -1, started: 16))
        #expect(calendar.events.isEmpty)
        // iOS takes the permission away: off, and it says so
        calendar.access = .refused
        book.look()
        #expect(!book.isOn && book.access == .refused)
    }

    @Test func aCalendarThatRefusesIsTriedAgain() async {
        let calendar = HandCalendar()
        let world = LiveWorld()
        let book = SensorCalendar(world.home.appending(path: "c.json"), calendar: calendar, clock: world.clock)
        #expect(await book.turn(on: true))
        calendar.refuses = true
        let one = sensor(world, days: 10)
        book.sensor(one)
        #expect(book.event == nil)
        calendar.refuses = false
        book.sensor(one)
        #expect(calendar.events.count == 1)
    }
}
