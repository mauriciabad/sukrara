// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import Foundation
    import SukraraAlerts
    import SukraraCore
    import SukraraGraph

    /// Every state of the approved drawings, made up. Debug builds only: a release build has no value that isn't real.
    /// Picked in Settings › Debug, or at the start with `-scene low`.
    enum DebugScene: String, CaseIterable, Identifiable {
        case ordinary, saved, setChange, low, veryLow, afterCarbs, carbsAndStillLow, lowsMuted, muted, high
        case looking, lookingNew, notFound, connected, connectedLate
        case noReadings, longQuiet, elsewhere, taken, bluetoothOff, bluetoothRefused, sensorEnded, notificationsOff,
            warmUp, maintenance
        case following, followingLow, followingQuiet, followingReadOnly, otherPhone, waiting, declined
        case pump, pumpLate
        case firstStart, newSensor, invited, starting, notConnected

        var id: Self { self }

        var name: String {
            switch self {
            case .ordinary: "Ordinary"
            case .saved: "A treatment just saved"
            case .pump: "An insulin pump"
            case .pumpLate: "Its insulin suspended, the set late"
            case .setChange: "A set change, and what the pump gave"
            case .low: "Low"
            case .veryLow: "Very low"
            case .afterCarbs: "Low, after 15g"
            case .carbsAndStillLow: "Low, after 15g, lows not muted"
            case .lowsMuted: "Lows muted by hand"
            case .muted: "All muted"
            case .high: "High"
            case .looking: "Scanned, looking for the sensor"
            case .lookingNew: "New sensor, looking for it"
            case .notFound: "Scanned, not found"
            case .connected: "Scanned, connected"
            case .connectedLate: "Scanned, connected, no reading"
            case .noReadings: "No readings"
            case .longQuiet: "No readings for hours"
            case .elsewhere: "Sensor refused, then silent"
            case .taken: "Sensor read by another phone"
            case .bluetoothOff: "Bluetooth off"
            case .bluetoothRefused: "Bluetooth refused"
            case .sensorEnded: "Sensor ended"
            case .notificationsOff: "Notifications off"
            case .warmUp: "Warm-up"
            case .maintenance: "LibreView maintenance"
            case .following: "Following"
            case .followingLow: "Following, low"
            case .followingQuiet: "Following, quiet"
            case .followingReadOnly: "Following, may not add"
            case .otherPhone: "Your own, from your other phone"
            case .waiting: "Waiting to be allowed"
            case .declined: "Declined"
            case .firstStart: "First start"
            case .newSensor: "First start, a new sensor"
            case .invited: "First start with an invite"
            case .starting: "Starting"
            case .notConnected: "As a release build"
            }
        }

        static var atLaunch: DebugScene {
            UserDefaults.standard.string(forKey: "scene").flatMap(DebugScene.init) ?? .ordinary
        }

        var isFirstStart: Bool { self == .firstStart || self == .newSensor || self == .invited }

        /// The model showing it.
        func model(sharing: SharingScene = .atLaunch, upload: LibreViewScene = .atLaunch) -> AppModel {
            if self == .notConnected { return AppModel(logic: UnconnectedLogic(), phone: UnconnectedPhone()) }
            let model = AppModel(
                logic: ScriptedLogic(self == .afterCarbs ? .low : self, sharing: sharing, upload: upload),
                phone: ScriptedPhone(self))
            // done as a person does it, so that *Undo* is there
            if self == .afterCarbs || self == .carbsAndStillLow { Task { _ = await model.logCarbs(15) } }
            if self == .saved {
                let entries: [(kind: Treatment.Kind, amount: Double, note: String)] = [
                    (.rapid, 2, ""), (.carbs, 20, ""),
                ]
                Task { _ = await model.add(entries, at: Int64(Date.now.timeIntervalSince1970)) }
            }
            return model
        }
    }

    /// The states a scene starts from.
    struct DebugFacts {
        var accounts = AccountFacts()
        var glucose = GlucoseFacts(history: "example")
        var why = WhyFacts()
        var readings: [GraphReading] = []
        var sensor: SensorInfo?
        var treatments: [Treatment] = []
        var locks: [String: LogFacts.Lock] = [:]
        var alerts = AlertFacts()
        var link = LinkFacts(me: "Alex")
        var source = SourceFacts(person: .yours, kind: .sensor, pairing: .paired)
        var look = LookFacts()
        var sensorEnd = SensorEndSettings()

        init(_ scene: DebugScene, now: Date) {
            let t = now.timeIntervalSince1970
            sensor = SensorInfo(start: t - 5 * 86400, end: t + 9 * 86400, warmupEnd: t - 5 * 86400 + 3600)
            if UserDefaults.standard.string(forKey: "unit") == "mmol" { look.unit = .mmol }
            alerts.rules[.veryLow].alarm = true
            // with a sensor of its own no pump would ring for this glucose
            if [.pump, .pumpLate].contains(scene) { source = SourceFacts(person: .yours, kind: .careLink) }
            switch scene {
            case .ordinary, .saved, .notificationsOff, .starting, .notConnected, .pump, .pumpLate:
                readings = Self.readings(until: now, last: 108)
                treatments = Self.day(before: now)
            case .setChange:
                readings = Self.readings(until: now, last: 108)
                let given = Self.entry(.rapid, 2, minutesAgo: 95, now)
                treatments = [Self.entry(.site, 0, minutesAgo: 3, now), given] + Self.day(before: now)
                locks[given.id] = .pump
            case .low, .veryLow, .carbsAndStillLow:
                let kind: AlertKind = scene == .veryLow ? .veryLow : .low
                if scene == .carbsAndStillLow { alerts.rules.muteAfterCarbs.on = false }
                readings = Self.readings(until: now, last: scene == .veryLow ? 52 : 69)
                treatments = Self.night(before: now)
                alerts.active = [.init(kind: kind, firedAt: now)]
                alerts.card.status = .needed(.low)
            case .afterCarbs:
                readings = Self.readings(until: now, last: 69)
                let carbs = Self.entry(.carbs, 15, minutesAgo: 0, now)
                treatments = [carbs] + Self.night(before: now)
                alerts.active = [.init(kind: .low, firedAt: now)]
                quiet(.low, by: carbs, minutes: 15)
            case .lowsMuted:
                readings = Self.readings(until: now, last: 69)
                treatments = Self.night(before: now)
                let until = now.addingTimeInterval(30 * 60)
                alerts.active = [.init(kind: .low, firedAt: now)]
                alerts.quiets = [.init(kind: .low, reason: .muted(until: until))]
                alerts.card.status = .paused(.low, until: until.timeIntervalSince1970)
            case .muted:
                readings = Self.readings(until: now, last: 118)
                treatments = Self.day(before: now)
                let until = now.addingTimeInterval(3600)
                alerts.muteAll = .until(until)
                alerts.card.status = .muted(until: until.timeIntervalSince1970)
            case .high:
                readings = Self.readings(until: now, last: 214)
                treatments = Self.night(before: now)
                alerts.active = [.init(kind: .high, firedAt: now)]
                alerts.card.status = .needed(.high)
            case .noReadings, .longQuiet, .elsewhere, .taken, .bluetoothOff, .bluetoothRefused, .sensorEnded:
                // `-quietHours 14`: for so long
                let hours = UserDefaults.standard.double(forKey: "quietHours")
                let last = now.addingTimeInterval(scene == .longQuiet ? -3600 * (hours > 0 ? hours : 4) : -25 * 60)
                readings = Self.readings(until: last, last: 138)
                treatments = Self.night(before: now)
                alerts.active = [.init(kind: .noData, firedAt: now)]
                let state: WhyFacts.State =
                    switch scene {
                    case .elsewhere: .sensorElsewhere
                    case .taken: .sensorTaken
                    case .bluetoothOff: .bluetoothOff
                    case .bluetoothRefused: .bluetoothRefused
                    case .sensorEnded: .sensorEnded
                    default: .sensorQuiet
                    }
                why = WhyFacts(state: state, since: last)
                if scene == .sensorEnded {
                    sensor = SensorInfo(
                        start: t - 14 * 86400, end: t - 25 * 60, warmupEnd: t - 13 * 86400, renew: .here,
                        endedAt: t - 25 * 60)
                }
            case .looking, .lookingNew, .notFound, .connected, .connectedLate:
                let isNew = scene == .lookingNew
                let ready = now.addingTimeInterval(59 * 60)
                if isNew {
                    sensor = SensorInfo(start: t - 60, end: t + 14 * 86400, warmupEnd: ready.timeIntervalSince1970)
                }
                let link = FirstLink(
                    isConnected: scene == .connected || scene == .connectedLate,
                    isLate: scene == .notFound || scene == .connectedLate, tookOver: !isNew, ready: isNew ? ready : nil)
                why = WhyFacts(state: .connecting(link), isFirst: true)
            case .warmUp:
                let end = now.addingTimeInterval(42 * 60)
                sensor = SensorInfo(
                    start: t - 18 * 60, end: t + 14 * 86400, warmupEnd: end.timeIntervalSince1970)
                why = WhyFacts(state: .warmUp, until: end, isFirst: true)
            case .maintenance:
                readings = Self.readings(until: now.addingTimeInterval(-12 * 60), last: 118)
                treatments = Self.day(before: now)
                source = SourceFacts(person: .yours, kind: .libreLinkUp)
                sensor = nil
                why = WhyFacts(
                    state: .maintenance, since: now.addingTimeInterval(-12 * 60), until: now.addingTimeInterval(48 * 60)
                )
            case .otherPhone:
                follow(as: .following, whose: .yours, now)
                readings = Self.readings(until: now, last: 112)
                treatments = Self.day(before: now)
                lockAll()
            case .following, .followingLow, .followingQuiet, .followingReadOnly:
                follow(as: .following, now)
                link.canWrite = scene != .followingReadOnly
                readings = Self.readings(
                    until: scene == .followingQuiet ? now.addingTimeInterval(-34 * 60) : now,
                    last: scene == .followingLow ? 69 : 142)
                treatments = Self.night(before: now)
                lockAll()
                if scene == .followingLow {
                    alerts.active = [.init(kind: .low, firedAt: now)]
                    alerts.card.status = .needed(.low)
                }
                if scene == .followingQuiet {
                    link.heard = now.addingTimeInterval(-34 * 60)
                    link.path = .offline
                    alerts.active = [.init(kind: .noData, firedAt: now)]
                    why = WhyFacts(state: .wearerQuiet, since: link.heard)
                }
            case .waiting: follow(as: .requested(code: "4821"), now)
            case .declined: follow(as: .declined, now)
            case .firstStart, .newSensor, .invited:
                source = SourceFacts()
                sensor = nil
                if scene == .invited {
                    link.opened = InviteFacts(link: "https://sukrara.mauri.app/join#example", by: "Ana", of: "ana")
                }
            }
        }

        mutating func follow(as state: LinkFacts.State, whose: Whose = .theirs, _ now: Date) {
            // nothing of theirs is here before the yes, nor after the end
            let history = state == .following ? "example" : nil
            glucose = GlucoseFacts(whose: whose, name: whose == .theirs ? "Ana" : nil, history: history)
            sensor = nil
            source = SourceFacts(person: whose, kind: .sukrara)
            link = LinkFacts(
                state: state, of: "ana", name: whose == .theirs ? "Ana" : nil, me: "Marc", canWrite: true,
                heard: now)
            if state == .following {
                link.status = WearerStatus(
                    src: "sensor", st: "live", sensor: "libre3", at: Int(now.timeIntervalSince1970))
            }
            alerts.mirroring = state == .following
            alerts.settingsFromThem = true
        }

        /// None of the entries was logged on this phone.
        mutating func lockAll() { for entry in treatments { locks[entry.id] = .others } }

        /// What the logic will do by its rules, written down for one case: `entry` quiets what rings on `side`.
        mutating func quiet(_ side: AlertSide, by entry: Treatment, minutes: Double) {
            let at = TimeInterval(entry.t)
            let until = at + minutes * 60
            alerts.quiets = alerts.active.filter { $0.kind.side == side }.map {
                .init(
                    kind: $0.kind,
                    reason: .treatment(
                        entry.k, at: Date(timeIntervalSince1970: at), until: Date(timeIntervalSince1970: until)))
            }
            let mark = GraphMark(t: at, k: entry.k.rawValue, a: entry.a, id: entry.id)
            alerts.card = CardAlerts(
                status: .taken(side == .low ? .low : .high, treatment: mark, until: until),
                last: LastTreatment.Info(tr: mark, until: until), muteEnds: [entry.id: until])
        }

        // MARK: Made up

        /// A week that ends at `last`: calm for its last hour and a half, a low falling and a high rising.
        static func readings(until end: Date, last: Double) -> [GraphReading] {
            var week = RealisticSynthetic.readings(until: end.timeIntervalSince1970, days: 7)
            // the days before were less calm than the last one, so that the rings differ
            for i in week.indices.dropLast(1440) where week[i].v > 120 {
                week[i].v += ((week[i].v - 120) * 0.6).rounded()
            }
            let perMinute = last < 70 ? 1.3 : last > 180 ? -0.8 : 0.05
            let calm = 90.0
            let blend = 60.0
            for i in week.indices.suffix(Int(calm + blend)) {
                let before = Double(week.count - 1 - i)
                let path = last + perMinute * min(before, 45) + 4 * sin(before / 14) * min(before / 30, 1)
                let share = min(1, (calm + blend - before) / blend)
                let eased = share * share * (3 - 2 * share)
                week[i].v = (week[i].v * (1 - eased) + path * eased).rounded()
            }
            for i in week.indices.suffix(Int(calm + blend)) { week[i].rate = (week[i].v - week[i - 5].v) / 5 }
            return week
        }

        static func entry(_ kind: Treatment.Kind, _ amount: Double, minutesAgo: Double, _ now: Date, note: String = "")
            -> Treatment
        {
            let t = Int64(now.timeIntervalSince1970 - minutesAgo * 60)
            return Treatment(k: kind, a: amount, t: t, n: note, u: t * 1000, o: .phone)
        }

        static func day(before now: Date) -> [Treatment] {
            [
                entry(.rapid, 6, minutesAgo: 8, now), entry(.carbs, 55, minutesAgo: 8, now),
                entry(.note, 0, minutesAgo: 180, now, note: ExampleCard.note()),
                entry(.rapid, 1, minutesAgo: 230, now), entry(.rapid, 6.5, minutesAgo: 305, now),
                entry(.carbs, 60, minutesAgo: 305, now), entry(.carbs, 15, minutesAgo: 452, now),
                entry(.rapid, 5, minutesAgo: 655, now), entry(.carbs, 45, minutesAgo: 655, now),
                entry(.long, 16, minutesAgo: 658, now), entry(.carbs, 30, minutesAgo: 1280, now),
                entry(.rapid, 7, minutesAgo: 1590, now), entry(.long, 16, minutesAgo: 2098, now),
            ]
        }

        static func night(before now: Date) -> [Treatment] {
            [
                entry(.long, 12, minutesAgo: 735, now), entry(.carbs, 40, minutesAgo: 770, now),
                entry(.rapid, 4, minutesAgo: 775, now), entry(.carbs, 60, minutesAgo: 1110, now),
                entry(.rapid, 6, minutesAgo: 1115, now), entry(.carbs, 25, minutesAgo: 1580, now),
            ]
        }
    }
#endif
