// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import AppKit
    import SukraraAlerts
    import SukraraCore
    import SukraraGraph
    import SukraraShare
    import SwiftUI

    /// The example day of every picture people see (the website, the README, the stores): made up, one story told twice,
    /// by someone with a pen and by someone with a pump. A quiet night, breakfast at 8:05 and its rise, a mild low at
    /// 11:30 (15 g of carbs), lunch at 13:55 to about 200 (a small correction, or the pump's own), sport at 16:00 and
    /// dinner at 18:52. It's 19:00; the low's pictures are drawn at 11:27. The glucose and the pump are the synthetic pump's day (`SyntheticPump`: auto mode, a
    /// set changed at 12:30, a Temp Target and a pause during sport), so no value is off its own line.
    enum ShowcaseDay {
        static var nowOfDay = SyntheticPump.nowOfDay

        /// The made-up glucose at `t`, where now is the day's `nowOfDay`; every earlier day a little different.
        static func glucose(_ t: Int64, now: Int64) -> Double {
            let midnight = now - nowOfDay
            let k = Double(SyntheticPump.floorDiv(t - midnight, 86_400))
            let s = Double(t - midnight) - k * 86_400
            let g = SyntheticPump.gl(s)
            return k == 0 ? g : 112 + (g - 112) * (1 + 0.38 * sin(k * 1.7)) + 9 * sin(k * 0.9) + 6 * sin(s / 60 / 37)
        }

        static func readings(now: Int64, days: Int, every: Int64) -> [Reading] {
            stride(from: now - Int64(days) * 86_400, through: now - 40, by: Int64.Stride(every)).map { start in
                // the newest one is 40 seconds old
                let t = start + (now - 40 - start) % every
                return Reading(
                    t: Date(timeIntervalSince1970: TimeInterval(t)), mgdl: Int(glucose(t, now: now).rounded()))
            }
        }

        static func treatments(now: Int64, pump: Bool) -> [Treatment] {
            func at(_ h: Int64, _ m: Int64) -> Int64 { now - nowOfDay + SyntheticPump.hm(h, m) }
            let meals: [(Int64, Double, Double)] = zip(SyntheticPump.meals, [45.0, 60, 55]).map {
                (now - nowOfDay + $0.0, $0.1, $1)
            }
            var out: [Treatment] = []
            for (i, meal) in meals.enumerated() {
                // a pen gives half units
                let units = pump ? meal.1 : (meal.1 * 2).rounded() / 2
                out.append(Treatment(id: "rapid-\(i)", k: .rapid, a: units, t: meal.0, u: 1, o: .phone))
                out.append(Treatment(id: "carbs-\(i)", k: .carbs, a: meal.2, t: meal.0, u: 1, o: .phone))
            }
            out.append(Treatment(id: "low", k: .carbs, a: 15, t: at(11, 28), u: 1, o: .phone))
            if !pump {
                out.append(Treatment(id: "correction", k: .rapid, a: 1, t: at(15, 10), u: 1, o: .phone))
                out.append(Treatment(id: "long", k: .long, a: 16, t: at(8, 0), u: 1, o: .phone))
            }
            out.append(
                Treatment(
                    id: "note", k: .note, a: 0, t: at(16, 0),
                    n: AppLanguage.forced?.rawValue == "es" ? "Paseo" : "Walk", u: 1, o: .phone))
            return out.filter { $0.t <= now }.sorted { $0.t < $1.t }
        }
    }

    /// `sukrara-snap showcase <dir>` (`showcase-es`): the pictures of the example day, light and dark, and
    /// `showcase-low` (`showcase-low-es`) the low's panel, muted once the carbs are eaten. Offline, nothing posted or stored; a debug build's only (`#if DEBUG`).
    public enum ShowcaseSnapshots {
        /// Makes it the story's now (19:00, or the low's 11:27) by moving this process's time zone, with the
        /// clock and numbers of the language, whatever this Mac's are.
        public static func setClock(low: Bool, spanish: Bool) {
            UserDefaults.standard.setVolatileDomain(
                [
                    "AppleLocale": spanish ? "es_ES" : "en_US", "AppleICUForce24HourTime": spanish,
                    "AppleICUForce12HourTime": !spanish,
                ], forName: UserDefaults.argumentDomain)
            if low { ShowcaseDay.nowOfDay = SyntheticPump.hm(11, 27) }
            let seconds = Int(Date().timeIntervalSince1970) % 86_400
            var minutes = Int(ShowcaseDay.nowOfDay) / 60 - seconds / 60
            if minutes < -12 * 60 { minutes += 24 * 60 }
            if minutes > 13 * 60 { minutes -= 24 * 60 }
            setenv(
                "TZ", String(format: "GMT%@%02d%02d", minutes < 0 ? "-" : "+", abs(minutes) / 60, abs(minutes) % 60), 1)
            NSTimeZone.resetSystemTimeZone()
        }

        /// The card and widgets alone, by name: `sukrara-snap` draws them (`ShowcaseCards`).
        public typealias Cards = (_ data: CardData, _ config: GraphConfig, _ pump: Bool, _ dark: Bool) -> [(
            String, CGImage?
        )]

        public static func render(to dir: URL, cards: Cards) throws -> Int {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            var n = 0
            func panel(_ model: AppModel, _ links: PanelLinks, _ scroll: ChartScroll = ChartScroll()) -> some View {
                VStack(alignment: .leading, spacing: 8) {
                    MenubarStrip(title: model.menubarTitle)
                    PanelView(model: model, links: links, scroll: scroll)
                }
            }
            func save(_ name: String, _ view: some View, dark: Bool) throws {
                let drawn = view.environment(\.colorScheme, dark ? .dark : .light)
                    .background(Color(nsColor: .windowBackgroundColor))
                try WindowSnapshots.png(drawn, appearance: dark ? .darkAqua : .aqua)
                    .write(to: dir.appending(path: "\(name)-\(dark ? "dark" : "light").png"))
                n += 1
            }
            if ShowcaseDay.nowOfDay != SyntheticPump.nowOfDay {
                let (model, links) = app(pump: false)
                model.alerts?.perform(.mute(.low, minutes: 30))
                model.alerts?.refreshUI()
                for dark in [false, true] { try save("pen-low-panel", panel(model, links), dark: dark) }
                return n
            }
            for pump in [false, true] {
                let who = pump ? "pump" : "pen"
                let (model, links) = app(pump: pump)
                for dark in [false, true] {
                    let theme = dark ? "dark" : "light"
                    for (name, image) in cards(model.cardData, model.graph, pump, dark) {
                        guard let image,
                            let data = NSBitmapImageRep(cgImage: image).representation(using: .png, properties: [:])
                        else { throw WindowSnapshots.SnapError.render }
                        try data.write(to: dir.appending(path: "\(who)-\(name)-\(theme).png"))
                        n += 1
                    }
                    try save("\(who)-panel", panel(model, links), dark: dark)
                    guard !pump else { continue }
                    // the graph scrolled back to breakfast, the low and lunch
                    let lunch = Date().timeIntervalSince1970 - 2.5 * 3600
                    try save(
                        "pen-panel-scrolled", panel(model, links, ChartScroll(end: lunch, span: 9 * 3600)), dark: dark)
                    try save(
                        "pen-treatments",
                        TreatmentsView(model: links.treatments, add: {}).frame(width: 460, height: 470), dark: dark)
                    try save(
                        "pen-treatment-add",
                        AddTreatmentView(
                            focus: .note, quiet: { _, _, _ in L10n.t("Highs quiet for \(Durations.text(60))") },
                            save: { _, _ in }, cancel: {}
                        ).filled(TreatmentForm.Fields(rapid: "6", carbs: "55")), dark: dark)
                }
            }
            let report = ReportModel(store: InMemorySettingsStore(), app: reportApp())
            report.days = 90
            report.countNow()
            for dark in [false, true] {
                try save("report", ReportView(model: report), dark: dark)
            }
            return n
        }

        private static func plan(_ services: ServicesPlan) -> LaunchPlan {
            LaunchPlan(
                mode: .normal, services: services,
                data: .isolated(
                    root: FileManager.default.temporaryDirectory.appending(path: "sukrara-snap-\(UUID().uuidString)")))
        }

        private static func reportApp() -> AppModel {
            let app = AppModel(plan: plan(.none))
            app.apply(
                readings: ShowcaseDay.readings(now: Int64(Date().timeIntervalSince1970), days: 90, every: 300))
            return app
        }

        /// A Mac with everything set up that follows Marta's phone nearby.
        private static func app(pump: Bool) -> (AppModel, PanelLinks) {
            let now = Int64(Date().timeIntervalSince1970)
            var settings = AlertSettings()
            settings.source = .own
            let alerts = AlertController(
                settings: settings, clock: SystemClock(), store: MemoryAlertState(), notifier: SilentNotifier(),
                wake: NoWake())
            let model = AppModel(plan: plan(.all), alerts: alerts)
            let treatments = ShowcaseDay.treatments(now: now, pump: pump)
            var snapshot = FollowerSnapshot.empty
            snapshot.link = .following(wearer: "Marta", canWrite: true)
            // a Libre 3 reads every minute, the pump's sensor every 5
            snapshot.readings = ShowcaseDay.readings(now: now, days: 8, every: pump ? 300 : 60)
            snapshot.treatments = treatments
            snapshot.nearby = .connected(phone: "Marta's phone")
            snapshot.relaysConnected = 3
            let start = Int(now) - 5 * 86_400
            snapshot.sensor = WearerSensor(start: start, end: start + 15 * 86_400, warmupEnd: start + 3600)
            model.apply(snapshot)
            if pump {
                model.showPump(SyntheticPump.info(.pump), SyntheticPump.day(now, kind: .pump, states: []))
                model.closeRingsTip()
            }
            alerts.refreshUI()
            model.notificationPermission = .allowed
            let setup = SetupModel(
                settings: SettingsModel(
                    store: InMemorySettingsStore(), follow: FollowModel(status: .notFollowing, actions: nil),
                    version: "0.12.0"))
            setup.flow = SetupFlow(
                states: Dictionary(uniqueKeysWithValues: SetupFlow.Step.allCases.map { ($0, .done) }))
            let log = TreatmentsModel(
                rows: treatments.reversed().map { .init(treatment: $0, delivery: nil) }, canWrite: true, actions: nil)
            log.wearer = "Marta"
            log.isFollowing = true
            log.readings = { model.allReadings }
            let links = PanelLinks(
                setup: setup, treatments: log, openSetup: {}, openFollow: {}, openAddTreatment: {}, openTreatments: {},
                openReport: {}, openSettings: {}, openSettingsPane: { _ in })
            return (model, links)
        }
    }
#endif
