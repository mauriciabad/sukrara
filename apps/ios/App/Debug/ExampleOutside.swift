// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG && targetEnvironment(simulator)
    import Foundation
    import SukraraCore
    import SukraraGraph
    @preconcurrency import UserNotifications

    /// `-outside "low"`, with a scene or `-example`: that scene on the widgets and in the Live Activity, through the real
    /// `OutsideTheApp`; the same words in `tmp/next` with a push (`ExampleWake`) change it with the app in the background.
    /// `"low age=6"`: as it was that many minutes ago; `mmol`, `pump`: in mmol/L, with a pump; `"warmUp late"`: the warm-up
    /// over for half an hour, and no reading yet. Never on a person's iPhone: there made-up glucose doesn't leave the app.
    enum ExampleOutside {
        static func atLaunch() {
            guard let words = UserDefaults.standard.string(forKey: "outside") else { return }
            show(words)
            OutsideTheApp.shared.cameToFront()
        }

        /// `-notifies 5`: who asks in the scene is told by a real notification after that many seconds, and a tap on it
        /// answers as in the real app.
        static func notify(_ model: AppModel) async {
            let seconds = UserDefaults.standard.double(forKey: "notifies")
            guard seconds > 0 else { return }
            let center = UNUserNotificationCenter.current()
            _ = try? await center.requestAuthorization(options: [.alert, .sound])
            center.delegate = PhoneAlerts.shared
            let home = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
            let notices = SharingNotices(system: IPhoneRings.shared, paths: SukraraPaths(home: home))
            try? await Task.sleep(for: .seconds(seconds))
            model.tellsSharing = { notices.look($0, shown: $1) }
            PhoneAlerts.shared.openRequest = { [weak model] in model?.opensSharing = true }
            if let sharing = model.sharing { notices.look(sharing) }
        }

        static func show(_ words: String) {
            let words = words.split(whereSeparator: \.isWhitespace).map(String.init)
            guard let scene = words.first.flatMap(DebugScene.init) else { return }
            let age = words.first { $0.hasPrefix("age=") }.flatMap { Double($0.dropFirst(4)) } ?? 0
            let then = Date.now.addingTimeInterval(-60 * age)
            var facts = DebugFacts(scene, now: then)
            if words.contains("mmol") { facts.look.unit = .mmol }
            if words.contains("late"), let sensor = facts.sensor {
                let since = sensor.warmupEnd - (then.timeIntervalSince1970 - 1800)
                facts.sensor?.start -= since
                facts.sensor?.warmupEnd -= since
            }
            OutsideTheApp.shared.show(
                OutsideFacts(
                    card: .of(
                        readings: facts.readings, treatments: facts.treatments, sensor: facts.sensor,
                        alerts: facts.alerts.card, why: facts.why,
                        pump: words.contains("pump") ? pump(at: then) : .none, now: then),
                    newest: facts.readings.last.map {
                        Reading(t: Date(timeIntervalSince1970: $0.t), mgdl: Int($0.v))
                    },
                    why: facts.why, alerts: facts.alerts, glucose: facts.glucose, look: facts.look,
                    ownSensor: facts.source.kind == .sensor))
        }

        /// 2.4u active, and a bolus of 4u going in.
        private static func pump(at now: Date) -> PumpState {
            let t = Int64(now.timeIntervalSince1970) - 40
            var pump = PumpState()
            pump.source = PumpSourceInfo(
                id: "synthetic", model: "minimed_780g", algorithm: .pump,
                caps: PumpCaps(
                    liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: false,
                    sendsMax: true,
                    liveBolus: true), rank: .pump, everyS: 300, delayS: 0)
            pump.status = PumpStatus(
                t: t, model: "minimed_780g", algorithm: .pump,
                automation: PumpAutomation(state: .automatic, t: t),
                delivery: PumpDeliveryNow(kind: .automated, rate: 0.9, until: nil, t: t),
                iob: PumpIob(units: 2.4, counts: .bolus, t: t),
                bolus: PumpBolus(phase: .delivering, delivered: 1.6, programmed: 4, t: t))
            return pump
        }
    }
#endif
