// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import Synchronization
import Testing

@testable import PhoneModel

/// What a file is said to make quieter against what the alert rules themselves ring (`AlertEngine`): every value there is
/// in the alerts' settings, changed alone. Whatever rings less often, later or more softly, now or once something is
/// turned on, is said before *Use*. That nothing is said for what gets louder, `SettingsFileTests` looks at.
struct QuieterFileTests {
    // MARK: what is changed

    /// One value in the settings as they are stored, found there and not listed here: one that is added later is changed too.
    nonisolated struct Part: CustomTestStringConvertible, Sendable {
        var path: [String]
        var name: String { path.joined(separator: ".") }
        var testDescription: String { name }

        static let all: [Part] = {
            func parts(_ value: Any, _ path: [String]) -> [Part] {
                guard let dictionary = value as? [String: Any] else { return [Part(path: path)] }
                return dictionary.sorted { $0.key < $1.key }.flatMap { parts($0.value, path + [$0.key]) }
            }
            return parts(json(Base.loud.rules), [])
        }()

        /// `rules` with other values there, as a file would bring them.
        func changed(_ rules: AlertSettings) -> [AlertSettings] {
            let old = json(rules)
            let value = path.reduce(old as Any?) { ($0 as? [String: Any])?[$1] }
            return others(value).map { other in
                let data = try? JSONSerialization.data(withJSONObject: Self.put(other, at: path[...], in: old))
                return SettingsFile.keeping(rules, in: AlertSettings.decode(data ?? Data()))
            }
        }

        private func others(_ value: Any?) -> [Any] {
            guard let number = value as? NSNumber else {
                return ["none", "soft", "pump", "low", "own", "wearer", ""]
            }
            if CFGetTypeID(number) == CFBooleanGetTypeID() { return [!number.boolValue] }
            let now = number.doubleValue
            return switch path.last {
            case "repeatMin": [0, 2 * now, now / 2]
            case "rate": [now - 0.5, now + 0.5]
            case "from", "to": [now - 60, now + 60]
            default: [now - 10, now + 10]
            }
        }

        private static func put(_ value: Any, at path: ArraySlice<String>, in all: [String: Any]) -> [String: Any] {
            guard let first = path.first else { return all }
            var all = all
            all[first] =
                path.count == 1 ? value : put(value, at: path.dropFirst(), in: all[first] as? [String: Any] ?? [:])
            return all
        }

        private static func json(_ rules: AlertSettings) -> [String: Any] {
            (try? JSONSerialization.jsonObject(with: rules.encoded())) as? [String: Any] ?? [:]
        }
        private func json(_ rules: AlertSettings) -> [String: Any] { Self.json(rules) }
    }

    /// No file changes them, for an iPhone has no page where they could be seen (`SettingsFile.keeping`).
    private static let stay: [String] = [
        "source", "rings", "ringsPump", "pump", "sensorEnded", "highCheck", "persistence.", "escalation.",
        "notificationActions.",
    ]
    /// Changed alone they make nothing quieter: a very low is never off at night.
    private static let harmless: Set<String> = ["v", "sounds.shuffle", "night.alerts.very_low.on"]

    /// What the settings are before the file.
    nonisolated enum Base: CaseIterable {
        /// Everything on, with a night of its own that is on.
        case loud
        /// The same with that night off, and every alert an alarm.
        case nightOff
        /// Only the mildest alerts are on, as alarms, by day and at night: the others would take their place.
        case mildOnly
        /// The night was turned on once and left as it came. One sound for every alert. No automatic mutes, nor in the one
        /// before.
        case plainNight
        case allOff

        /// As they come out of the file they are kept in.
        var rules: AlertSettings { .decode(made.encoded()) }

        private var made: AlertSettings {
            var rules = AlertSettings()
            for kind in AlertKind.allCases {
                rules[kind].on = true
                rules[kind].repeatMin = 10
                rules[kind].alarm = rules[kind].alarm || kind == .noData || kind == .high || self == .nightOff
                if self != .plainNight { rules.sounds.kinds[kind.rawValue] = "quest" }
            }
            if self == .mildOnly || self == .plainNight {
                for mute in AutomaticMute.allCases { rules[keyPath: mute.rule].on = false }
            }
            guard self != .plainNight else {
                rules[.veryLow].alarm = false
                rules.night.set = true
                return rules
            }
            rules.night = rules.nightOrDay
            rules.night.set = true
            rules.night.on = self != .nightOff
            rules.night[.low].threshold = 75
            rules.night[.veryHigh].alarm = true
            rules.night[.high].alarm = self == .nightOff
            if self == .mildOnly {
                for kind in [AlertKind.veryLow, .veryHigh, .extremelyHigh] {
                    rules[kind].on = false
                    rules[kind].alarm = false
                    rules.night[kind] = rules[kind]
                }
                for kind in [AlertKind.low, .high] {
                    rules[kind].alarm = true
                    rules.night[kind].alarm = true
                }
            }
            rules.on = self != .allOff
            return rules
        }
    }

