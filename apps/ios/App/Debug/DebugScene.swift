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
        case ordinary, saved, low, veryLow, afterCarbs, lowsMuted, muted, high
        case noReadings, bluetoothOff, sensorEnded, notificationsOff, warmUp
        case following, followingLow, followingQuiet, waiting, declined
        case firstStart, invited, starting, notConnected

        var id: Self { self }

        var name: String {
            switch self {
            case .ordinary: "Ordinary"
            case .saved: "A treatment just saved"
            case .low: "Low"
            case .veryLow: "Very low"
            case .afterCarbs: "Low, after 15g"
            case .lowsMuted: "Lows muted by hand"
            case .muted: "All muted"
            case .high: "High"
            case .noReadings: "No readings"
            case .bluetoothOff: "Bluetooth off"
            case .sensorEnded: "Sensor ended"
            case .notificationsOff: "Notifications off"
            case .warmUp: "Warm-up"
            case .following: "Following"
            case .followingLow: "Following, low"
            case .followingQuiet: "Following, quiet"
            case .waiting: "Waiting to be allowed"
            case .declined: "Declined"
            case .firstStart: "First start"
            case .invited: "First start with an invite"
            case .starting: "Starting"
            case .notConnected: "As a release build"
            }
        }

        static var atLaunch: DebugScene {
            UserDefaults.standard.string(forKey: "scene").flatMap(DebugScene.init) ?? .ordinary
        }

        /// The model showing it.
        func model() -> AppModel {
            if self == .notConnected { return AppModel(logic: UnconnectedLogic(), phone: UnconnectedPhone()) }
            let model = AppModel(logic: ScriptedLogic(self == .afterCarbs ? .low : self), phone: ScriptedPhone(self))
            // done as a person does it, so that *Undo* is there
            if self == .afterCarbs { Task { _ = await model.logCarbs(15) } }
            if self == .saved {
                let entries: [(kind: Treatment.Kind, amount: Double, note: String)] = [
                    (.rapid, 2, ""), (.carbs, 20, ""),
                ]
                Task { _ = await model.add(entries, at: Int64(Date.now.timeIntervalSince1970)) }
            }
            if self == .invited {
                model.opened = InviteFacts(link: "https://sukrara.mauri.app/join#example", by: "Ana")
            }
            return model
        }
    }

    /// The states a scene starts from.
    struct DebugFacts {
        var glucose = GlucoseFacts()
        var why = WhyFacts()
        var readings: [GraphReading] = []
        var sensor: SensorInfo?
        var treatments: [Treatment] = []
        var alerts = AlertFacts()
        var link = LinkFacts(me: "Alex")
        var source = SourceFacts(person: .yours, kind: .sensor)

        init(_ scene: DebugScene, now: Date) {
            let t = now.timeIntervalSince1970
            sensor = SensorInfo(start: t - 5 * 86400, end: t + 9 * 86400, warmupEnd: t - 5 * 86400 + 3600)
            alerts.rules[.veryLow].alarm = true
            switch scene {
            case .ordinary, .saved, .notificationsOff, .starting, .notConnected:
                readings = Self.readings(until: now, last: 108)
                treatments = Self.day(before: now)
            case .low, .veryLow:
                let kind: AlertKind = scene == .low ? .low : .veryLow
                readings = Self.readings(until: now, last: scene == .low ? 69 : 52)
                treatments = Self.night(before: now)
                alerts.active = [.init(kind: kind, firedAt: now)]
                alerts.card.status = .needed(.low)
            case .afterCarbs:
                readings = Self.readings(until: now, last: 69)
                let carbs = Self.entry(.carbs, 15, minutesAgo: 0, now)
                treatments = [carbs] + Self.night(before: now)
                quietLow(by: carbs, now)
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
            case .noReadings, .bluetoothOff, .sensorEnded:
                let last = now.addingTimeInterval(-25 * 60)
                readings = Self.readings(until: last, last: 138)
                treatments = Self.night(before: now)
                alerts.active = [.init(kind: .noData, firedAt: now)]
                why = WhyFacts(
                    state: scene == .noReadings
                        ? .sensorQuiet : scene == .bluetoothOff ? .bluetoothOff : .sensorEnded, since: last)
                if scene == .sensorEnded {
                    sensor = SensorInfo(
                        start: t - 14 * 86400, end: t - 25 * 60, warmupEnd: t - 13 * 86400, renew: .here,
                        endedAt: t - 25 * 60)
                }
            case .warmUp:
                let end = now.addingTimeInterval(42 * 60)
                sensor = SensorInfo(
                    start: t - 18 * 60, end: t + 14 * 86400, warmupEnd: end.timeIntervalSince1970)
                why = WhyFacts(state: .warmUp, until: end)
            case .following, .followingLow, .followingQuiet:
                follow(as: .following, now)
                readings = Self.readings(
                    until: scene == .followingQuiet ? now.addingTimeInterval(-34 * 60) : now,
                    last: scene == .followingLow ? 69 : 142)
                treatments = Self.night(before: now)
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
            case .firstStart, .invited: source = SourceFacts()
            }
        }

        mutating func follow(as state: LinkFacts.State, _ now: Date) {
            glucose = GlucoseFacts(whose: .theirs, name: "Ana")
            sensor = nil
            source = SourceFacts(person: .theirs, kind: .sukrara)
            link = LinkFacts(state: state, name: "Ana", me: "Marc", canWrite: true, heard: now)
            alerts.mirroring = true
        }

        /// What the logic will do by its rules, written down for one case: carbs quiet a low for 15 min.
        mutating func quietLow(by carbs: Treatment, _ now: Date) {
            let until = now.addingTimeInterval(15 * 60)
            alerts.active = [.init(kind: .low, firedAt: now)]
            alerts.quiets = [
                .init(
                    kind: .low,
                    reason: .treatment(.carbs, at: Date(timeIntervalSince1970: TimeInterval(carbs.t)), until: until))
            ]
            let mark = GraphMark(t: TimeInterval(carbs.t), k: "carbs", a: carbs.a, id: carbs.id)
            alerts.card = CardAlerts(
                status: .taken(.low, treatment: mark, until: until.timeIntervalSince1970),
                last: LastTreatment.Info(tr: mark, until: until.timeIntervalSince1970),
                muteEnds: [carbs.id: until.timeIntervalSince1970])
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
