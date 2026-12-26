// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph
@preconcurrency import UserNotifications

/// What the iPhone that reads the sensor says of its end, by Android's rules (`SensorEndPlan`): the reminders of
/// `SensorEndSettings`, one more the evening before an end in the night, and *Sensor ended* when the readings stop, again
/// every few hours outside the night until there is a new sensor.
///
/// iOS runs nothing of Sukrara's at a time, so each of them waits in iOS and is told by it, whether Sukrara runs or not.
nonisolated struct SensorEndPlan {
    /// The sensor's own times, and the newest reading of it that is here.
    var start: Date
    var end: Date
    var ended: Date?
    var newest: Date?
    /// The night, minutes after midnight.
    var night: (from: Int, to: Int)
    var zone: TimeZone
    var settings = SensorEndSettings()

    enum Note: Equatable {
        case endsOn, spare, tonight, ended
    }
    struct Due: Equatable {
        var at: Date
        var note: Note
    }

    /// The reminder before a night's end: so long before the night begins.
    private static let evening: TimeInterval = 2 * 3600
    private static let repeatsFor: TimeInterval = 3 * 86_400
    /// It isn't told for the first time days later, nor by a phone that hadn't read the sensor for long when it ended.
    private static let late: TimeInterval = 12 * 3600
    /// iOS keeps 64 notifications to come for the whole app: the next ones are given with the next look.
    private static let most = 6

    private var calendar: Calendar { Self.calendar(zone) }
    private static func calendar(_ zone: TimeZone) -> Calendar {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = zone
        return c
    }

    private func minute(_ t: Date) -> Int {
        let c = calendar.dateComponents([.hour, .minute], from: t)
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }

    private func at(_ day: Date, _ minute: Int, days: Int = 0) -> Date? { Self.at(day, minute, days: days, calendar) }
    private static func at(_ day: Date, _ minute: Int, days: Int, _ calendar: Calendar) -> Date? {
        guard let day = calendar.date(byAdding: .day, value: days, to: day) else { return nil }
        return calendar.date(bySettingHour: minute / 60, minute: minute % 60, second: 0, of: day)
    }

    /// When a reminder comes for a sensor that ends at `end`, past or not.
    static func time(of one: SensorEndSettings.Reminder, end: Date, zone: TimeZone = .current) -> Date? {
        one.hours.map { end.addingTimeInterval(-Double($0) * 3600) }
            ?? at(end, one.minute, days: -one.days, calendar(zone))
    }

    /// What becomes of a reminder for the sensor that is on.
    enum Fate: Equatable {
        case comes(Date)
        /// It would have come before now, or comes after the end: it holds from the next sensor on.
        case passed
    }

    /// nil = no end is known.
    static func fate(
        of one: SensorEndSettings.Reminder, _ sensor: SensorInfo?, now: Date, zone: TimeZone = .current
    ) -> Fate? {
        guard let sensor, sensor.end.isFinite, sensor.endedAt == nil else { return nil }
        let end = Date(timeIntervalSince1970: sensor.end)
        guard let at = time(of: one, end: end, zone: zone) else { return nil }
        return at > now && at < end && at.timeIntervalSince1970 > sensor.start ? .comes(at) : .passed
    }

    func isNight(_ t: Date) -> Bool {
        let m = minute(t)
        if night.from == night.to { return false }
        return night.from < night.to ? (night.from..<night.to).contains(m) : m >= night.from || m < night.to
    }

    private func outOfNight(_ t: Date) -> Date {
        guard isNight(t), let wake = at(t, night.to) else { return t }
        return wake > t ? wake : at(t, night.to, days: 1) ?? t
    }

    /// The reminders to come after `now`, soonest first.
    func reminders(after now: Date) -> [Due] {
        guard ended == nil else { return [] }
        var all = settings.reminders.compactMap { one in
            Self.time(of: one, end: end, zone: zone).map {
                Due(at: $0, note: calendar.isDate($0, inSameDayAs: end) && !isNight(end) ? .spare : .endsOn)
            }
        }
        if settings.evening, isNight(end) {
            let isAfterMidnight = night.from > night.to && minute(end) < night.to
            if let bed = at(end, night.from, days: isAfterMidnight ? -1 : 0) {
                let evening = Due(at: bed.addingTimeInterval(-Self.evening), note: .tonight)
                all.removeAll { $0.at == evening.at }
                all.append(evening)
            }
        }
        return all.filter { $0.at > start && $0.at < end && $0.at > now }.sorted { $0.at < $1.at }
    }

    /// When its readings have stopped, as far as is known now: said by the sensor, or 15 min after the last one. nil = it was
    /// not read here.
    var stops: Date? {
        guard let newest, newest > start else { return nil }
        if let ended, newest <= ended { return newest > ended.addingTimeInterval(-Self.late) ? ended : nil }
        let stop = max(end, newest.addingTimeInterval(SensorTiming.stoppedAfter + 1))
        return stop.timeIntervalSince(newest) <= Self.late ? stop : nil
    }

    /// *Sensor ended* from `now` on; `told` = when it was told last. One that is due already comes at once, but if only the
    /// readings say it, they get 15 min to come back after Sukrara was started (`began`); `waits` = when iOS has it to come: a
    /// Sukrara that is started again and again never puts it off.
    func ends(from now: Date, told: Date?, began: Date, waits: Date?) -> [Due] {
        guard let stops else { return [] }
        var all: [Date] = []
        if told == nil, now < stops.addingTimeInterval(Self.late) {
            var first = max(stops, now)
            if ended != stops {
                first = max(first, began.addingTimeInterval(SensorTiming.stoppedAfter + 1))
                if let waits, waits >= stops { first = min(first, max(waits, now)) }
            }
            all.append(first)
        }
        let repeats = Double(settings.endedRepeatHours) * 3600
        while repeats > 0, all.count < Self.most {
            let last = max(all.last ?? told ?? stops, stops)
            let next = max(outOfNight(last.addingTimeInterval(repeats)), all.isEmpty ? outOfNight(now) : last)
            guard next < stops.addingTimeInterval(Self.repeatsFor) else { break }
            all.append(next)
        }
        return all.map { Due(at: $0, note: .ended) }
    }
}

