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

    /// `sukrara-snap shell <dir>`: the menu bar title and the panel in the states a person meets, light + dark,
    /// with synthetic data and an alert controller on in-memory fakes (nothing is posted, stored or scheduled).
    public enum ShellSnapshots {
        public static func render(to dir: URL) throws -> Int {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            var n = 0
            // `SUKRARA_SNAP_ONLY=panel-nightscout`: only the scenes whose names start so
            let only = ProcessInfo.processInfo.environment["SUKRARA_SNAP_ONLY"]?.split(separator: ",").map(String.init)
            for (name, scene) in scenes() where only.map({ $0.contains { name.hasPrefix($0) } }) ?? true {
                for dark in [false, true] {
                    let view = scene.view
                        .environment(\.colorScheme, dark ? .dark : .light)
                        .background(Color(nsColor: .windowBackgroundColor))
                    let file = dir.appending(path: "\(name)-\(dark ? "dark" : "light").png")
                    try WindowSnapshots.png(view, appearance: dark ? .darkAqua : .aqua).write(to: file)
                    n += 1
                }
            }
            return n
        }

        struct Scene { var view: AnyView }

        /// A Nightscout source that only ever says `snapshot` (nothing is asked of any site).
        private actor StillNightscout: NightscoutSourcing {
            let snapshot: NightscoutSnapshot
            init(_ snapshot: NightscoutSnapshot) { self.snapshot = snapshot }
            func snapshots() -> AsyncStream<NightscoutSnapshot> {
                AsyncStream { $0.yield(snapshot) }
            }
            func set(_ config: NightscoutConfig?) {}
            func retry() {}
            func network(online: Bool) {}
            func timeChanged() {}
            func readings(since: Date) -> [Reading] { snapshot.readings.filter { $0.t >= since } }
            func write(_ treatment: Treatment) -> Bool { false }
            func forget() {}
            func move(from: String, to: String) {}
            func bringBack() {}
            func stopBringingBack() {}
            func pumpUpdates() -> AsyncStream<PumpUpdate> { AsyncStream { $0.finish() } }
        }

        /// A LibreLinkUp source that only ever says `snapshot` (nothing is asked of LibreLinkUp).
        private actor StillLibreLinkUp: LibreLinkUpSourcing {
            let snapshot: LibreLinkUpSnapshot
            init(_ snapshot: LibreLinkUpSnapshot) { self.snapshot = snapshot }
            func snapshots() -> AsyncStream<LibreLinkUpSnapshot> {
                AsyncStream { $0.yield(snapshot) }
            }
            func set(_ config: LibreLinkUpConfig?) {}
            func connect(email: String, password: String) -> LluConnectResult { .unreachable }
            func recheck(saved: String?) -> LluConnectResult { .unreachable }
            func signOut() {}
            func retry(byPerson: Bool) {}
            func network(online: Bool) {}
            func timeChanged() {}
            func readings(since: Date) -> [Reading] { snapshot.readings.filter { $0.t >= since } }
            func write(_ treatment: Treatment) -> Bool { false }
        }

        /// A Dexcom Share source that only ever says `snapshot` (nothing is asked of Dexcom).
        private actor StillDexcomShare: DexcomShareSourcing {
            let snapshot: DexcomShareSnapshot
            init(_ snapshot: DexcomShareSnapshot) { self.snapshot = snapshot }
            func snapshots() -> AsyncStream<DexcomShareSnapshot> { AsyncStream { $0.yield(snapshot) } }
            func set(_ config: DexcomShareConfig?) {}
            func connect(region: DexcomShare.Region, name: String, password: String) -> DexcomShareResult? { nil }
            func check() -> DexcomShareResult? { nil }
            func adopt(same: Bool) {}
            func drop() {}
            func signOut() {}
            func retry(byPerson: Bool) {}
            func network(online: Bool) {}
            func timeChanged() {}
            func readings(since: Date) -> [Reading] { snapshot.readings.filter { $0.t >= since } }
            func write(_ treatment: Treatment) -> Bool { false }
        }

        /// MiniMed's CareLink that only ever says `snapshot` (nothing is asked of CareLink).
        private actor StillCareLink: CareLinkSourcing {
            let snapshot: CareLinkSnapshot
            init(_ snapshot: CareLinkSnapshot) { self.snapshot = snapshot }
            func snapshots() -> AsyncStream<CareLinkSnapshot> { AsyncStream { $0.yield(snapshot) } }
            func set(_ config: CareLinkConfig?) {}
            func begin(country: String) -> CareLinkBegin { .unreachable }
            func finish(callback: URL?) -> CareLinkConnectResult { .cancelled }
            func recheck(saved: String?) -> CareLinkConnectResult { .unreachable }
            func signOut() {}
            func retry(byPerson: Bool) {}
            func network(online: Bool) {}
            func readings(since: Date) -> [Reading] { snapshot.readings.filter { $0.t >= since } }
            func write(_ treatment: Treatment) -> Bool { false }
        }

        static func scenes() -> [(String, Scene)] {
            let now = Date()
            let day = RealisticSynthetic.readings(until: now.timeIntervalSince1970 - 60, days: 1).map {
                Reading(t: Date(timeIntervalSince1970: $0.t), mgdl: Int($0.v.rounded()), sensorRate: $0.rate)
            }
            // a wearer whose phone reads the Dexcom app's notification, heard a minute ago
            let heard = Int(now.timeIntervalSince1970) - 60
            let dexcomSame = WearerStatus(src: "dexcomApp", st: WearerStatus.sameNumber, at: heard)
            let dexcomLive = WearerStatus(src: "dexcomApp", st: "live", at: heard)
            func ending(_ mgdl: Int, rate: Double, age: TimeInterval = 60) -> [Reading] {
                day.filter { $0.t < now.addingTimeInterval(-age - 240) }
                    + [Reading(t: now.addingTimeInterval(-age), mgdl: mgdl, sensorRate: rate)]
            }
            func steady(_ mgdl: Int) -> [Reading] {
                stride(from: 86_400.0, to: 120, by: -300).enumerated().map { i, ago in
                    Reading(t: now.addingTimeInterval(-ago), mgdl: i % 100 < 3 ? 200 : 118, sensorRate: 0)
                } + [Reading(t: now.addingTimeInterval(-60), mgdl: mgdl, sensorRate: 2.5)]
            }
            // the plan's data: a scratch folder name (nothing starts there: no `AppServices`)
            let root = FileManager.default.temporaryDirectory.appending(path: "sukrara-snap-\(UUID().uuidString)")
            let store = InMemorySettingsStore()
            let done = SetupFlow(states: [
                .welcome: .done, .follow: .done, .alerts: .done, .notifications: .done, .openAtLogin: .done,
            ])

            func scene(
                link: LinkState = .following(wearer: "Marta", canWrite: true), readings: [Reading],
                setup: SetupFlow = done, permission: NotificationPermission = .allowed,
                mode: LaunchMode = .normal, scroll: ChartScroll = ChartScroll(),
                keychainUnreadable: Bool = false, update: Updates.Reminder = .none, nearby: NearbyState? = nil,
                relays: Int? = 3, nightscout: NightscoutSnapshot? = nil, libreLinkUp: LibreLinkUpSnapshot? = nil,
                dexcomShare: DexcomShareSnapshot? = nil, careLink: CareLinkSnapshot? = nil,
                followUpdate: FollowerSession.FollowUpdate? = nil, wearerStatus: WearerStatus? = nil,
                firstUse: Date? = nil, pump: String? = nil,
                stopped: StopNews? = nil,
                sensorEnds: TimeInterval = 8 * 86400,
                act: (AlertController) -> Void = { _ in }
            ) -> Scene {
                var own = AlertSettings()
                own.source = .own
                let controller = AlertController(
                    settings: own, clock: SystemClock(), store: MemoryAlertState(), notifier: SilentNotifier(),
                    wake: NoWake())
                // the plan only decides what the panel says (nothing here starts a service: no `AppServices`); `.all`
                // shows the panel of a monitoring Mac, the fixture's the offline synthetic run
                let plan = LaunchPlan(
                    mode: mode, services: mode == .fixture ? .none : .all,
                    data: .isolated(root: root))
                let updates = Updates(engine: StillUpdater())
                if case .available(let version, let ready) = update { updates.found(version: version, ready: ready) }
                let model = AppModel(
                    plan: plan, alerts: controller, updates: updates, nightscout: nightscout.map(StillNightscout.init),
                    libreLinkUp: libreLinkUp.map(StillLibreLinkUp.init),
                    dexcomShare: dexcomShare.map(StillDexcomShare.init), careLink: careLink.map(StillCareLink.init))
                if let careLink {
                    // MiniMed (CareLink) as the source: its readings and the sensor's end
                    model.sourceKind = .miniMed
                    model.careLinkConfig = CareLinkConfig(patient: "")
                    model.apply(FollowerSnapshot.empty)
                    model.apply(careLink: careLink)
                }
                if let libreLinkUp {
                    // LibreLinkUp as the source: its readings and the sensor's serial and start
                    model.sourceKind = .libreLinkUp
                    model.libreLinkUpConfig = LibreLinkUpConfig(patient: "p")
                    model.apply(FollowerSnapshot.empty)
                    model.apply(libreLinkUp: libreLinkUp)
                }
                if let dexcomShare {
                    // Dexcom Share as the source: its readings (it says nothing of the sensor)
                    model.sourceKind = .dexcomShare
                    model.dexcomShareConfig = DexcomShareConfig(account: dexcomShare.account)
                    model.apply(FollowerSnapshot.empty)
                    model.apply(dexcomShare: dexcomShare)
                }
                if let nightscout {
                    // a Nightscout site as the source: its readings and its Sensor Start's life
                    model.sourceKind = .nightscout
                    model.nightscoutConfig = NightscoutConfig(site: "https://ns.example.org", secret: "")
                    model.apply(FollowerSnapshot.empty)
                    model.apply(nightscout: nightscout)
                }
                var snapshot = FollowerSnapshot.empty
                snapshot.link = link
                snapshot.readings = readings
                snapshot.keychainUnreadable = keychainUnreadable
                snapshot.nearby = nearby
                snapshot.relaysConnected = relays
                snapshot.update = followUpdate
                snapshot.wearerStatus = wearerStatus
                let start = Int(now.timeIntervalSince1970 + sensorEnds) - 14 * 86400
                snapshot.sensor = WearerSensor(start: start, end: start + 14 * 86400, warmupEnd: start + 3600)
                if nightscout == nil && libreLinkUp == nil && dexcomShare == nil && careLink == nil {
                    model.apply(snapshot)
                }
                if let pump {
                    let nowS = Int64(now.timeIntervalSince1970)
                    model.showPump(
                        SyntheticPump.info(.pump), SyntheticPump.day(nowS, kind: .pump, states: ["bolus", pump]))
                }
                act(controller)
                controller.refreshUI()
                model.notificationPermission = permission
                // the card guide's tip (#303) only where a scene says when Sukrara was first used here
                model.firstUse = firstUse
                model.stops = stopped.map { StopKeeper.showing($0, directory: root) }
                let setupModel = SetupModel(
                    settings: SettingsModel(
                        store: store, follow: FollowModel(status: .notFollowing, actions: nil), version: "0.12.0"))
                setupModel.flow = setup
                let treatments = TreatmentsModel(rows: [], canWrite: false, actions: nil)
                treatments.isFollowing = link.isFollowing
                if case .following(_, true) = link { treatments.canWrite = true }
                let links = PanelLinks(
                    setup: setupModel, treatments: treatments, openSetup: {}, openFollow: {},
                    openAddTreatment: {},
                    openTreatments: {}, openReport: {}, openSettings: {}, openSettingsPane: { _ in })
                return Scene(
                    view: AnyView(
                        VStack(alignment: .leading, spacing: 8) {
                            MenubarStrip(title: model.menubarTitle)
                            PanelView(model: model, links: links, scroll: scroll)
                        }))
            }

            // the title alone, as a following Mac draws it for a reading (#8: its inks on every kind of bar)
            func title(
                _ readings: [Reading], style: MenubarStyle = MenubarStyle(), unit: GlucoseUnit = .mgdl,
                arrows: ArrowStyle = .turning
            )
                -> MenubarTitle
            {
                let controller = AlertController(
                    settings: AlertSettings(), clock: SystemClock(), store: MemoryAlertState(),
                    notifier: SilentNotifier(),
                    wake: NoWake())
                let plan = LaunchPlan(
                    mode: .normal, services: .all,
                    data: .isolated(root: root))
                let model = AppModel(plan: plan, alerts: controller)
                model.menubarStyle = style
                model.unit = unit
                var snapshot = FollowerSnapshot.empty
                snapshot.link = .following(wearer: "Marta", canWrite: true)
                snapshot.readings = readings
                model.apply(snapshot)
                model.graph.arrows = arrows
                controller.refreshUI()
                return model.menubarTitle
            }
            // the last 3 hours lead to the value (Sukrara Aura's made-up hours, SPEC §3: v(k) = g − 40·rate·(1 −
            // e^(−k/40)) + 24·(1 − e^(−k/45))²·sin(k/28 + 0.6), k minutes before the reading), with a missed reading
            func leading(_ mgdl: Int, rate: Double, age: TimeInterval = 60) -> [Reading] {
                let g = Double(mgdl)
                let hours = stride(from: 180.0, to: 0, by: -5).filter { $0 != 95 }.map { k -> Reading in
                    let v = g - 40 * rate * (1 - exp(-k / 40)) + 24 * pow(1 - exp(-k / 45), 2) * sin(k / 28 + 0.6)
                    return Reading(
                        t: now.addingTimeInterval(-age - k * 60), mgdl: Int(min(400, max(40, v)).rounded()),
                        sensorRate: rate)
                }
                return day.filter { $0.t < now.addingTimeInterval(-age - 181 * 60) } + hours
                    + [Reading(t: now.addingTimeInterval(-age), mgdl: mgdl, sensorRate: rate)]
            }
            let values = [
                leading(112, rate: -0.4), leading(50, rate: -1.6), leading(62, rate: -1.6), leading(210, rate: 1.2),
                leading(276, rate: 0.4), leading(320, rate: 1.2), leading(131, rate: 0, age: 12 * 60),
            ]
            func strips(_ style: MenubarStyle, unit: GlucoseUnit = .mgdl) -> Scene {
                let titles = values.map { title($0, style: style, unit: unit) }
                return Scene(
                    view: AnyView(
                        VStack(alignment: .leading, spacing: 6) {
                            ForEach(MenubarStrip.Ground.allCases, id: \.self) { ground in
                                HStack(spacing: 0) {
                                    ForEach(titles.indices, id: \.self) {
                                        MenubarStrip(title: titles[$0], ground: ground)
                                    }
                                }
                            }
                        }))
            }
            let inks = strips(MenubarStyle())
            // Arrow style › Stacked arrows (#295) and Arrow in steps: every band, ↓↓↓ … ↑↑↑ (none when steady) or
            // ⇊ … ⇈ at the band's angle, the arrow alone and with the sparkline, on every kind of bar
            let stackedValues = [
                leading(84, rate: -3.4), leading(96, rate: -2.4), leading(108, rate: -1.4), leading(120, rate: 0.2),
                leading(132, rate: 1.4), leading(150, rate: 2.4), leading(176, rate: 3.4),
            ]
            func stackedStrips(_ style: MenubarStyle, arrows: ArrowStyle = .stacked) -> Scene {
                let titles = stackedValues.map { title($0, style: style, arrows: arrows) }
                return Scene(
                    view: AnyView(
                        VStack(alignment: .leading, spacing: 6) {
                            ForEach(MenubarStrip.Ground.allCases, id: \.self) { ground in
                                HStack(spacing: 0) {
                                    ForEach(titles.indices, id: \.self) {
                                        MenubarStrip(title: titles[$0], ground: ground)
                                    }
                                }
                            }
                        }))
            }
            // every menu bar style (#258, #219): value text / pill when very low or very high / pill, coloured or in
            // the bar's ink, the arrow or the sparkline
            var styles: [(String, Scene)] = []
            for value in MenubarStyle.Value.allCases {
                for color in [true, false] {
                    for trend in MenubarStyle.Trend.allCases {
                        styles.append(
                            (
                                "menubar-style-\(value.rawValue)-\(color ? "color" : "ink")-\(trend.rawValue)",
                                strips(MenubarStyle(value: value, color: color, trend: trend))
                            ))
                    }
                }
            }
            // the pill's corners, every value a pill, in mg/dL (2 and 3 digits) and mmol/L (2.8, 13.9…)
            for corners in MenubarStyle.Corners.allCases {
                for unit in GlucoseUnit.allCases {
                    styles.append(
                        (
                            "menubar-corners-\(corners.rawValue)-\(unit.rawValue)",
                            strips(MenubarStyle(value: .pill, corners: corners), unit: unit)
                        ))
                }
            }

            // Nightscout as the source: a sensor its site started 30 min ago (warming, no reading since), and one that
            // started 16 days ago (ended a day ago; its last readings from before)
            func site(sensorAgo: TimeInterval, readings: [Reading]) -> NightscoutSnapshot {
                let start = Int(now.timeIntervalSince1970 - sensorAgo)
                return NightscoutSnapshot(
                    outcome: .ok, host: "ns.example.org", readings: readings, monitoring: true,
                    sensor: WearerSensor(start: start, end: start + 15 * 86_400, warmupEnd: start + 3600))
            }
            let nightscout: [(String, Scene)] = [
                (
                    "panel-nightscout-warming",
                    scene(
                        link: .notFollowing, readings: [],
                        nightscout: site(sensorAgo: 30 * 60, readings: ending(131, rate: 0, age: 45 * 60)))
                ),
                (
                    "panel-nightscout-ended",
                    scene(
                        link: .notFollowing, readings: [],
                        nightscout: site(sensorAgo: 16 * 86_400, readings: ending(140, rate: 0, age: 26 * 3600)))
                ),
                (
                    "panel-nightscout-live",
                    scene(
                        link: .notFollowing, readings: [],
                        nightscout: site(sensorAgo: 3 * 86_400, readings: ending(112, rate: -0.4, age: 120)))
                ),
            ]
            // LibreLinkUp as the source: live (its path badge), and a password LibreLinkUp refused (the reason)
            func llu(
                _ readings: [Reading], signInAgain: Bool = false, outcome: SourceHealth.Outcome? = nil,
                windows: [MaintenanceWindow] = []
            ) -> LibreLinkUpSnapshot {
                LibreLinkUpSnapshot(
                    email: "alex@example.com", signInAgain: signInAgain, patient: "p", name: "Ana Example",
                    running: true, outcome: outcome ?? (signInAgain ? .refused : .ok), readings: readings,
                    monitoring: true,
                    sensor: LluSensor(serial: "0D00ABC123", start: Int(now.timeIntervalSince1970) - 4 * 86_400),
                    windows: windows)
            }
            let libreLinkUp: [(String, Scene)] = [
                (
                    "panel-librelinkup-live",
                    scene(link: .notFollowing, readings: [], libreLinkUp: llu(ending(126, rate: 1.5, age: 70)))
                ),
                (
                    "panel-librelinkup-signedout",
                    scene(
                        link: .notFollowing, readings: [],
                        libreLinkUp: llu(ending(126, rate: 0, age: 35 * 60), signInAgain: true))
                ),
                // what is wrong on this Mac (#353): the Keychain won't give the account; its clock is behind
                (
                    "panel-librelinkup-keychain",
                    scene(
                        link: .notFollowing, readings: [],
                        libreLinkUp: {
                            var s = llu(ending(126, rate: 0, age: 35 * 60))
                            s.email = ""
                            s.outcome = nil
                            s.keychainUnreadable = true
                            return s
                        }())
                ),
                (
                    "panel-librelinkup-refused",
                    scene(
                        link: .notFollowing, readings: [],
                        libreLinkUp: {
                            var s = llu(ending(126, rate: 0, age: 35 * 60))
                            s.email = ""
                            s.outcome = nil
                            s.keychainUnreadable = true
                            s.keychainRefused = true
                            return s
                        }())
                ),
                (
                    "panel-librelinkup-lost",
                    scene(
                        link: .notFollowing, readings: [],
                        libreLinkUp: {
                            var s = llu(ending(126, rate: 0, age: 35 * 60), outcome: .refused)
                            s.email = ""
                            s.accountLost = true
                            return s
                        }())
                ),
                (
                    "panel-librelinkup-clock",
                    scene(
                        link: .notFollowing, readings: [],
                        libreLinkUp: {
                            var s = llu(ending(126, rate: 0, age: 180))
                            s.clockBehind = 12 * 60
                            return s
                        }())
                ),
                // LibreView's maintenance (docs/45): a wait with its end, never an error; then a window ahead
                (
                    "panel-librelinkup-maintenance",
                    scene(
                        link: .notFollowing, readings: [],
                        libreLinkUp: llu(
                            ending(72, rate: -0.3, age: 25 * 60), outcome: .maintenance,
                            windows: [
                                MaintenanceWindow(
                                    start: now.addingTimeInterval(-1800), end: now.addingTimeInterval(2100), live: true)
                            ]))
                ),
                (
                    "panel-librelinkup-maintenance-ahead",
                    scene(
                        link: .notFollowing, readings: [],
                        libreLinkUp: llu(
                            ending(126, rate: 0.4, age: 70),
                            windows: [
                                MaintenanceWindow(
                                    start: now.addingTimeInterval(10 * 3600), end: now.addingTimeInterval(11 * 3600))
                            ]))
                ),
            ]
            // Dexcom Share as the source: live (its path badge), nothing new, a refused password, no glucose at all
            func dexcom(
                _ readings: [Reading], outcome: SourceHealth.Outcome = .ok, signInAgain: Bool = false
            ) -> DexcomShareSnapshot {
                DexcomShareSnapshot(
                    name: "alex.example", region: .ous, signInAgain: signInAgain, account: "ous:a", held: "ous:a",
                    running: true, outcome: outcome, readings: readings, monitoring: true)
            }
            let dexcomShare: [(String, Scene)] = [
                ("live", dexcom(ending(126, rate: 1.5, age: 170))),
                ("quiet", dexcom(ending(98, rate: -0.2, age: 40 * 60))),
                ("signedout", dexcom(ending(126, rate: 0, age: 35 * 60), outcome: .refused, signInAgain: true)),
                ("noanswer", dexcom(ending(126, rate: 0, age: 35 * 60), outcome: .server)),
                ("noglucose", dexcom([])),
            ].map { name, snapshot in
                ("panel-dexcomshare-\(name)", scene(link: .notFollowing, readings: [], dexcomShare: snapshot))
            }
            // MiniMed (CareLink) as the source: live (its path badge), signed out by CareLink, MiniMed Mobile not
            // uploading (the blank answer)
            func carelink(
                _ readings: [Reading], outcome: SourceHealth.Outcome = .ok, signInAgain: Bool = false,
                blank: Bool = false
            ) -> CareLinkSnapshot {
                CareLinkSnapshot(
                    username: "lucia_g", role: .patient, signInAgain: signInAgain, running: true, outcome: outcome,
                    readings: readings, monitoring: true,
                    fromPump: [
                        CareLinkTreatment(
                            id: "b1", t: Int(now.timeIntervalSince1970) - 5400, kind: .rapid, amount: 6.5),
                        CareLinkTreatment(id: "m1", t: Int(now.timeIntervalSince1970) - 5400, kind: .carbs, amount: 55),
                    ],
                    sensor: CareLinkSensor(id: "s", end: Int(now.timeIntervalSince1970) + 9 * 86_400, state: .active),
                    blank: blank, lastUpload: readings.last.map { $0.t.addingTimeInterval(84) })
            }
            let careLink: [(String, Scene)] = [
                (
                    "panel-carelink-live",
                    scene(link: .notFollowing, readings: [], careLink: carelink(ending(142, rate: 1.5, age: 100)))
                ),
                (
                    "panel-carelink-signedout",
                    scene(
                        link: .notFollowing, readings: [],
                        careLink: carelink(ending(126, rate: 0, age: 35 * 60), outcome: .refused, signInAgain: true))
                ),
                (
                    "panel-carelink-blank",
                    scene(
                        link: .notFollowing, readings: [],
                        careLink: carelink(ending(98, rate: -0.2, age: 40 * 60), blank: true))
                ),
            ]
            return nightscout + libreLinkUp + dexcomShare + careLink + styles + [
                // in range, every range's colour and stale on the bar, over a wallpaper and with Reduce Transparency
                ("menubar-inks", inks),
                ("menubar-stacked", stackedStrips(MenubarStyle(trend: .arrow))),
                ("menubar-stacked-spark", stackedStrips(MenubarStyle())),
                ("menubar-stepped", stackedStrips(MenubarStyle(trend: .arrow), arrows: .stepped)),
                ("menubar-stepped-turning", stackedStrips(MenubarStyle(trend: .arrow), arrows: .turning)),
                ("panel-following", scene(readings: ending(112, rate: -0.4))),
                // a day after the first use: the card guide's tip under the alerts, above the menu rows (#303)
                (
                    "panel-guide-tip",
                    scene(
                        readings: ending(112, rate: -0.4),
                        // every step answered (the tip waits for setup's own row)
                        setup: SetupFlow(
                            states: Dictionary(uniqueKeysWithValues: SetupFlow.Step.allCases.map { ($0, .done) })),
                        firstUse: now.addingTimeInterval(-2 * 86_400))
                ),
                // back after a crash (#321): at once, and after a gap in which alerts may have been missed
                (
                    "panel-stopped",
                    scene(
                        readings: ending(112, rate: -0.4),
                        stopped: StopNews(
                            stopped: now.addingTimeInterval(-1500), back: now.addingTimeInterval(-1497)))
                ),
                (
                    "panel-stopped-missed",
                    scene(
                        readings: ending(112, rate: -0.4),
                        stopped: StopNews(stopped: now.addingTimeInterval(-4500), back: now.addingTimeInterval(-600)))
                ),
                // a pump user's rows: *Log Set Change* with the set's days as the card has them (#315)
                ("panel-pump-set-due", scene(readings: ending(112, rate: -0.4), pump: "set-due")),
                ("panel-low", scene(readings: ending(62, rate: -1.6))),
                // the sensor past its end and still sending (#343), also with a low, whose pill wins; then it has ended
                ("panel-past-end", scene(readings: ending(112, rate: -0.4), sensorEnds: -540)),
                ("panel-past-end-low", scene(readings: ending(62, rate: -1.6), sensorEnds: -540)),
                ("panel-ended", scene(readings: ending(112, rate: -0.4, age: 16 * 60), sensorEnds: -20 * 60)),
                ("panel-high", scene(readings: ending(246, rate: 1.2))),
                ("panel-stale", scene(readings: ending(131, rate: 0, age: 12 * 60))),
                // a steady day, 97 % in range: both rings wear flowers, reaching past the card (#181)
                ("panel-flowers", scene(readings: steady(188))),
                (
                    "panel-muted-all",
                    scene(readings: ending(118, rate: 0.2)) {
                        $0.perform(.muteAll(until: now.addingTimeInterval(3600)))
                    }
                ),
                (
                    "panel-cant-add-treatments",
                    scene(link: .following(wearer: "Marta", canWrite: false), readings: ending(108, rate: 0.1))
                ),
                ("panel-low-muted", scene(readings: ending(64, rate: -0.8)) { $0.perform(.mute(.low, minutes: 30)) }),
                ("panel-waiting-first-reading", scene(readings: [])),
                ("panel-not-following", scene(link: .notFollowing, readings: [])),
                ("panel-revoked", scene(link: .revoked, readings: [])),
                // the no-data reasons with their ways out (#72)
                (
                    "panel-waiting-approval",
                    scene(link: .requested(code: "4821", wearer: "Marta", pairing: nil), readings: [])
                ),
                ("panel-declined", scene(link: .declined, readings: [])),
                ("panel-broken", scene(link: .broken(.stateDamaged), readings: [])),
                ("panel-wearer-silent", scene(readings: ending(131, rate: 0, age: 45 * 60))),
                // the wearer's phone reads the Dexcom app, whose number repeats: late, then the reason; a low of unknown age
                (
                    "panel-dexcom-same-late",
                    scene(readings: ending(112, rate: 0, age: 12 * 60), wearerStatus: dexcomSame)
                ),
                (
                    "panel-dexcom-same",
                    scene(readings: ending(112, rate: 0, age: 27 * 60), wearerStatus: dexcomSame)
                ),
                (
                    "panel-dexcom-held-low",
                    scene(readings: ending(84, rate: 0, age: 4 * 60), wearerStatus: dexcomLive) { c in
                        let at = Int(now.timeIntervalSince1970) - 60
                        let json =
                            #"{"v":\#(Wire.version),"type":"alert","id":"h1","k":"very_low","state":"fire","at":\#(at),"t":\#(at),"sgv":52,"th":55,"n":1,"tr":0,"held":true}"#
                        if let alert = try? AlertPayload.decode(json) { c.wearerAlert(alert) }
                    }
                ),
                (
                    "panel-dexcom-low-lasts",
                    scene(
                        readings: ending(39, rate: 0, age: 40 * 60),
                        wearerStatus: WearerStatus(src: "dexcomApp", st: WearerStatus.oldNumber, at: heard)
                    ) { c in
                        let at = Int(now.timeIntervalSince1970) - 60
                        let json =
                            #"{"v":\#(Wire.version),"type":"alert","id":"h2","k":"very_low","state":"fire","at":\#(at),"t":\#(at - 2_340),"sgv":39,"th":55,"n":8,"tr":0,"still":true}"#
                        if let alert = try? AlertPayload.decode(json) { c.wearerAlert(alert) }
                    }
                ),
                // THE VERSION RULE: the wearer's readings of another version (this Mac's older / the wearer's)
                ("panel-follow-update", scene(readings: ending(131, rate: 0, age: 3 * 60), followUpdate: .thisApp)),
                (
                    "panel-follow-update-wearer",
                    scene(readings: ending(131, rate: 0, age: 3 * 60), followUpdate: .wearer)
                ),
                (
                    "panel-keychain-retrying",
                    scene(
                        link: .broken(.keyUnreadable),
                        readings: ending(112, rate: -0.4), keychainUnreadable: true)
                ),
                (
                    "panel-finish-setup",
                    scene(
                        link: .notFollowing, readings: [],
                        setup: SetupFlow(states: [.welcome: .done, .follow: .skipped, .alerts: .done]))
                ),
                ("panel-notifications-off", scene(readings: ending(105, rate: 0), permission: .denied)),
                (
                    "panel-notifications-quiet",
                    scene(readings: ending(105, rate: 0), permission: .quiet([NotificationPermission.sound]))
                ),
                // how the readings come, at the end of the mute row: Bluetooth from the phone nearby, no connection,
                // and Nearby beside Mute all's Unmute / Change Time
                (
                    "panel-nearby",
                    scene(readings: ending(112, rate: -0.4), nearby: .connected(phone: "Marta's phone"))
                ),
                ("panel-offline", scene(readings: ending(112, rate: -0.4, age: 4 * 60), relays: 0)),
                (
                    "panel-muted-all-nearby",
                    scene(readings: ending(118, rate: 0.2), nearby: .connected(phone: "Marta's phone")) {
                        $0.perform(.muteAll(until: now.addingTimeInterval(3600)))
                    }
                ),
                // following, Bluetooth not allowed: the blocked feature with its ways out (docs/40)
                ("panel-bluetooth-blocked", scene(readings: ending(112, rate: -0.4), nearby: .unauthorized)),
                // a scheduled check found an update (gentle reminder), then the same once it is downloaded
                (
                    "panel-update-available",
                    scene(readings: ending(112, rate: -0.4), update: .available(version: "0.14.0", ready: false))
                ),
                (
                    "panel-update-ready",
                    scene(readings: ending(112, rate: -0.4), update: .available(version: "0.14.0", ready: true))
                ),
                ("panel-fixture", scene(readings: ending(112, rate: -0.4), mode: .fixture)),
                (
                    "panel-chart-scrolled",
                    scene(
                        readings: ending(112, rate: -0.4),
                        scroll: ChartScroll(end: now.timeIntervalSince1970 - 8 * 3600, span: 4 * 3600))
                ),
            ]
        }
    }

    /// The status item's title as the menu bar draws it (the same attributed string and bell), on a bar-like strip:
    /// the bar's material, the material over a colourful wallpaper, or a solid bar (Reduce Transparency).
    struct MenubarStrip: View {
        enum Ground: CaseIterable { case bar, wallpaper, solid }
        let title: MenubarTitle
        var ground = Ground.bar

        var body: some View {
            MenubarItemView(title: title)
                .padding(.horizontal, 10)
                .frame(height: 24)
                .background {
                    switch ground {
                    case .bar: Rectangle().fill(.bar)
                    case .wallpaper:
                        ZStack {
                            LinearGradient(
                                colors: [.indigo, .orange, .teal, .pink], startPoint: .leading, endPoint: .trailing)
                            Rectangle().fill(.bar)
                        }
                    case .solid: Color(nsColor: .windowBackgroundColor)
                    }
                }
                .accessibilityLabel(title.accessibilityLabel)
        }
    }

    final class MemoryAlertState: AlertStateStoring {
        private var state: AlertState?
        func load() -> AlertState? { state }
        func save(_ state: AlertState) { self.state = state }
    }

    struct SilentNotifier: AlertNotifying {
        func post(_ firing: AlertFiring, sound: Bool, category: String, escalated: Bool) {}
        func clear(_ group: AlertGroup) {}
        func postMuted(_ side: AlertSide, until: Date, category: String) {}
        func removeMuted(_ side: AlertSide) {}
        func postTest(_ kind: AlertKind) {}
        func log(_ line: String) {}
        func monitoringStopped(_ reason: String?) {}
        func postPump(_ kind: PumpAlertKind, cause: PumpAlarm, sound: Bool) {}
        func clearPump(_ kind: PumpAlertKind) {}
    }

    struct NoWake: WakeScheduling {
        func schedule(at date: Date?, _ fire: @escaping @MainActor () -> Void) {}
    }
#endif
