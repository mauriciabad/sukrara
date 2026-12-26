// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// The person's own settings of this iPhone, whatever a followed person's do while they show.
nonisolated struct OwnSettings: Codable, Equatable, Sendable {
    var look = LookFacts()
    var alerts = AlertSettings()
    var sensorEnd = SensorEndSettings()
    /// *Upload Interval* of sharing, in minutes; nil = this isn't about it, and it stays.
    var uploadsEvery: Int?
}

/// The settings as a file: Android's own (`SettingsTransfer`, contracts/settings/settings-file.json), so that either
/// app takes the other's. A value's place in it is its Android store and key (contracts/settings/settings.json); a
/// value goes through the same checks as anywhere else, and one it doesn't have stays as it is here. Accounts, the
/// source, who follows and the sensor are no settings and never in it.
nonisolated enum SettingsFile {
    static let kind = "sukrara-settings"
    static let version = 1
    /// A bigger file isn't read.
    static let mostBytes = 1_000_000
    /// Its own go seven deep. Hundreds, which nobody's app wrote, would take more stack than a thread has to be read.
    static let mostLevels = 20

    /// What a file would change.
    struct Found: Equatable, Sendable {
        /// The file as it was: read over the settings of another moment it gives others (`FileDesk.again`).
        var file: Data
        var settings: OwnSettings
        /// How many settings it has for this iPhone.
        var count = 0
        /// Those of things this iPhone doesn't have.
        var unused = 0
        var hasAlerts = false
    }

    /// The card's settings, by their ids in the schema.
    private static let numbers: [(id: String, at: WritableKeyPath<LookFacts, Int> & Sendable)] = [
        ("graph.band.veryLow", \.config.bands.veryLow), ("graph.band.low", \.config.bands.low),
        ("graph.band.tight", \.config.bands.tight), ("graph.band.high", \.config.bands.high),
        ("graph.band.veryHigh", \.config.bands.veryHigh), ("graph.band.extremelyHigh", \.config.bands.extremelyHigh),
        ("graph.hours", \.config.hours), ("graph.gridHours", \.config.gridHours),
    ]
    private static let switches: [(id: String, at: WritableKeyPath<LookFacts, Bool> & Sendable)] = [
        ("graph.ringMarks", \.config.ringMarks), ("graph.side", \.config.side), ("graph.last", \.config.lastOn),
        ("graph.sensorTime", \.config.sensorTime), ("graph.columnCrown", \.config.columnCrown),
    ]
    /// The Live Activity's own: Android's glucose notification is the same place, the first key of each.
    private static let placeHours = "graph.hours.place"
    private static let placeCount = "graph.metricsCount.place"
    private static let placeSensor = "graph.sensorTime.place"
    private static let unit = "general.unit"
    private static let alerts = "alerts.on"
    private static let sensorEnd = "sensor.reminders"
    private static let uploads = "sharing.nostrInterval"

    /// The schema's rows the file carries from here: every one an iPhone has a place for is among them, or is named in
    /// the contract as staying.
    static var ids: Set<String> {
        Set(numbers.map(\.id) + switches.map(\.id) + LookText.all.map(\.id) + LookHours.all.map(\.id))
            .union([unit, alerts, sensorEnd, uploads, placeHours, placeCount, placeSensor])
    }

    /// `store`, `key` in the file.
    private static func place(_ id: String) -> (store: String, key: String)? {
        guard let row = SettingsSpec.settings.first(where: { $0.id == id }) else { return nil }
        let parts = row.android.split(separator: ":", maxSplits: 1).map(String.init)
        // a setting of several places has a key for each
        return parts.count == 2 ? (parts[0], String(parts[1].prefix { $0 != "," })) : nil
    }

    static func name(_ day: Date, _ zone: TimeZone = .current) -> String {
        "sukrara-settings-\(day.formatted(Date.ISO8601FormatStyle(timeZone: zone).year().month().day())).json"
    }

    static func write(_ settings: OwnSettings, app: String) throws -> Data {
        var stores: [String: [String: Any]] = [:]
        func put(_ id: String, _ value: Any) {
            guard let at = place(id) else { return }
            stores[at.store, default: [:]][at.key] = value
        }
        for one in numbers { put(one.id, settings.look[keyPath: one.at]) }
        for one in switches { put(one.id, settings.look[keyPath: one.at]) }
        for one in LookText.all { put(one.id, one.read(settings.look.config)) }
        for one in LookHours.all { put(one.id, one.read(settings.look.config)) }
        if let every = settings.uploadsEvery { put(uploads, every) }
        put(unit, settings.look.unit.rawValue)
        put(placeHours, settings.look.place.hours ?? 0)
        put(placeCount, settings.look.place.slots.map(String.init) ?? "same")
        put(placeSensor, settings.look.place.sensor.map { $0 ? "on" : "off" } ?? "same")
        put(alerts, try JSONSerialization.jsonObject(with: settings.alerts.encoded()))
        put(sensorEnd, try JSONSerialization.jsonObject(with: JSONEncoder().encode(settings.sensorEnd)))
        let root: [String: Any] = ["kind": kind, "v": version, "app": app, "settings": stores]
        return try JSONSerialization.data(
            withJSONObject: root, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
    }

    /// What `data` would make of `now`. Throws `ImportRefusal.notSettings`.
    static func read(_ data: Data, over now: OwnSettings) throws -> Found {
        guard data.count <= mostBytes, isFlat(data),
            let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any], root["kind"] as? String == kind
        else { throw ImportRefusal.notSettings }
        let stores = root["settings"] as? [String: Any] ?? [:]
        var found = Found(file: data, settings: now)
        func value(_ id: String) -> Any? { place(id).flatMap { (stores[$0.store] as? [String: Any])?[$0.key] } }

        for one in numbers {
            // a switch is a number too for JSONSerialization
            guard let said = value(one.id) as? NSNumber, !said.isSwitch,
                let format = SettingsSpec.settings.first(where: { $0.id == one.id })?.number.flatMap({
                    SettingsSpec.numbers[$0]
                })
            else { continue }
            found.settings.look[keyPath: one.at] = Int(format.coerce(said.doubleValue).rounded())
            found.count += 1
        }
        for one in switches {
            guard let said = value(one.id) as? NSNumber, said.isSwitch else { continue }
            found.settings.look[keyPath: one.at] = said.boolValue
            found.count += 1
        }
        for one in LookText.all {
            guard let said = value(one.id) as? String, one.take(&found.settings.look.config, said) else {
                continue
            }
            found.count += 1
        }
        for one in LookHours.all {
            guard let said = value(one.id) as? NSNumber, !said.isSwitch else { continue }
            one.take(&found.settings.look.config, said.doubleValue)
            found.count += 1
        }
        if let said = (value(unit) as? String).flatMap(GlucoseUnit.init(rawValue:)) {
            found.settings.look.unit = said
            found.count += 1
        }
        if let said = value(placeHours) as? NSNumber, !said.isSwitch {
            let hours = Int(SettingsSpec.placeHours.coerce(said.doubleValue).rounded())
            found.settings.look.place.hours = hours == 0 ? nil : min(hours, ActivityCard.mostHours)
            found.count += 1
        }
        if let said = value(placeCount) as? String, said == "same" || Int(said).map((0...3).contains) == true {
            found.settings.look.place.slots = Int(said)
            found.count += 1
        }
        if let said = value(placeSensor) as? String, ["same", "on", "off"].contains(said) {
            found.settings.look.place.sensor = said == "same" ? nil : said == "on"
            found.count += 1
        }
        if let said = value(uploads) as? NSNumber, !said.isSwitch {
            found.settings.uploadsEvery = Int(SettingsSpec.nostrInterval.coerce(said.doubleValue))
            found.count += 1
        }
        if let said = value(alerts) as? [String: Any], !said.isEmpty,
            let theirs = try? JSONSerialization.data(withJSONObject: said),
            let read = try? JSONDecoder().decode(AlertSettings.self, from: theirs)
        {
            found.settings.alerts = keeping(now.alerts, in: read)
            found.count += 1
            found.hasAlerts = true
        }
        if let said = value(sensorEnd) as? [String: Any] {
            found.settings.sensorEnd = reminders(said, over: now.sensorEnd)
            found.count += 1
        }
        let all = stores.values.reduce(0) { $0 + (($1 as? [String: Any])?.count ?? 0) }
        found.unused = max(0, all - found.count)
        return found
    }

    /// `new` with what no file changes as it is `now`: by whose settings a follower alerts, where the alarms ring, and
    /// what an iPhone has no page for (the schema's rows without an iPhone's place). Nobody could see there that an
    /// alert waits or stays away, nor turn it back.
    static func keeping(_ now: AlertSettings, in new: AlertSettings) -> AlertSettings {
        var new = new
        (new.source, new.rings, new.ringsPump) = (now.source, now.rings, now.ringsPump)
        // how long a low near its level waits is chosen on its own page: nobody would see that a file changed it
        (new.persistence, new.notificationActions) = (now.persistence, now.notificationActions)
        (new.pump, new.sensorEnded, new.highCheck) = (now.pump, now.sensorEnded, now.highCheck)
        return new
    }

    /// Not deeper than `mostLevels`; what isn't JSON is found out when it is read.
    private static func isFlat(_ data: Data) -> Bool {
        var (level, isText, isEscaped) = (0, false, false)
        for byte in data {
            if isEscaped {
                isEscaped = false
            } else if isText {
                if byte == UInt8(ascii: "\\") { isEscaped = true } else if byte == UInt8(ascii: "\"") { isText = false }
            } else if byte == UInt8(ascii: "\"") {
                isText = true
            } else if byte == UInt8(ascii: "{") || byte == UInt8(ascii: "[") {
                level += 1
                if level > mostLevels { return false }
            } else if byte == UInt8(ascii: "}") || byte == UInt8(ascii: "]") {
                level -= 1
            }
        }
        return true
    }

    /// Android's shape has the same names, and some more.
    private static func reminders(_ said: [String: Any], over now: SensorEndSettings) -> SensorEndSettings {
        var new = now
        if let list = said["reminders"] as? [[String: Any]] {
            new.set(
                list.compactMap { one in
                    let days = one["days"] as? Int ?? 0, minute = one["minute"] as? Int ?? 0,
                        hours = one["hours"] as? Int
                    if let hours, hours > 0 {
                        return Double(hours) <= SettingsSpec.reminderHours.max && days == 0 && minute == 0
                            ? .init(days: 0, minute: 0, hours: hours) : nil
                    }
                    return (0...Int(SettingsSpec.reminderDays.max)).contains(days) && (0..<1440).contains(minute)
                        ? .init(days: days, minute: minute) : nil
                })
        }
        if let evening = said["evening"] as? Bool { new.evening = evening }
        if let hours = said["endedRepeatHours"] as? Double {
            new.endedRepeatHours = Int(SettingsSpec.endedRepeatHours.coerce(hours))
        }
        return new
    }
}

nonisolated extension NSNumber {
    fileprivate var isSwitch: Bool { CFGetTypeID(self) == CFBooleanGetTypeID() }
}