/// Hands iOS what `SensorEndPlan` says, and remembers what iOS has told by now.
final class SensorNotices {
    private static let prefix = "app.mauri.sukrara.sensor-end."

    struct Book: Codable, Equatable {
        /// The sensor's start: another one begins anew.
        var start: Date?
        /// What iOS was given, by its id; true = *Sensor ended*.
        var given: [String: Given] = [:]
        struct Given: Codable, Equatable {
            var at: Date
            var isEnd: Bool
            var text: String
        }
    }

    private let system: any SystemRings
    private let clock: any TimeSource
    private let url: URL
    private let zone: () -> TimeZone
    var hold: (() -> () -> Void)?
    private var book: Book
    private var last: Task<Void, Never>?
    private var newestLook = 0
    private let began: Date

    init(
        system: any SystemRings, clock: any TimeSource, paths: SukraraPaths,
        zone: @escaping () -> TimeZone = { .current }
    ) {
        self.system = system
        self.clock = clock
        self.zone = zone
        began = clock.now
        url = paths.appSupport.appending(path: "sensor-notices.json", directoryHint: .notDirectory)
        book = (try? Data(contentsOf: url)).flatMap { try? JSONDecoder().decode(Book.self, from: $0) } ?? Book()
    }

    func settled() async { await last?.value }

    /// `sensor` nil: this iPhone reads none, or another phone has it now.
    func look(_ sensor: SensorInfo?, newest: Date?, _ settings: SensorEndSettings, night: (from: Int, to: Int)) {
        newestLook += 1
        let mine = newestLook
        let before = last
        let release = hold?()
        last = Task {
            await before?.value
            if mine == newestLook { await arrange(sensor, newest, settings, night) }
            release?()
        }
    }

