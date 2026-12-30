// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import EventKit
import Foundation
import Observation
import SukraraCore
import SukraraGraph

/// What iOS lets Sukrara do with the calendar: at most add to it. It can neither read what is there nor change or delete
/// what it added itself (Apple, "Accessing the event store", write-only access).
nonisolated enum CalendarAccess: Equatable, Sendable { case notAsked, allowed, refused }

nonisolated struct SensorEndEvent: Equatable, Sendable {
    var title: String
    var notes: String
    var start: Date
    /// Calendars draw a block with its title.
    var end: Date
}

/// The calendar as `SensorCalendar` needs it; tests have one of their own.
protocol CalendarAdding: AnyObject {
    var access: CalendarAccess { get }
    /// iOS's question, the first time.
    func ask() async -> CalendarAccess
    func add(_ event: SensorEndEvent) throws
}

/// Settings › Sensor › Sensor End › Calendar: one event for each sensor of one's own, at its end, for planning around that day.
/// Off by default. An event is added once and stays: what iOS allows is to add (`CalendarAccess`), so when a sensor is changed
/// before its time, or this is turned off, the person deletes it in Calendar.
@Observable
final class SensorCalendar {
    nonisolated struct Kept: Codable, Equatable, Sendable {
        var on = false
        /// The sensors that have their event, the newest last.
        var added: [Sensor] = []

        struct Sensor: Codable, Equatable, Sendable {
            var start: TimeInterval
            var end: TimeInterval

            /// A source may correct a start by some minutes; nobody wears a sensor for so short a time.
            func isSame(_ start: TimeInterval) -> Bool { abs(self.start - start) < 30 * 60 }
        }
    }

    private(set) var isOn: Bool
    private(set) var access: CalendarAccess
    /// When the event of the sensor that is on stands in the calendar; nil = it has none.
    private(set) var event: Date?

    @ObservationIgnored private var kept: Kept { didSet { isOn = kept.on } }
    @ObservationIgnored private var worn: SensorInfo?
    @ObservationIgnored private let calendar: any CalendarAdding
    @ObservationIgnored private var file: KeptFile<Kept>
    @ObservationIgnored private let clock: any TimeSource

    init(_ file: URL, calendar: any CalendarAdding, clock: any TimeSource) {
        self.file = .json(file)
        self.calendar = calendar
        self.clock = clock
        let kept = self.file.read(now: clock.now) ?? Kept()
        self.kept = kept
        isOn = kept.on
        access = calendar.access
    }

    /// iOS tells nothing when access is taken away: looked at when the page shows and the app comes to the front.
    func look() {
        access = calendar.access
        if kept.on, access != .allowed { keep { $0.on = false } }
    }

    /// False: iOS doesn't let it, or the event couldn't be added.
    func turn(on: Bool) async -> Bool {
        guard on else {
            keep { $0.on = false }
            return true
        }
        access = calendar.access
        if access == .notAsked { access = await calendar.ask() }
        guard access == .allowed else { return false }
        keep { $0.on = true }
        guard add() else {
            keep { $0.on = false }
            return false
        }
        return true
    }

    /// The sensor of one's own that is on now; nil = none, or its end isn't known.
    func sensor(_ now: SensorInfo?) {
        if file.look(now: clock.now), let was = file.owed {
            kept = .joined(was, kept)
            file.taken()
        }
        worn = now
        add()
    }

    /// The event of the sensor that is on, once. False = the calendar refused it: tried again with the next word of the sensor.
    @discardableResult
    private func add() -> Bool {
        guard let sensor = worn, sensor.end.isFinite, sensor.endedAt == nil else {
            event = nil
            return true
        }
        if let it = kept.added.last(where: { $0.isSame(sensor.start) }) {
            event = Date(timeIntervalSince1970: it.end)
            return true
        }
        event = nil
        let end = Date(timeIntervalSince1970: sensor.end)
        guard kept.on, end > clock.now else { return true }
        let started = Date(timeIntervalSince1970: sensor.start)
        do {
            try calendar.add(
                SensorEndEvent(
                    title: String(localized: .history("Sensor ends")),
                    notes: String(
                        localized: .history(
                            "Started on \(started.formatted(.dateTime.day().month(.wide))). Added by Sukrara, which can't change it afterwards: delete it if you change the sensor before."
                        )),
                    start: end, end: end.addingTimeInterval(30 * 60)))
        } catch {
            // taken away meanwhile
            access = calendar.access
            return false
        }
        keep { $0.added = Array(($0.added + [.init(start: sensor.start, end: sensor.end)]).suffix(20)) }
        event = end
        return true
    }

    private func keep(_ change: (inout Kept) -> Void) {
        var new = kept
        change(&new)
        guard new != kept else { return }
        kept = (try? file.save(new, now: clock.now)) ?? new
        file.taken()
    }
}

/// Takes everything and keeps nothing: for made-up glucose.
final class NoCalendar: CalendarAdding {
    private(set) var access = CalendarAccess.notAsked
    func ask() async -> CalendarAccess {
        access = .allowed
        return access
    }
    func add(_ event: SensorEndEvent) throws {}
}

/// iOS's calendar, by write-only access: the event goes into the calendar the person chose for new ones in iOS's Settings.
final class PhoneCalendar: CalendarAdding {
    private lazy var store = EKEventStore()

    var access: CalendarAccess {
        switch EKEventStore.authorizationStatus(for: .event) {
        case .notDetermined: .notAsked
        case .writeOnly, .fullAccess: .allowed
        default: .refused
        }
    }

    func ask() async -> CalendarAccess {
        await withCheckedContinuation { said in
            // iOS answers on a thread of its own
            store.requestWriteOnlyAccessToEvents { @Sendable _, _ in said.resume() }
        }
        return access
    }

    func add(_ new: SensorEndEvent) throws {
        let event = EKEvent(eventStore: store)
        event.calendar = store.defaultCalendarForNewEvents
        event.title = new.title
        event.notes = new.notes
        event.startDate = new.start
        event.endDate = new.end
        // nobody is busy because a sensor ends
        event.availability = .free
        try store.save(event, span: .thisEvent, commit: true)
    }
}