    // MARK: whose settings

    /// The rules of a moment to come: `own` as this iPhone's, and what was turned on since. Nobody looks at a file then.
    private struct World {
        let name: String
        var isLater = false
        /// By the followed person's settings.
        var isHers = false
        let inForce: (AlertSettings) -> AlertSettings
    }

    /// The person with the sensor: alerts as a whole, the night, or an alert that is off is turned on later.
    private static func worlds(of new: AlertSettings) -> [World] {
        var worlds = [World(name: "now") { $0 }]
        if !new.on { worlds.append(World(name: "alerts on", isLater: true) { $0.with { $0.on = true } }) }
        if !new.night.applies {
            worlds.append(
                World(name: "the night on", isLater: true) { rules in
                    rules.with {
                        $0.on = $0.on || !new.on
                        $0.turnNight(on: true)
                    }
                })
        }
        worlds.append(World(name: "all on", isLater: true) { rules in rules.with { $0.turnOn(whatIsOffIn: new) } })
        return worlds
    }

    /// Somebody who follows by the followed person's settings; `hers` before and after she turned everything on. And this
    /// iPhone's own once she isn't followed any more.
    private static func worldsOfAFollower(of new: AlertSettings) -> [World] {
        let hers = AlertSettings()
        let mirrored = { (hers: AlertSettings) in
            { (own: AlertSettings) in own.inUse(from: .wearer, wearer: WearerSettings(hers)) }
        }
        var herAll = hers
        herAll.turnOn(whatIsOffIn: hers)
        return [
            World(name: "hers", isHers: true, inForce: mirrored(hers)),
            World(name: "hers, all on", isLater: true, isHers: true) { own in
                mirrored(herAll)(own.with { $0.on = $0.on || !new.on })
            },
        ] + worlds(of: new).map { World(name: "own, " + $0.name, isLater: true, inForce: $0.inForce) }
    }

    // MARK: the tests

    @Test(arguments: Part.all, [false, true]) func everyPartAlone(_ part: Part, follows: Bool) async {
        var changes = 0
        var said = 0
        // hers are the levels, so fewer of them differ
        for base in follows ? [.loud, .nightOff, .plainNight, .allOff] : Base.allCases {
            let old = base.rules
            for new in part.changed(old) where new != old {
                changes += 1
                let worlds = follows ? Self.worldsOfAFollower(of: new) : Self.worlds(of: new)
                let quieter = QuieterFile(
                    from: OwnSettings(alerts: old), to: OwnSettings(alerts: new), alarmsAllowed: true,
                    inForce: worlds[0].inForce)
                if !quieter.isEmpty { said += 1 }
                // off before, and on with the file: it was no louder at any time
                guard old.on || !new.on else { continue }
                for world in worlds {
                    let isSaid = quieter.asked != nil || !quieter.ways.isEmpty || world.isLater && !quieter.isEmpty
                    guard !isSaid else { continue }
                    let isQuieter = await Situation.isQuieter(
                        world.inForce(old), world.inForce(new), follows: world.isHers)
                    #expect(!isQuieter, "\(part.name), \(base), \(world.name): quieter, and not said")
                }
            }
        }
        if Self.stay.contains(where: { part.name == $0 || $0.hasSuffix(".") && part.name.hasPrefix($0) }) {
            #expect(changes == 0, "a file changes it, and no page shows it")
        } else if Self.harmless.contains(part.name) {
            #expect(said == 0)
        } else {
            #expect(changes > 0 && said > 0, "new: can it make an alert quieter? Then the sheet has to say it")
        }
    }