    private func arrange(
        _ sensor: SensorInfo?, _ newest: Date?, _ settings: SensorEndSettings, _ night: (from: Int, to: Int)
    ) async {
        guard let sensor else { return await leaveAll() }
        let start = Date(timeIntervalSince1970: sensor.start)
        // its start is worked out anew with each connection: only a real step is another sensor
        if let known = book.start, abs(known.timeIntervalSince(start)) > 86_400 { await leaveAll() }
        let now = clock.now
        var next = book
        next.start = start
        let past = next.given.filter { $0.value.at <= now }
        let plan = SensorEndPlan(
            start: start, end: Date(timeIntervalSince1970: sensor.end),
            ended: sensor.endedAt.map { Date(timeIntervalSince1970: $0) }, newest: newest, night: night, zone: zone(),
            settings: settings)
        let told = past.values.filter(\.isEnd).map(\.at).max()
        let waits = next.given.values.filter { $0.isEnd && $0.at > now }.map(\.at).min()
        let due = plan.reminders(after: now) + plan.ends(from: now, told: told, began: began, waits: waits)
        var wanted: Set<String> = []
        for one in due {
            let id = Self.prefix + "\(one.note == .ended ? "ended" : "ends").\(Int(one.at.timeIntervalSince1970))"
            wanted.insert(id)
            let content = content(one, plan)
            let given = Book.Given(at: one.at, isEnd: one.note == .ended, text: content.title + "\n" + content.body)
            guard next.given[id] != given else { continue }
            let request = UNNotificationRequest(
                identifier: id, content: content,
                trigger: UNTimeIntervalNotificationTrigger(
                    timeInterval: max(1, one.at.timeIntervalSince(now)), repeats: false))
            // refused: asked again at the next look
            if await system.add(request) == nil { next.given[id] = given } else { next.given[id] = nil }
        }
        let gone = next.given.filter { $0.value.at > now && !wanted.contains($0.key) }.map(\.key)
        if !gone.isEmpty { system.removeWaiting(gone) }
        for id in gone { next.given[id] = nil }
        // one at a time on the Lock Screen, and *Sensor ended* no longer than it is true. The last end stays known
        let newestPast = past.max { $0.value.at < $1.value.at }?.key
        let sends = told.map { told in newest.map { $0 > told } ?? false } ?? false
        let old = past.filter { $0.key != newestPast || $0.value.isEnd && sends }.map(\.key)
        if !old.isEmpty { system.removeDelivered(old) }
        for id in old where next.given[id]?.at != told { next.given[id] = nil }
        save(next)
    }

    /// The sensor is another one, or none: nothing of it is told any more.
    private func leaveAll() async {
        guard book != Book() else { return }
        let ids = Array(book.given.keys)
        system.removeWaiting(ids)
        system.removeDelivered(ids)
        save(Book())
    }

    private func save(_ new: Book) {
        guard new != book else { return }
        book = new
        try? StoreFiles.write(JSONEncoder().encode(new), to: url)
    }

    private func content(_ due: SensorEndPlan.Due, _ plan: SensorEndPlan) -> UNMutableNotificationContent {
        let content = UNMutableNotificationContent()
        let at = Clock.time(plan.end, locale: L10n.regionLocale, zone: plan.zone)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = plan.zone
        let days =
            calendar.dateComponents(
                [.day], from: calendar.startOfDay(for: due.at), to: calendar.startOfDay(for: plan.end)
            ).day ?? 0
        var day = Date.FormatStyle(timeZone: plan.zone).weekday(.wide).day().month(.wide)
        day.locale = L10n.regionLocale
        switch due.note {
        case .ended:
            content.title = L10n.t("Sensor ended")
            content.body = L10n.t("No readings until you start a new sensor.")
        case .tonight:
            content.title = L10n.t("Sensor ends tonight at \(at)")
            content.body = L10n.t("Change it before bed")
        case .spare, .endsOn:
            content.title =
                switch days {
                case 0: L10n.t("Sensor ends today at \(at)")
                case 1: L10n.t("Sensor ends tomorrow at \(at)")
                default: L10n.t("Sensor ends on \(plan.end.formatted(day)) at \(at)")
                }
            content.body =
                due.note == .spare ? L10n.t("Take your spare sensor with you") : L10n.t("Have a new sensor ready.")
        }
        content.sound = .default
        content.interruptionLevel = .active
        return content
    }
}
