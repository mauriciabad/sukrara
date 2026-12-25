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

    /// What a file would change.
    struct Found: Equatable, Sendable {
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
        ("graph.sensorTime", \.config.sensorTime),
    ]
    private static let count = "graph.metricsCount"
    private static let unit = "general.unit"
    private static let alerts = "alerts.on"
    private static let sensorEnd = "sensor.reminders"

    /// The schema's rows the file carries from here: every one an iPhone has a place for is among them, or is named in
    /// the contract as staying.
    static var ids: Set<String> {
        Set(numbers.map(\.id) + switches.map(\.id) + [count, unit, alerts, sensorEnd])
    }

    /// `store`, `key` in the file.
    private static func place(_ id: String) -> (store: String, key: String)? {
        guard let row = SettingsSpec.settings.first(where: { $0.id == id }) else { return nil }
        let parts = row.android.split(separator: ":", maxSplits: 1).map(String.init)
        return parts.count == 2 ? (parts[0], parts[1]) : nil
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
        put(count, String(settings.look.config.metricsShown))
        put(unit, settings.look.unit.rawValue)
        put(alerts, try JSONSerialization.jsonObject(with: settings.alerts.encoded()))
        put(sensorEnd, try JSONSerialization.jsonObject(with: JSONEncoder().encode(settings.sensorEnd)))
        let root: [String: Any] = ["kind": kind, "v": version, "app": app, "settings": stores]
        return try JSONSerialization.data(
            withJSONObject: root, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
    }

    /// What `data` would make of `now`. Throws `ImportRefusal.notSettings`.
    static func read(_ data: Data, over now: OwnSettings) throws -> Found {
        guard data.count <= mostBytes,
            let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any], root["kind"] as? String == kind
        else { throw ImportRefusal.notSettings }
        let stores = root["settings"] as? [String: Any] ?? [:]
        var found = Found(settings: now)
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
        if let said = (value(count) as? String).flatMap({ Int($0) }), (0...3).contains(said) {
            found.settings.look.config.metricsShown = said
            found.count += 1
        }
        if let said = (value(unit) as? String).flatMap(GlucoseUnit.init(rawValue:)) {
            found.settings.look.unit = said
            found.count += 1
        }
        if let said = value(alerts) as? [String: Any], !said.isEmpty,
            let theirs = try? JSONSerialization.data(withJSONObject: said),
            var read = try? JSONDecoder().decode(AlertSettings.self, from: theirs)
        {
            // of this iPhone, not of the file: by whose settings a follower alerts, and where the alarms ring
            (read.source, read.rings, read.ringsPump) = (now.alerts.source, now.alerts.rings, now.alerts.ringsPump)
            found.settings.alerts = read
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