    /// At 50 a low rang like an alarm. *Very Low* is turned on, more softly, and takes its place: louder on paper only.
    @Test func aSofterOneTakesThePlaceOfALow() {
        var old = AlertSettings()
        old[.veryLow].on = false
        old[.low].alarm = true
        func said(_ change: (inout AlertSettings) -> Void) -> [String] {
            var new = old
            change(&new)
            return QuieterWay.all(old, to: new).map {
                let change = Words.change($0, .mgdl)
                return "\(Words.name($0)): \(change.then), now \(change.now ?? "")"
            }
        }
        let veryLow = AlertRule(on: true, threshold: 55, repeatMin: 15)
        #expect(
            said { $0[.veryLow] = veryLow } == ["Very Low: Notification · every 15 min, now Low · Alarm · every 5 min"])
        #expect(said { $0[.veryLow].on = true } == [], "an alarm too, and as often")
        // both on: it reaches further up
        old[.veryLow] = AlertRule(on: true, threshold: 55, repeatMin: 5)
        #expect(said { $0[.veryLow].threshold = 60 } == ["Very Low: Notification, now Low · Alarm"])
        #expect(said { $0[.veryLow].threshold = 50 } == ["Very Low: 50 mg/dL or less, now 55 mg/dL or less"])
        // only at night
        old.turnNight(on: true)
        #expect(said { $0.night[.veryLow].threshold = 60 } == ["Very Low at Night: Notification, now Low · Alarm"])
    }

    /// With all alerts off the sensor's reminders still come: that there are fewer is said beside it, and what the alerts
    /// will be like once they are on again.
    @Test func allOffSaysTheRestToo() {
        let old = OwnSettings()
        var new = old
        new.alerts.on = false
        func quieter() -> QuieterFile { QuieterFile(from: old, to: new, alarmsAllowed: true) { $0 } }
        #expect(quieter().asked?.what.allOff == true && quieter().ways.isEmpty && quieter().later.isEmpty)
        new.sensorEnd.set([])
        #expect(quieter().ways.map(\.what) == [.fewerReminders])
        new.alerts[.low].threshold = 60
        #expect(quieter().later.map(\.when) == [.turnedOn])
        #expect(quieter().later.first?.ways.map(Words.name) == ["Low"])
    }
}

// MARK: - what rings

