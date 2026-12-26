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
    /// *Automatic Detection* of the insulin pens, and what is set about the pump.
    var pens = PenSettings()
    var pump = KeptPumpCare()
    /// *Upload Interval* of sharing, in minutes; nil = this isn't about it, and it stays.
    var uploadsEvery: Int?
    /// The same of LibreView.
    var libreViewEvery: Double?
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
        /// What it has for this iPhone, by the ids of the schema.
        var used: [String] = []
        /// What it has for this iPhone with a value that can't be.
        var broken: [String] = []
        /// What stays as it is: things only Android has, and what is each phone's own (`FiledSettings.Area`).
        var stays: [String] = []
        /// What is no setting of this version.
        var unknown = 0

        var count: Int { used.count }
        var unused: Int { broken.count + stays.count + unknown }
        var hasAlerts: Bool { used.contains(SettingsFile.alerts) }
    }

    /// The card's settings, by their ids in the schema.
    private static let numbers: [(id: String, at: WritableKeyPath<LookFacts, Int> & Sendable)] = [
        ("graph.band.veryLow", \.config.bands.veryLow), ("graph.band.low", \.config.bands.low),
        ("graph.band.tight", \.config.bands.tight), ("graph.band.high", \.config.bands.high),
        ("graph.band.veryHigh", \.config.bands.veryHigh), ("graph.band.extremelyHigh", \.config.bands.extremelyHigh),
        ("graph.hours", \.config.hours), ("graph.gridHours", \.config.gridHours),
        ("sensor.countdownHours", \.config.countdownHours),
    ]
    private static let switches: [(id: String, at: WritableKeyPath<LookFacts, Bool> & Sendable)] = [
        ("graph.ringMarks", \.config.ringMarks), ("graph.side", \.config.side), ("graph.last", \.config.lastOn),
        ("graph.sensorTime", \.config.sensorTime), ("graph.columnCrown", \.config.columnCrown),
    ]
    /// The Live Activity's own: Android's glucose notification is the same place, the first key of each.
    private static let placeHours = "graph.hours.place"
    private static let placeCount = "graph.metricsCount.place"
    private static let placeParts: [(id: String, at: WritableKeyPath<PlaceOverrides, Bool?> & Sendable)] = [
        ("graph.sensorTime.place", \.sensor), ("graph.setTime.place", \.set), ("graph.reservoir.place", \.reservoir),
        ("graph.battery.place", \.battery),
    ]
    private static let unit = "general.unit"
    /// What only an iPhone has has no key of Android's: its own, in a store of its own.
    private static let watch = "watch.opensOn"
    private static let onlyHere = [watch: (store: "iphone", key: "watchOpensOn")]
    fileprivate static let alerts = "alerts.on"
    private static let sensorEnd = "sensor.reminders"
    private static let uploads = "sharing.nostrInterval"
    private static let libreView = "apps.libreviewInterval"
    private static let pens: [(id: String, at: WritableKeyPath<PenSettings, Double> & Sendable)] = [
        ("pens.primeBelow", \.primeBelow), ("pens.primeBefore", \.primeBefore), ("pens.cluster", \.cluster),
        ("pens.pending", \.pending), ("pens.offer", \.offer), ("pens.match", \.match),
        ("pens.matchUnits", \.matchUnits), ("pens.matchShare", \.matchShare),
    ]
    private static let sets = "pump.sets"
    private static let setReminders = "pump.setReminders"
    private static let clockPrompt = "pump.clockPrompt"
    private static let clockApart = "pump.clockApartMin"

    /// The schema's rows the file carries from here: every one an iPhone has a place for is among them, or is named in
    /// the contract as staying.
    static var ids: Set<String> {
        Set(
            numbers.map(\.id) + switches.map(\.id) + LookText.all.map(\.id) + LookHours.all.map(\.id) + pens.map(\.id)
                + LookPump.ids + placeParts.map(\.id)
        )
        .union([
            unit, watch, alerts, sensorEnd, uploads, libreView, placeHours, placeCount, sets, setReminders,
            clockPrompt,
            clockApart,
        ])
    }

    /// `store`, `key` in the file.
    private static func place(_ id: String) -> (store: String, key: String)? {
        if let own = onlyHere[id] { return own }
        guard let row = SettingsSpec.settings.first(where: { $0.id == id }) else { return nil }
        let parts = row.android.split(separator: ":", maxSplits: 1).map(String.init)
        // a setting of several places has a key for each
        return parts.count == 2 ? (parts[0], String(parts[1].prefix { $0 != "," })) : nil
    }

    /// The schema's id of each `store:key` that Android writes. Of a setting of several places the first is the Live Activity's; the
    /// others are the widgets'. Of many settings in one value (all the alerts') the first stands for them, as `alerts` does.
    private static let byPlace: [String: String] = {
        var all = Dictionary(uniqueKeysWithValues: onlyHere.map { ("\($1.store):\($1.key)", $0) })
        for row in SettingsSpec.settings {
            let parts = row.android.split(separator: ":", maxSplits: 1).map(String.init)
            guard parts.count == 2 else { continue }
            for (n, key) in parts[1].split(separator: ",").enumerated() {
                let place = "\(parts[0]):\(key)"
                if all[place] == nil { all[place] = n > 0 && row.id.hasSuffix(".place") ? "widget.overrides" : row.id }
            }
        }
        return all
    }()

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
        for one in LookPump.values(settings.look.config) { put(one.id, one.value) }
        if let every = settings.uploadsEvery { put(uploads, every) }
        put(unit, settings.look.unit.rawValue)
        if let watch = settings.look.watchOpensOn { put(Self.watch, watch.rawValue) }
        put(placeHours, settings.look.place.hours ?? 0)
        put(placeCount, settings.look.place.slots.map(String.init) ?? "same")
        for one in placeParts { put(one.id, settings.look.place[keyPath: one.at].map { $0 ? "on" : "off" } ?? "same") }
        if let every = settings.libreViewEvery { put(libreView, every) }
        for one in pens { put(one.id, settings.pens[keyPath: one.at]) }
        // "" = none, as Android keeps it
        let theirs = SetConfig(settings.pump.sets).json
        put(sets, theirs.isEmpty ? "" : try JSONSerialization.jsonObject(with: Data(theirs.utf8)))
        put(setReminders, try JSONSerialization.jsonObject(with: JSONEncoder().encode(settings.pump.reminders)))
        put(clockPrompt, settings.pump.clockPrompt)
        put(clockApart, settings.pump.clockApartMin)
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

        /// Takes what the file has for `id`, if it is something this can be.
        func take(_ id: String, _ take: (Any) -> Bool) {
            guard let said = value(id) else { return }
            if take(said) { found.used.append(id) } else { found.broken.append(id) }
        }
        // a switch is a number too for JSONSerialization
        func number(_ said: Any) -> Double? { (said as? NSNumber).flatMap { $0.isSwitch ? nil : $0.doubleValue } }
        func isOn(_ said: Any) -> Bool? { (said as? NSNumber).flatMap { $0.isSwitch ? $0.boolValue : nil } }
        func format(_ id: String) -> NumberSpec? {
            SettingsSpec.settings.first { $0.id == id }?.number.flatMap { SettingsSpec.numbers[$0] }
        }

        take(alerts) { said in
            guard let said = said as? [String: Any], !said.isEmpty,
                let theirs = try? JSONSerialization.data(withJSONObject: said),
                let read = try? JSONDecoder().decode(AlertSettings.self, from: theirs)
            else { return false }
            found.settings.alerts = keeping(now.alerts, in: read)
            if read != found.settings.alerts { found.stays.append("alerts.rings") }
            return true
        }
        take(sensorEnd) { said in
            guard let said = said as? [String: Any] else { return false }
            found.settings.sensorEnd = reminders(said, over: now.sensorEnd)
            return true
        }
        take(unit) { said in
            guard let unit = (said as? String).flatMap(GlucoseUnit.init(rawValue:)) else { return false }
            found.settings.look.unit = unit
            return true
        }
        take(watch) { said in
            guard let said = (said as? String).flatMap(WatchOpensOn.init(rawValue:)) else { return false }
            found.settings.look.watchOpensOn = said
            return true
        }
        for one in numbers {
            take(one.id) { said in
                guard let said = number(said), let format = format(one.id) else { return false }
                found.settings.look[keyPath: one.at] = Int(format.coerce(said).rounded())
                return true
            }
        }
        for one in switches {
            take(one.id) { said in
                guard let on = isOn(said) else { return false }
                found.settings.look[keyPath: one.at] = on
                return true
            }
        }
        for one in LookText.all {
            take(one.id) { ($0 as? String).map { one.take(&found.settings.look.config, $0) } ?? false }
        }
        for one in LookHours.all {
            take(one.id) { said in
                guard let said = number(said) else { return false }
                one.take(&found.settings.look.config, said)
                return true
            }
        }
        for one in LookPump.switches {
            take(one.id) { said in
                guard let on = isOn(said) else { return false }
                found.settings.look.config[keyPath: one.at] = on
                return true
            }
        }
        for id in LookPump.counts.map(\.id) + LookPump.amounts.map(\.id) {
            take(id) { number($0).map { LookPump.take(id, $0, &found.settings.look.config) } ?? false }
        }
        take(placeHours) { said in
            guard let said = number(said) else { return false }
            let hours = Int(SettingsSpec.placeHours.coerce(said).rounded())
            found.settings.look.place.hours = hours == 0 ? nil : min(hours, ActivityCard.mostHours)
            return true
        }
        take(placeCount) { said in
            guard let said = said as? String, said == "same" || Int(said).map((0...3).contains) == true else {
                return false
            }
            found.settings.look.place.slots = Int(said)
            return true
        }
        for one in placeParts {
            take(one.id) { said in
                guard let said = said as? String, ["same", "on", "off"].contains(said) else { return false }
                found.settings.look.place[keyPath: one.at] = said == "same" ? nil : said == "on"
                return true
            }
        }
        take(sets) { said in
            // a set that can't be is left out, as in what is kept (`KeptPumpCare.checked`)
            if said as? String == "" {
                found.settings.pump.sets = []
                return true
            }
            guard said is [Any], let theirs = try? JSONSerialization.data(withJSONObject: said) else { return false }
            found.settings.pump.sets = SetConfig(json: String(decoding: theirs, as: UTF8.self)).sets
            return true
        }
        take(setReminders) { said in
            guard let said = said as? [String: Any] else { return false }
            found.settings.pump.reminders = reminders(ofASet: said)
            return true
        }
        take(clockPrompt) { said in
            guard let on = isOn(said) else { return false }
            found.settings.pump.clockPrompt = on
            return true
        }
        take(clockApart) { said in
            guard let said = number(said) else { return false }
            found.settings.pump.clockApartMin = Int(SettingsSpec.clockApart.coerce(said).rounded())
            return true
        }
        for one in pens {
            take(one.id) { said in
                guard let said = number(said), let format = format(one.id) else { return false }
                found.settings.pens[keyPath: one.at] = format.coerce(said)
                return true
            }
        }
        take(uploads) { said in
            guard let said = number(said) else { return false }
            found.settings.uploadsEvery = Int(SettingsSpec.nostrInterval.coerce(said))
            return true
        }
        take(libreView) { said in
            guard let said = number(said) else { return false }
            found.settings.libreViewEvery = SettingsSpec.libreViewInterval.coerce(said)
            return true
        }

        for (store, all) in stores {
            for key in (all as? [String: Any] ?? [:]).keys {
                guard let id = byPlace["\(store):\(key)"] else {
                    found.unknown += 1
                    continue
                }
                if !found.used.contains(id), !found.broken.contains(id), !found.stays.contains(id) {
                    found.stays.append(id)
                }
            }
        }
        found.stays.sort()
        return found
    }

    /// `new` with what no file changes as it is `now`: by whose settings a follower alerts, and where the alarms ring. All the rest
    /// has its page here, and the sheet names it before it holds (`FiledSettings`, `QuieterFile`).
    static func keeping(_ now: AlertSettings, in new: AlertSettings) -> AlertSettings {
        var new = new
        (new.source, new.rings, new.ringsPump) = (now.source, now.rings, now.ringsPump)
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

    /// Android's shape too (`SetReminderSettings`): what isn't said there is the standard.
    private static func reminders(ofASet said: [String: Any]) -> SetReminders {
        var new = SetReminders()
        if let on = said["on"] as? Bool { new.on = on }
        if let daily = said["daily"] as? Bool { new.daily = daily }
        if let list = said["reminders"] as? [[String: Any]] {
            new.set(
                list.filter { $0["hours"] == nil }.compactMap { one in
                    let days = one["days"] as? Int ?? 0, minute = one["minute"] as? Int ?? SetReminders.Reminder.evening
                    return (0...Int(SettingsSpec.reminderDays.max)).contains(days) && (0..<1440).contains(minute)
                        ? .init(days: days, minute: minute) : nil
                })
        }
        return new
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