/// A stretch of time at home, played through the rules.
private nonisolated struct Situation: Sendable {
    enum Step: Sendable {
        case reading(Double, rate: Double? = nil)
        case tick
        case logs(TreatmentKind)
    }

    /// Minutes after midnight, and between the steps.
    var from: Int
    var every = 10
    var steps: [Step]

    private static let day = [12 * 60, 60]
    /// Beside the ends of the night, which a file may move.
    private static let edges = [21 * 60 + 25, 22 * 60 + 25, 6 * 60 + 25, 7 * 60 + 25]

    static let all: [Situation] = {
        func stay(_ mgdl: Double, _ from: Int, rate: Double? = nil, steps: Int = 3) -> Situation {
            Situation(from: from, steps: Array(repeating: .reading(mgdl, rate: rate), count: steps))
        }
        func silence(_ from: Int, ticks: Int) -> Situation {
            // from within range: after a low no readings told sooner than 15 min take the place of its repeats, which
            // docs/FEATURES.md says
            Situation(from: from, steps: [.reading(110)] + Array(repeating: .tick, count: ticks))
        }
        var all: [Situation] = []
        for from in day {
            for mgdl in [39.0, 50, 57, 62, 67, 72, 77, 82, 175, 185, 245, 255, 295, 305, 501] {
                all.append(stay(mgdl, from))
            }
            for rate in [-2.7, -2.2, -1.7, 1.7, 2.2, 2.7] { all.append(stay(110, from, rate: rate, steps: 2)) }
            all.append(silence(from, ticks: 6))
        }
        for from in edges {
            for mgdl in [50.0, 72, 190, 260] { all.append(stay(mgdl, from, steps: 2)) }
            all.append(silence(from - 60, ticks: 7))
        }
        // the automatic mutes are the same at night: carbs and a low, insulin and a high, and back into range by itself, a
        // reading a minute, from well outside
        let carbs: [Step] = [.logs(.carbs)] + Array(repeating: .reading(65), count: 6)
        let insulin: [Step] = [.logs(.rapidInsulin)] + Array(repeating: .reading(210), count: 8)
        let falls = (0..<50).map { Step.reading(330 - 3.5 * Double($0)) }
        let rises = (0..<30).map { Step.reading(41 + 1.2 * Double($0)) }
        all.append(Situation(from: day[0], every: 5, steps: carbs))
        all.append(Situation(from: day[0], steps: insulin))
        all += [falls, rises].map { Situation(from: day[0], every: 1, steps: $0) }
        return all
    }()

    private struct Ring: Sendable { var minute: Int, reach: Reach }

    private func rings(_ rules: AlertSettings, follows: Bool) -> [Ring] {
        let zone = TimeZone(identifier: "UTC")!
        // a midnight in UTC
        let midnight = Date(timeIntervalSince1970: 1_800_057_600)
        var engine = AlertEngine(context: AlertContext(settings: rules, timeZone: zone, wearersOwn: !follows))
        var rung: [Ring] = []
        for (i, step) in steps.enumerated() {
            let minute = i * every
            let at = midnight.addingTimeInterval(TimeInterval((from + minute) * 60))
            let input: AlertInput =
                switch step {
                case .reading(let mgdl, let rate): .reading(GlucoseSample(at: at, mgdl: mgdl, rate: rate, held: rate))
                case .tick: .tick
                case .logs(let kind): .treatments([AlertTreatment(kind: kind, at: at)])
                }
            for case .fire(let one) in engine.handle(input, at: at) {
                let isNight = rules.night.isActive(at: at, in: zone)
                rung.append(Ring(minute: minute, reach: rules.reach(one.kind, atNight: isNight, alarmsAllowed: true)))
            }
        }
        return rung
    }

    /// Asked for again and again: the settings before the file, and those that something else leaves as they are.
    private static let known = Mutex<[Data: [[Ring]]]>([:])

    private static func rung(by rules: AlertSettings, follows: Bool) -> [[Ring]] {
        let key = rules.encoded() + [follows ? 1 : 0]
        if let known = known.withLock({ $0[key] }) { return known }
        let rung = all.map { $0.rings(rules, follows: follows) }
        known.withLock { $0[key] = rung }
        return rung
    }

    /// Somewhere fewer have come with `new` by some minute, of those at least as loud. Beside the main thread, for it is
    /// many days of alerts.
    @concurrent static func isQuieter(_ old: AlertSettings, _ new: AlertSettings, follows: Bool) async -> Bool {
        guard old != new else { return false }
        return zip(rung(by: old, follows: follows), rung(by: new, follows: follows)).contains { before, after in
            [Reach.silent, .notification, .alarm].contains { reach in
                before.contains { ring in
                    func count(_ rings: [Ring]) -> Int { rings.count { $0.minute <= ring.minute && $0.reach >= reach } }
                    return count(after) < count(before)
                }
            }
        }
    }
}

extension AlertSettings {
    fileprivate func with(_ change: (inout AlertSettings) -> Void) -> AlertSettings {
        var new = self
        change(&new)
        return new
    }

    /// Everything that is off in `new` is turned on.
    fileprivate mutating func turnOn(whatIsOffIn new: AlertSettings) {
        if !new.on { on = true }
        if !new.night.applies { turnNight(on: true) }
        for kind in AlertKind.allCases {
            if !new[kind].on { self[kind].on = true }
            if !new.nightOrDay[kind].on { night[kind].on = true }
        }
    }
}
