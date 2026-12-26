// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import AppKit
    import ServiceManagement
    import SukraraAlerts
    import SukraraCore
    import SukraraGraph
    import SukraraShare
    import SukraraVoice
    import SwiftUI

    /// `sukrara-snap windows <dir>`: every window state with synthetic data, light + dark, default + large text.
    /// Offline: settings in memory (no defaults suite left behind), no runtime behind the models (actions nil).
    public enum WindowSnapshots {
        /// Renders every word in one language (`es`), whatever the Mac's: the windows' (String Catalog) and the
        /// card's, the widget's and the mute lines' (`AppLanguage`).
        public static func useLanguage(_ language: String) {
            L10n.use(language: language)
            AppLanguage.forced = AppLanguage(rawValue: language)
        }

        /// The GitHub version's updater as About shows it: automatic checks on, the last check two hours ago.
        static let updates: Updates = {
            let updates = Updates(engine: StillUpdater())
            updates.state(canCheck: true, lastCheck: Date().addingTimeInterval(-2 * 3600))
            return updates
        }()

        /// Scenes drawn in their real window (title bar and toolbar, e.g. the Treatments window's "+"), by window title.
        static var windowed: [String: String] {
            [
                "treatments": L10n.t("Treatments"), "treatments-empty": L10n.t("Treatments"),
                "treatments-nightscout": L10n.t("Treatments"),
            ]
        }

        public static func render(to dir: URL) throws -> Int {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            // a render isn't the app bundle: it gets the bundle's icon, so the rows that draw Sukrara's own app icon
            // (another Sukrara as a source, Follow someone) show the brand's, as the app does
            NSApplication.shared.applicationIconImage = brandIcon
            var n = 0
            let windowed = Self.windowed
            // `SUKRARA_SNAP_ONLY=setup-phone,settings-source-nightscout`: only the scenes whose names start so
            let only = ProcessInfo.processInfo.environment["SUKRARA_SNAP_ONLY"]?.split(separator: ",").map(String.init)
            for (name, view) in scenes() where only.map({ $0.contains { name.hasPrefix($0) } }) ?? true {
                for dark in [false, true] {
                    for large in ProcessInfo.processInfo.environment["SUKRARA_SNAP_ONE_SIZE"] == nil
                        ? [false, true] : [false]
                    {
                        let v =
                            view
                            .environment(\.colorScheme, dark ? .dark : .light)
                            .dynamicTypeSize(large ? .xxxLarge : .large)
                            .background(Color(nsColor: .windowBackgroundColor))
                        let file = dir.appending(path: "\(name)-\(dark ? "dark" : "light")\(large ? "-large" : "").png")
                        let appearance: NSAppearance.Name = dark ? .darkAqua : .aqua
                        // the settings window and About in their real frame: the toolbar and the window's own
                        // style come from `SnapWindow` (the title from the chrome)
                        let treatment = ["treatment-add", "treatment-time", "quick-treatment", "quick-set"]
                            .contains { name.hasPrefix($0) }
                        let framed =
                            name.hasPrefix("settings-") || name.hasPrefix("about-")
                            ? ""
                            : !treatment ? nil : L10n.t(name.hasPrefix("quick-set") ? "Set Change" : "Add Treatment")
                        let data =
                            try (windowed[name] ?? framed).map { try windowPNG(v, title: $0, appearance: appearance) }
                            ?? png(v, appearance: appearance)
                        try data.write(to: file)
                        n += 1
                    }
                }
            }
            return n
        }

        /// `view` as the app shows it in a window (`AppWindows`: a hosting controller in a titled window), title bar
        /// and toolbar included, drawn offscreen.
        static func windowPNG(_ view: some View, title: String, appearance: NSAppearance.Name) throws -> Data {
            let window = NSWindow(contentViewController: NSHostingController(rootView: view))
            if !title.isEmpty { window.title = title }  // empty: the window sets its own (settings: the pane)
            window.isReleasedWhenClosed = false
            window.appearance = NSAppearance(named: appearance)
            let offscreen = CGPoint(x: -20_000, y: -20_000)
            window.setFrameOrigin(offscreen)
            window.orderFrontRegardless()
            for _ in 0..<6 {
                window.setFrameOrigin(offscreen)  // the content sizes the window: keep it off every screen
                window.contentView?.layoutSubtreeIfNeeded()
                window.displayIfNeeded()
                RunLoop.main.run(until: Date().addingTimeInterval(0.05))
            }
            defer { window.orderOut(nil) }
            guard let frame = window.contentView?.superview,
                let rep = frame.bitmapImageRepForCachingDisplay(in: frame.bounds)
            else { throw SnapError.render }
            frame.cacheDisplay(in: frame.bounds, to: rep)
            // a question over it (an alert is a window of its own), in its place
            if let sheet = window.attachedSheet, let alert = sheet.contentView?.superview ?? sheet.contentView,
                let over = alert.bitmapImageRepForCachingDisplay(in: alert.bounds)
            {
                alert.cacheDisplay(in: alert.bounds, to: over)
                NSGraphicsContext.saveGraphicsState()
                NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
                NSColor.black.withAlphaComponent(0.25).setFill()
                CGRect(origin: .zero, size: frame.bounds.size).fill(using: .sourceOver)
                let origin = CGPoint(
                    x: (frame.bounds.width - alert.bounds.width) / 2, y: (frame.bounds.height - alert.bounds.height) / 2
                )
                over.draw(
                    in: CGRect(origin: origin, size: alert.bounds.size), from: .zero, operation: .sourceOver,
                    fraction: 1, respectFlipped: false, hints: nil)
                NSGraphicsContext.restoreGraphicsState()
            }
            guard let data = rep.representation(using: .png, properties: [:]) else { throw SnapError.render }
            return data
        }

        static func scenes() -> [(String, AnyView)] {
            let store = InMemorySettingsStore()
            func follow(_ s: FollowStatus, failure: String? = nil, nearby: Bool = false) -> FollowModel {
                let m = FollowModel(status: s, actions: nil, macName: "Ana's MacBook")
                if nearby { m.nearby = NearbyPhone(wearer: "Marta", avatar: .v1(c: 6, s: "dots", a: 45, n: 11)) }
                if case .following = s {
                    m.wearer = Profile(name: "Marta", avatar: .v1(c: 6, s: "dots", a: 45, n: 11))
                    m.me = Profile(name: "Ana's MacBook", avatar: .v1(c: 5, s: "drop", a: 45, n: 7))
                }
                return m
            }
            var out: [(String, AnyView)] = []
            for step in SetupFlow.Step.allCases {
                let m = SetupModel(
                    settings: SettingsModel(store: store, follow: follow(.notFollowing), version: "0.12.0"))
                m.loginItem = LoginItem(service: SnapLogin(status: .notRegistered))
                // a signed build: Sukrara may post Time Sensitive, a Focus holds its alerts back by default
                m.settings.timeSensitive = .on
                m.flow.open(step)
                out.append(("setup-\(step.rawValue)", AnyView(SetupView(model: m, close: {}))))
            }
            // the notification step of a build without Time Sensitive (no provisioning profile): Focus settings
            let unavailable = SetupModel(
                settings: SettingsModel(store: store, follow: follow(.notFollowing), version: "0.12.0"))
            unavailable.settings.timeSensitive = .unavailable
            unavailable.flow.open(.notifications)
            out.append(("setup-notifications-no-time-sensitive", AnyView(SetupView(model: unavailable, close: {}))))
            // the alert step: the wearer's levels (mirrored), levels out of order, this Mac's own (Custom, one off)
            let wearerAlerts = WearerSettings(
                json: #"{"alerts":{"alerts":{"low":{"on":true,"mgdl":72},"high":{"on":true,"mgdl":200}}}}"#,
                wearer: "Marta")
            func scratchSettings(_ wearer: WearerSettings?) -> SettingsModel {
                SettingsModel(
                    store: InMemorySettingsStore(), follow: follow(.notFollowing), wearer: wearer, version: "0.12.0")
            }
            let ownAlerts = scratchSettings(nil)
            ownAlerts.settingsFrom = .custom
            ownAlerts.alerts.update { $0[.veryHigh].on = false }
            for (name, settings, edit) in [
                ("wearer", scratchSettings(wearerAlerts), [AlertKind: Double]()),
                ("order", scratchSettings(nil), [.veryLow: 65, .low: 60]), ("custom", ownAlerts, [:]),
            ] {
                let m = SetupModel(settings: settings)
                m.flow.open(.alerts)
                m.editedThresholds = edit
                out.append(("setup-alerts-\(name)", AnyView(SetupView(model: m, close: {}))))
            }
            // Open at login after the button: waiting for approval, refused, on (the step stays until it's on)
            let refusedLogin = LoginItem(service: SnapLogin(status: .notRegistered, refuses: true))
            refusedLogin.set(true)
            for (name, item) in [
                ("approval", LoginItem(service: SnapLogin(status: .requiresApproval))),
                ("failed", refusedLogin), ("on", LoginItem(service: SnapLogin(status: .enabled))),
            ] {
                let m = SetupModel(
                    settings: SettingsModel(store: store, follow: follow(.notFollowing), version: "0.12.0"))
                m.loginItem = item
                m.flow.open(.openAtLogin)
                out.append(("setup-openAtLogin-\(name)", AnyView(SetupView(model: m, close: {}))))
            }
            let doneModel = SetupModel(
                settings: SettingsModel(store: store, follow: follow(.notFollowing), version: "0.12.0"))
            doneModel.flow = SetupFlow(states: [
                .welcome: .done, .follow: .skipped, .alerts: .done, .notifications: .done, .openAtLogin: .done,
            ])
            out.append(("setup-done-skipped", AnyView(SetupView(model: doneModel, close: {}))))
            let nearbyModel = follow(.notFollowing, nearby: true)
            out.append(("follow-nearby", AnyView(FollowStep(follow: nearbyModel).padding().frame(width: 520))))
            // docs/48: an offer of another version says who updates
            for (name, update) in [
                ("follow-nearby-update", FollowerSession.FollowUpdate.thisApp),
                ("follow-nearby-wearer-update", .wearer),
            ] {
                let m = follow(.notFollowing, nearby: true)
                m.nearby?.update = update
                out.append((name, AnyView(FollowStep(follow: m).padding().frame(width: 520))))
            }
            for (name, check) in [
                ("follow-nearby-waiting", LinkState.PairingCheck(code: nil, confirmed: false)),
                ("follow-nearby-compare", LinkState.PairingCheck(code: "021472", confirmed: false)),
                ("follow-nearby-confirmed", LinkState.PairingCheck(code: "021472", confirmed: true)),
            ] {
                let waiting = follow(.waiting(wearer: "Marta", pairing: check))
                out.append((name, AnyView(FollowStep(follow: waiting).padding().frame(width: 520))))
            }
            // #173 / #174: a link join waiting with its match code, the Allow arrived, a request that ended
            let linkWaiting = follow(.waiting(wearer: "Marta", pairing: nil))
            linkWaiting.matchCode = "4821"
            out.append(("follow-link-waiting", AnyView(FollowStep(follow: linkWaiting).padding().frame(width: 520))))
            let allowed = follow(.following(wearer: "Marta", lastReading: nil, canWrite: false))
            out.append(("follow-link-allowed", AnyView(FollowStep(follow: allowed).padding().frame(width: 520))))
            let declined = follow(.declined)
            declined.wearer = Profile(name: "Marta", avatar: nil)
            out.append(("follow-link-declined", AnyView(FollowStep(follow: declined).padding().frame(width: 520))))
            let draft = IdentityDraft(name: "Ana's MacBook", avatar: .v1(c: 5, s: "drop", a: 45, n: 7))
            out.append(
                (
                    "identity-sheet",
                    AnyView(IdentitySheet(draft: draft, wearer: "Marta", onSave: { _, _ in }, onCancel: {}))
                ))
            let open = IdentityDraft(name: "Ana's MacBook", avatar: .v1(c: 1, s: "rings", a: 90, n: 7))
            open.customizing = true
            out.append(
                (
                    "identity-customize",
                    AnyView(IdentitySheet(draft: open, wearer: "Marta", onSave: { _, _ in }, onCancel: {}))
                ))
            // the grey initial: no shape or colour selected
            let initial = IdentityDraft(name: "Ana's MacBook", avatar: nil)
            initial.customizing = true
            out.append(
                (
                    "identity-customize-initial",
                    AnyView(IdentitySheet(draft: initial, wearer: "Marta", onSave: { _, _ in }, onCancel: {}))
                ))
            out.append(
                ("follow-not-following", AnyView(FollowStep(follow: follow(.notFollowing)).padding().frame(width: 520)))
            )
            let bad = follow(.notFollowing)
            bad.linkText = "hello"
            Task { await bad.lookUp() }
            out.append(("follow-error-invalid", AnyView(FollowStep(follow: bad).padding().frame(width: 520))))
            let noQR = follow(.notFollowing)
            Task { await noQR.lookUp(qrText: nil) }
            out.append(("follow-error-noqr", AnyView(FollowStep(follow: noQR).padding().frame(width: 520))))
            // docs/48: an invite of a newer version (this Mac updates) or an older one (the inviter does)
            for (name, failure) in [
                ("follow-error-update", FollowFailure.updateToJoin), ("follow-error-inviter-update", .inviterUpdates),
            ] {
                let m = follow(.notFollowing)
                m.linkText = "https://sukrara.mauri.app/join#c3ludGhldGljLWludml0ZS1mb3ItdGVzdHM"
                m.failure = failure
                out.append((name, AnyView(FollowStep(follow: m).padding().frame(width: 520))))
            }
            let invited = follow(.notFollowing)
            invited.invite = Invite(
                identity: String(repeating: "ab", count: 32), token: "t", expiry: Int.max, relays: [],
                profile: Profile(name: "Marta", avatar: .v1(c: 6, s: "dots", a: 45, n: 11)))
            out.append(("follow-invite-confirm", AnyView(FollowStep(follow: invited).padding().frame(width: 520))))
            // the QR scanner in each state, over the stand-in picture (never the Mac's camera)
            let twoCameras = [
                CameraChoice(id: "built-in", name: "FaceTime HD Camera"),
                CameraChoice(id: "iphone", name: "Ana's iPhone Camera"),
            ]
            let scans: [(String, SyntheticCamera?, [String])] = [
                ("ask", SyntheticCamera(access: .notAsked), []), ("denied", SyntheticCamera(access: .denied), []),
                ("nocamera", SyntheticCamera(cameras: []), []), ("offline", nil, []),
                ("scanning", SyntheticCamera(cameras: twoCameras), []),
                ("wrong", SyntheticCamera(), ["https://example.com/menu"]),
                ("found", SyntheticCamera(), [SyntheticCamera.invite]),
            ]
            for (name, camera, seen) in scans {
                let m = follow(.notFollowing)
                m.scanner = QRScanner(camera: camera) { _ in }
                m.scanner?.wrongFor = .seconds(3600)  // the warning stays until it's drawn
                m.scanner?.read(seen)
                out.append(("follow-scan-\(name)", AnyView(FollowStep(follow: m).padding().frame(width: 520))))
            }
            let following = follow(
                .following(wearer: "Marta", lastReading: Date().addingTimeInterval(-180), canWrite: true))
            let settings = SettingsModel(store: store, follow: following, version: "0.12.0")
            // Trend arrow's preview: a rise of about 1.2 a minute while the sensor says 0.8 (#204), worked out by the
            // app's one place (AppModel)
            let trendApp = AppModel(
                plan: LaunchPlan(mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp"))))
            let riseEnd = Date().addingTimeInterval(-40)
            trendApp.apply(
                readings: (0...15).map { i in
                    Reading(
                        t: riseEnd.addingTimeInterval(Double(i - 15) * 60), mgdl: 158 + (i * 6) / 5, sensorRate: 0.8)
                })
            settings.newestReading = { trendApp.newestReading }
            // Juggluco on this network: on, in each state (its own defaults: the switch is on there)
            let lanStore = InMemorySettingsStore()
            lanStore.set(SourceKind.lanJuggluco.rawValue, for: MacSettings.sourceKind)
            // its history row (#299): everything Juggluco has coming back, stopped by the person, retrying
            let lanStates: [(String, LanState, FillStatus)] = [
                ("looking", .looking, .none), ("notfound", .notFound, .none),
                ("connected", .connected("192.168.1.23"), .fills), ("secret", .unauthorized("192.168.1.23"), .none),
                ("localnetwork", .localNetworkDenied, .none), ("another", .another("192.168.1.24"), .none),
                ("history-running", .connected("192.168.1.23"), .running),
                ("history-stopped", .connected("192.168.1.23"), .stopped),
                ("history-retrying", .connected("192.168.1.23"), .retrying),
                // the next sensor already on (#374)
                ("two-sensors", .connected("192.168.1.23"), .fills),
            ]
            for (name, state, fill) in lanStates {
                let m = SettingsModel(store: lanStore, follow: follow(.notFollowing), version: "0.12.0")
                m.juggluco.available = { true }
                m.juggluco.state = { state }
                var lan = LanSnapshot(state: state, readings: [], monitoring: fill != .none)
                lan.fill = fill
                if name == "two-sensors" { lan.pair = JugglucoPair(counts: "3MH00ABCDEF", other: "3MH00NEW002") }
                if fill == .running { lan.bringingBackTo = Date().addingTimeInterval(-700 * 86_400) }
                m.juggluco.snapshot = { lan }
                m.pane = .source
                m.pages = [.service(.lanJuggluco)]
                out.append(
                    (
                        "settings-source-juggluco-\(name)",
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                            ).settingsWindow(m, width: 560, height: 820))
                    ))
            }
            out.append(
                (
                    "settings-general",
                    AnyView(
                        SettingsView(
                            model: settings, loginItem: LoginItem(service: SnapLogin(status: .enabled)),
                            updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(settings, width: 560, height: 900))
                ))
            out.append(
                (
                    "settings-general-login-approval",
                    AnyView(
                        SettingsView(
                            model: settings, loginItem: LoginItem(service: SnapLogin(status: .requiresApproval)),
                            updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(settings, width: 560, height: 700))
                ))
            let refused = LoginItem(service: SnapLogin(status: .notRegistered, refuses: true))
            refused.set(true)
            out.append(
                (
                    "settings-general-login-failed",
                    AnyView(
                        SettingsView(
                            model: settings, loginItem: refused, updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(settings, width: 560, height: 700))
                ))
            out.append(
                (
                    "settings-general-login-unavailable",
                    AnyView(
                        SettingsView(
                            model: settings, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(settings, width: 560, height: 700))
                ))
            let alerts = SettingsModel(store: store, follow: following, version: "0.12.0")
            alerts.pane = .alerts
            alerts.timeSensitive = .on
            out.append(
                (
                    "settings-alerts",
                    AnyView(
                        SettingsView(
                            model: alerts, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(alerts, width: 560, height: 2300))
                ))
            // alert sounds off in System Settings and the panel's warning hidden: the line with Show Warning
            let quiet = SettingsModel(store: store, follow: following, version: "0.12.0")
            quiet.pane = .alerts
            quiet.timeSensitive = .on
            quiet.notifications = .quiet([NotificationPermission.sound])
            quiet.quietHidden = [NotificationPermission.sound]
            out.append(
                (
                    "settings-alerts-quiet-hidden",
                    AnyView(
                        SettingsView(
                            model: quiet, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(quiet, width: 560, height: 2300))
                ))
            let mirrored = SettingsModel(
                store: store, follow: following,
                wearer: WearerSettings(
                    json: #"{"graph":{"low":72},"alerts":{"alerts":{"low":{"on":true,"mgdl":72}}}}"#, wearer: "Marta"),
                version: "0.12.0")
            mirrored.pane = .alerts
            mirrored.timeSensitive = .on
            out.append(
                (
                    "settings-alerts-mirrored",
                    AnyView(
                        SettingsView(
                            model: mirrored, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(mirrored, width: 560, height: 900))
                ))
            // the Graph and Metrics panes: this Mac's own (Custom, a few values changed) and the wearer's (read-only)
            func scratch() -> InMemorySettingsStore { InMemorySettingsStore() }
            let ownStore = scratch()
            let own = SettingsModel(store: ownStore, follow: following, version: "0.12.0")
            own.settingsFrom = .custom
            own.updateGraph {
                $0.lines = [100, 250]
                $0.slots = [
                    RingSpec(window: 86400, faded: false), RingSpec(window: 7 * 86400),
                    RingSpec(window: 14 * 86400, kind: .gmi),
                ]
                $0.ringOrder = [.veryLow, .low, .tight, .target, .high, .veryHigh]
            }
            // the widgets differ (docs/38): their own time shown, the sensor time left off on them
            own.setPlaceHours(6, .widget)
            own.setWidgetsShow(.sensor, false)
            let marta = WearerSettings(
                json: #"{"graph":{"tight":130,"defaultHours":6,"lines":"","metricsSide":"left"}}"#, wearer: "Marta")
            let fromWearer = SettingsModel(store: scratch(), follow: following, wearer: marta, version: "0.12.0")
            out += redesignScenes(follow: following, wearer: marta!, newest: trendApp.newestReading)
            // what is greyed says why (docs/SETTINGS.md §2): the last treatment off, the night alerts off, the value as text
            let greyed = SettingsModel(store: scratch(), follow: following, version: "0.12.0")
            greyed.settingsFrom = .custom
            greyed.updateGraph { $0.lastOn = false }
            greyed.menubarStyle.value = .text
            // the night never on shows the day's, what it would start with; turned on, it is the copy (#405)
            let firstNight = SettingsModel(store: scratch(), follow: following, version: "0.12.0")
            firstNight.settingsFrom = .custom
            for model in [greyed, firstNight] {
                model.alerts.update {
                    $0[.low] = AlertRule(on: true, threshold: 80, repeatMin: 15, alarm: true)
                    $0[.high].on = false
                }
            }
            firstNight.alerts.update { $0.turnNight(on: true) }
            for (name, pane, model, height) in [
                ("settings-alerts-greyed", SettingsModel.Pane.alerts, greyed, 2380.0),
                ("settings-alerts-first-night", .alerts, firstNight, 2380),
                ("settings-general-greyed", .general, greyed, 780),
                ("settings-readings", .readings, own, 1300),
                ("settings-readings-wearer", .readings, fromWearer, 1200),
            ] {
                model.pane = pane
                let m = SettingsModel(store: model.store, follow: model.follow, wearer: model.wearer, version: "0.12.0")
                m.pane = pane
                m.newestReading = { trendApp.newestReading }
                out.append(
                    (
                        name,
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, answerSource: {},
                                openAbout: {}
                            ).settingsWindow(m, width: 600, height: height))
                    ))
            }
            out += pumpPaneScenes()
            out += sourceScenes(follow: following)
            out += assistantScenes(follow: following)
            // following nobody: Follow… and Scan QR Code…
            let nobody = SettingsModel(store: scratch(), follow: follow(.notFollowing), version: "0.12.0")
            nobody.pane = .source
            nobody.pages = [.service(.sukrara)]
            out.append(
                (
                    "settings-following-none",
                    AnyView(
                        SettingsView(
                            model: nobody, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(nobody, width: 600, height: 800))
                ))
            // Alerts › Fine-tuning… and Falling fast's Details… (its trend arrow is Readings' setting)
            out.append(("alerts-fine-tuning", AnyView(FineTuning(model: own) {})))
            // a quiet rule's Details…: its switch, its length and what it does
            out.append(("alerts-quiet-details", AnyView(QuietDetails(model: own, which: .afterCarbs) {})))
            out.append(
                (
                    "alerts-details-falling-fast",
                    AnyView(AlertDetails(model: own, kind: .fallingFast, controller: nil, readOnly: false) {})
                ))
            // an alert's Details… while night alerts are on (#405): a night of its own, and a follower's without one
            let ownNight = SettingsModel(store: scratch(), follow: following, version: "0.12.0")
            ownNight.settingsFrom = .custom
            ownNight.alerts.update {
                $0.turnNight(on: true)
                $0[.low].alarm = true
            }
            out.append(
                (
                    "alerts-details-own-night",
                    AnyView(AlertDetails(model: ownNight, kind: .low, controller: nil, readOnly: false) {})
                ))
            let theirNight = SettingsModel(
                store: scratch(), follow: following,
                wearer: WearerSettings(json: #"{"alerts":{"night":{"on":true}}}"#, wearer: "Marta"), version: "0.12.0")
            theirNight.alerts.update { $0[.low].alarm = true }
            out.append(
                (
                    "alerts-details-their-night",
                    AnyView(AlertDetails(model: theirNight, kind: .low, controller: nil, readOnly: true) {})
                ))
            // the test alert just sent, with sounds off in System Settings and with this Mac muted
            func testAlert(_ change: (SettingsModel) -> Void) -> AnyView {
                let m = SettingsModel(store: scratch(), follow: following, version: "0.12.0")
                change(m)
                return AnyView(
                    Form { TestAlertRow(model: m, kind: .low, send: {}, sent: true) }.formStyle(.grouped)
                        .frame(width: 480, height: 130))
            }
            out.append(("alerts-test-sent", testAlert { _ in }))
            out.append(("alerts-test-sounds-off", testAlert { $0.notifications = .quiet(["sound"]) }))
            out.append(("alerts-test-no-sound", testAlert { m in m.alerts.update { $0.sounds.pack = "none" } }))
            out.append(("alerts-test-mac-muted", testAlert { $0.macSoundOff = true }))
            let general = SettingsModel(store: ownStore, follow: following, wearer: marta, version: "0.12.0")
            general.pane = .general
            general.newestReading = { trendApp.newestReading }
            out.append(
                (
                    "settings-general-custom",
                    AnyView(
                        SettingsView(
                            model: general, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                        ).settingsWindow(general, width: 600, height: 880))
                ))
            out.append(
                (
                    "treatment-add",
                    AnyView(
                        AddTreatmentView(
                            focus: .carbs,
                            quiet: { _, carbs, _ in carbs ? L10n.t("Lows quiet for \(Durations.text(15))") : nil },
                            save: { _, _ in }, cancel: {}))
                ))
            out += timeScenes()
            out += voiceScenes()
            let t0 = Int64(Date().timeIntervalSince1970)
            let rows: [TreatmentsModel.Row] = [
                .init(treatment: Treatment(id: "1", k: .rapid, a: 4.5, t: t0 - 600, u: 1, o: .mac), delivery: .sending),
                .init(treatment: Treatment(id: "2", k: .carbs, a: 30, t: t0 - 900, u: 1, o: .mac), delivery: .failed),
                .init(treatment: Treatment(id: "3", k: .long, a: 12, t: t0 - 7200, u: 1, o: .phone), delivery: nil),
                .init(
                    treatment: Treatment(id: "4", k: .note, a: 0, t: t0 - 9000, n: "Walk", u: 1, o: .mac),
                    delivery: .accepted),
                .init(
                    treatment: Treatment(
                        id: "5", k: .rapid, a: 8.5, t: t0 - 2400, u: 1, o: .phone, pr: 1.5, pen: "NP1",
                        pd: [
                            .init(t: t0 - 2580, a: 1, p: true), .init(t: t0 - 2520, a: 0.5, p: true),
                            .init(t: t0 - 2400, a: 8.5),
                        ]),
                    delivery: nil),
                .init(
                    treatment: Treatment(
                        id: "6", k: .site, a: 0, t: t0 - 20_000, u: 1, o: .phone, st: "minimed-extended", sd: 7),
                    delivery: nil),
            ]
            let tm = TreatmentsModel(rows: rows, canWrite: true, actions: nil)
            tm.wearer = "Marta"
            // the note just reached the phone: its check shows for a few seconds
            tm.set("4", .sent)
            tm.set("4", .accepted)
            // the glucose then from a synthetic day, each reading with its trend (the app's one place: AppModel)
            let glucose = AppModel(
                plan: LaunchPlan(mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp"))))
            glucose.apply(
                readings: RealisticSynthetic.readings(until: TimeInterval(t0) - 60, days: 1).map {
                    Reading(t: Date(timeIntervalSince1970: $0.t), mgdl: $0.sgv, sensorRate: $0.rate)
                })
            tm.readings = { glucose.allReadings }
            out.append(("treatments", AnyView(TreatmentsView(model: tm, add: {}).frame(width: 460, height: 380))))
            out += pumpScenes(t0: t0)
            // Edit Treatment on an amount and on a note (nothing changed yet: Save off)
            out.append(
                (
                    "treatment-edit",
                    AnyView(EditTreatmentView(treatment: rows[0].treatment, save: { _, _, _, _ in true }, cancel: {}))
                ))
            out.append(
                (
                    "treatment-edit-time",
                    AnyView(
                        EditTreatmentView(
                            treatment: Treatment(id: "7", k: .carbs, a: 30, t: t0 - 5 * 86_400, u: 1, o: .mac),
                            save: { _, _, _, _ in true }, cancel: {}, timeOpen: true))
                ))
            out.append(
                (
                    "treatment-edit-note",
                    AnyView(EditTreatmentView(treatment: rows[3].treatment, save: { _, _, _, _ in true }, cancel: {}))
                ))
            out.append(
                (
                    "treatments-empty",
                    AnyView(
                        TreatmentsView(model: TreatmentsModel(rows: [], canWrite: false, actions: nil), add: {}).frame(
                            width: 460, height: 300))
                ))
            // the card guide (#303): without a pump and with one, every picture drawn at once (no appear motion)
            for (name, pump) in [("guide", false), ("guide-pump", true)] {
                out.append(
                    (
                        name,
                        AnyView(
                            GuideContent(pump: pump, config: GraphConfig(), unit: .mgdl, animate: false))
                    ))
            }
            // the report over a synthetic fortnight, a thin week (low coverage), nothing, a quarter, the 90 days of a
            // month (low coverage) and the coverage note's levels
            let plan = LaunchPlan(mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp")))
            for (name, readingDays, period) in [
                ("report", 14, 14), ("report-low-coverage", 3, 7), ("report-empty", 0, 14), ("report-90", 90, 90),
                ("report-90-month", 31, 90),
                // the coverage note at each loudness: 14, 40, 58 and 81 of 90 days (16 / 44 / 64 / 90 %)
                ("report-90-cover14", 14, 90), ("report-90-cover40", 40, 90), ("report-90-cover58", 58, 90),
                ("report-90-cover81", 81, 90),
            ] {
                let app = AppModel(plan: plan)
                let now = Date().timeIntervalSince1970
                app.apply(
                    readings: readingDays == 0
                        ? []
                        : RealisticSynthetic.readings(until: now - 60, days: readingDays).map {
                            Reading(t: Date(timeIntervalSince1970: $0.t), mgdl: $0.sgv, sensorRate: $0.rate)
                        })
                let report = ReportModel(store: store, app: app)
                report.days = period
                report.countNow()
                out.append((name, AnyView(ReportView(model: report))))
            }
            // About Sukrara: the GitHub version and the App Store version
            for (name, distribution) in [("about-github", Distribution.github), ("about-appstore", .appStore)] {
                let about = AboutView(
                    version: "0.12.0", build: "12000", distribution: distribution, appBuild: .release, icon: brandIcon)
                out.append((name, AnyView(about.aboutWindow())))
            }
            out += nightscoutScenes(follow: follow(.notFollowing))
            out += questionScenes(follow: following)
            out += libreLinkUpScenes(follow: follow(.notFollowing))
            out += dexcomShareScenes(follow: follow(.notFollowing))
            out += careLinkScenes(follow: follow(.notFollowing))
            out += waitingScenes(follow: following)
            return out
        }

        /// The panes of #315 and every page of theirs, for a pump user (the debug synthetic pump, a 780G), a pen user and a
        /// follower of Marta, each with the example; the two panes also with the person's own data.
        private static func redesignScenes(follow: FollowModel, wearer: WearerSettings?, newest: Reading?) -> [(
            String, AnyView
        )] {
            let now = Int64(Date().timeIntervalSince1970)
            var hub = PumpHub()
            var info = SyntheticPump.info(.pump)
            (info.id, info.model) = ("minimed", "minimed_780g")
            info.caps.liveBolus = false
            hub.attach(info)
            hub.apply(SyntheticPump.day(now, kind: .pump, states: []), from: info.id, now: now)
            let pump = hub.state(now, glucose: nil, madeUp: [info.id])
            let readings = RealisticSynthetic.readings(until: TimeInterval(now) - 60, days: 31)
            let counted = SlotNumbers.of(readings, now: TimeInterval(now), configs: [GraphConfig()])
            let pages: [(String, SettingsModel.Pane, SettingsPage?, CGFloat)] = [
                ("graph", .graph, nil, 1560), ("graph-time-shown", .graph, .timeShown, 620),
                ("graph-treatments", .graph, .treatments, 780), ("graph-active-insulin", .graph, .part(.iob), 780),
                ("graph-status-line", .graph, .part(.line), 1240), ("graph-sensor", .graph, .part(.sensor), 720),
                ("graph-set", .graph, .part(.set), 760), ("graph-reservoir", .graph, .part(.reservoir), 960),
                ("graph-battery", .graph, .part(.battery), 960), ("metrics", .metrics, nil, 1120),
                ("metrics-main", .metrics, .metric(.main), 1100), ("metrics-second", .metrics, .metric(.second), 1100),
                ("metrics-third", .metrics, .metric(.third), 1120),
                ("metrics-pump-status", .metrics, .pumpStatus, 1300),
                ("metrics-last-treatment", .metrics, .lastTreatment, 840),
                ("metrics-shown", .metrics, .metricsShown, 1240), ("metrics-order", .metrics, .metricsOrder, 1000),
                ("metrics-ring", .metrics, .ring, 1080), ("metrics-shape", .metrics, .insulinShape, 1960),
            ]
            var out: [(String, AnyView)] = []
            for (who, hasPump, theirs, yours) in [
                ("pump", true, false, false), ("pen", false, false, false), ("wearer", false, true, false),
                ("pump-yours", true, false, true),
            ] {
                for (name, pane, page, height) in pages where !(theirs || yours) || page == nil {
                    let store = InMemorySettingsStore()
                    let m = SettingsModel(
                        store: store, follow: follow, wearer: theirs ? wearer : nil, version: "0.12.0")
                    if !theirs { m.settingsFrom = .custom }
                    if hasPump {
                        m.pumpUser = true
                        m.pumpState = { pump }
                    }
                    let card = CardData(
                        readings: readings, now: TimeInterval(now), slots: counted,
                        pump: hasPump ? PumpCard.of(pump, now: now, params: m.pumpParams()) : nil)
                    m.cardData = { card }
                    m.newestReading = { newest }
                    m.pane = pane
                    m.previewsYours = yours
                    if let page { m.pages = [page] }
                    out.append(
                        (
                            "settings-\(name)-\(who)",
                            AnyView(
                                SettingsView(
                                    model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                                ).settingsWindow(m, width: 620, height: height))
                        ))
                }
            }
            return out
        }

        /// Settings › Source while an online source picked waits to connect (#267): its Connect on its own page, the glucose still coming from Sukrara on a phone (Marta followed). Nightscout (the form, a
        /// pasted address's problem), LibreLinkUp and Dexcom Share (the form, refused), MiniMed CareLink (signed out, signing in, refused, choose).
        /// The Pump page (S3) over the synthetic pump with a late set, and a pump user's quick actions window (#315) on
        /// each side: one set, several, none, a change just logged, with a new reservoir.
        private static func pumpScenes(t0: Int64) -> [(String, AnyView)] {
            func page(_ states: Set<String>, sets: [String], logged: Bool) -> AnyView {
                let app = AppModel(
                    plan: LaunchPlan(
                        mode: .normal, services: .none, data: .isolated(root: URL(fileURLWithPath: "/tmp"))))
                app.showPump(SyntheticPump.info(.pump), SyntheticPump.day(t0, kind: .pump, states: states))
                let store = InMemorySettingsStore()
                let mine = SetConfig(sets.compactMap { PumpSets.set($0) }.map { MySet(id: $0.id, days: $0.days) })
                store.set(mine.json, for: MacSettings.pumpSets)
                app.setConfig = SetConfig(store: store)
                let tm = TreatmentsModel(rows: [], canWrite: true, actions: nil)
                let model = PumpPageModel(treatments: tm, app: app)
                if logged { Task { @MainActor in await model.changed(at: t0 - 120) } }
                return AnyView(
                    PumpPageView(app: app, page: model, openSettings: { _ in }).frame(width: 440, height: 760))
            }
            return [
                (
                    "pump-page",
                    page(
                        ["set-late", "insulin-low"], sets: ["minimed-mio-advance", "minimed-extended"], logged: false)
                ),
                ("pump-page-no-sets", page(["set-new"], sets: [], logged: false)),
            ] + quickScenes(t0: t0)
        }

        /// A treatment said into the form, with made-up words: heard, clear, not clear, corrected, and what can stand in the way.
        private static func voiceScenes() -> [(String, AnyView)] {
            func scene(
                _ name: String, _ said: [String] = [], into fields: TreatmentForm.Fields = .init(),
                times: [Treatment.Kind: TreatmentForm.When.Pick] = [:],
                state: TreatmentDictation.State = .off, problem: TreatmentDictation.Problem? = nil,
                language: String = "es", usual: UsualAmounts = .init(),
                quick: QuickActions? = nil, timeOpen: Bool = false, isCut: Bool = false
            ) -> (String, AnyView) {
                let voice = TreatmentDictation(
                    listener: SyntheticListener(), language: language, numbers: L10n.numbers, usual: { usual })
                var before = SaidForm(fields: fields)
                before.times = times
                voice.show(state, saying: said, into: before, problem: problem, isCut: isCut)
                let form = voice.form ?? SaidForm(fields: fields)
                return (
                    "treatment-voice-\(name)",
                    AnyView(
                        AddTreatmentView(
                            focus: .rapid, fields: form.fields, when: form.when, timeOpen: timeOpen,
                            quiet: { rapid, _, _ in rapid ? L10n.t("Highs quiet for \(Durations.text(60))") : nil },
                            quick: quick, voice: voice, save: { _, _ in }, cancel: {}))
                )
            }
            let part = PumpCard.Part(kind: .site, look: .set, days: 2)
            let pump = QuickActions(now: { SetNow(offer: SetChoice(), part: part) })
            let set = QuickActions(now: { SetNow(offer: SetChoice(), part: part) })
            set.side = .set
            let ten = Array(repeating: 5.0, count: 10)
            return [
                scene("off"), scene("starting", state: .starting), scene("listening", state: .listening),
                scene("heard", ["18 de lenta y 4"], state: .listening),
                scene("finishing", ["18 de lenta y 4 de rápida"], state: .finishing),
                scene("english", ["I took 18 long-acting and 4 rapid 20 minutes ago"], language: "en"),
                scene("clear", ["Registra 18 de insulina lenta y 4 de rápida"]),
                scene("time", ["Hace 20 minutos, 6 de rápida y 45 gramos de hidratos"]),
                scene("own-time", ["45 gramos ahora y 6 de rápida hace 20 minutos"]),
                scene("two-times", ["Me he puesto 6 de rápida hace 20 minutos y 18 de lenta hace 10 minutos"]),
                scene(
                    "own-time-yesterday", ["6 de rápida"], into: .init(long: "18"),
                    times: [.long: .at(TreatmentForm.Day(Date()).adding(-1), minute: 23 * 60 + 10)]),
                scene(
                    "own-time-long", ["6 de rápida"], into: .init(long: "18"),
                    times: [.long: .at(TreatmentForm.Day(Date()).adding(-3), minute: 23 * 60 + 10)]),
                scene("times-open", ["45 gramos ahora y 6 de rápida hace 20 minutos"], timeOpen: true),
                scene("corrected", ["18 de lenta y 4 de rápida", "ay perdón, 9 de rápida"]),
                scene(
                    "long",
                    [
                        "Me he puesto 18 de lenta y luego he comido 45 gramos de hidratos con mis amigos en la terraza del bar "
                            + "de la esquina, que estaba lleno, y me he puesto 6 de rápida"
                    ]),
                scene("save", ["18 de lenta y 4 de rápida, guárdalo"]),
                scene("cut", ["4 de rápida y lenta 20"], isCut: true),
                scene("unclear", ["6 de rápida y 18 de Tokio"]), scene("kind", ["y 18"], into: .init(carbs: "45")),
                scene("same", ["6 de lenta"], into: .init(rapid: "6")),
                scene("odd", ["22 de rápida"], usual: .init(rapid: ten, long: Array(repeating: 22, count: 10))),
                scene("odd-two", ["22 de rápida y 180 gramos"], usual: .init(rapid: ten, carbs: ten)),
                scene("few", ["6 de rápida y 4 hidratos"]), scene("half", ["4:30 de rápida"]),
                scene("nothing", problem: .nothingHeard), scene("interrupted", ["4 de rápida"], problem: .interrupted),
                scene("interrupted-half", ["18 de lenta y 4"], problem: .interrupted),
                scene("stopped", ["4 de rápida"], problem: .failed), scene("no-microphone", problem: .noMicrophone),
                scene("download-failed", problem: .downloadFailed, language: "ca"),
                scene("unavailable", problem: .languageUnavailable, language: "ca"),
                scene("downloaded", problem: .downloaded, language: "ca"), scene("denied", problem: .microphoneDenied),
                scene("download", problem: .needsDownload, language: "ca"),
                scene("downloading", state: .downloading(0.4), language: "ca"),
                scene("pump", ["9 unidades"], state: .listening, quick: pump), scene("pump-set", quick: set),
            ]
        }

        /// The time unfolded in the treatment window: *Now*, a time, another day, later than now (unfolded and folded).
        private static func timeScenes() -> [(String, AnyView)] {
            let now = ISO8601DateFormatter().date(from: "2026-12-16T12:00:00Z")!
            let today = TreatmentForm.Day(now)
            func scene(
                _ name: String, _ pick: TreatmentForm.When.Pick, open: Bool = true, carbs: String = "45"
            ) -> (String, AnyView) {
                var view = AddTreatmentView(
                    focus: .carbs, fields: .init(carbs: carbs), when: .init(pick), timeOpen: open, save: { _, _ in },
                    cancel: {})
                view.now = { now }
                return (name, AnyView(view))
            }
            let minute = { (m: Int) in
                let c = Calendar.current.dateComponents([.hour, .minute], from: now)
                return (c.hour ?? 0) * 60 + (c.minute ?? 0) + m
            }
            return [
                scene("treatment-time-now", .now, carbs: ""), scene("treatment-time-ago", .ago(20)),
                scene("treatment-time-today", .at(today, minute: minute(-20))),
                scene("treatment-time-day", .at(today.adding(-6), minute: 20 * 60 + 14)),
                scene("treatment-time-later", .at(today, minute: minute(90))),
                scene("treatment-time-later-folded", .at(today, minute: minute(90)), open: false),
            ]
        }

        /// The questions Return and Escape cancel (`Question`), over their windows.
        private static func questionScenes(follow: FollowModel) -> [(String, AnyView)] {
            func settings(_ kind: SourceKind) -> SettingsModel {
                let store = InMemorySettingsStore()
                store.set(kind.rawValue, for: MacSettings.sourceKind)
                store.set("https://ns.example.org", for: MacSettings.nightscoutURL)
                let m = SettingsModel(store: store, follow: follow, version: "0.24.0")
                m.pane = .source
                return m
            }
            func view(_ m: SettingsModel) -> AnyView {
                AnyView(
                    SettingsView(model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {})
                        .settingsWindow(m, width: 560, height: 620))
            }
            let site = settings(.nightscout)
            site.nightscout.available = { true }
            site.pages = [.service(.nightscout)]
            site.nightscout.siteDraft = "https://ana.example.org"
            site.nightscout.confirmingSite = "https://ana.example.org"
            let juggluco = settings(.lanJuggluco)
            juggluco.juggluco.available = { true }
            juggluco.juggluco.state = { .another("192.168.1.24") }
            juggluco.pages = [.service(.lanJuggluco)]
            juggluco.juggluco.asking = true
            let leave = settings(.sukrara)
            leave.leave.linkState = { .active }
            leave.leave.name = { "Marta" }
            leave.leave.pick(.libreLinkUp, from: .settings)
            let pen = Treatment(id: "p1", k: .rapid, a: 8.5, t: 1_792_000_000, u: 1, o: .phone, pen: "NP1")
            let long = Treatment(id: "p2", k: .long, a: 14, t: 1_792_000_060, u: 1, o: .phone, pen: "NP2")
            return [
                ("settings-question-site", view(site)), ("settings-question-leave", view(leave)),
                ("settings-question-juggluco", view(juggluco)),
                (
                    "question-pen",
                    AnyView(QuestionSheet(question: AddTreatmentView.twiceQuestion(pens: [pen], pump: []) {}) {})
                ),
                (
                    "question-pens",
                    AnyView(
                        QuestionSheet(question: AddTreatmentView.twiceQuestion(pens: [pen, long], pump: []) {}) {})
                ),
                (
                    "question-again",
                    AnyView(
                        QuestionSheet(
                            question: AddTreatmentView.twiceQuestion(pens: [pen, long], pump: [], again: true) {}
                        ) {})
                ),
                (
                    "question-pump",
                    AnyView(
                        QuestionSheet(
                            question: AddTreatmentView.twiceQuestion(pens: [], pump: [(t: 1_792_000_000, units: 3)]) {}
                        ) {})
                ),
            ]
        }

        private static func quickScenes(t0: Int64) -> [(String, AnyView)] {
            let extended = MySet(id: "minimed-extended", days: 7)
            let one = SetChoice(sets: [extended], next: extended.id)
            let two = SetChoice(sets: [MySet(id: "minimed-quick-set", days: 3), extended], next: extended.id)
            func scene(
                _ name: String, _ offer: SetChoice, days: Int?, side: QuickSide = .set, stored: Treatment? = nil,
                reservoir: Int64? = nil, cards: Bool = false,
                when: TreatmentForm.When.Pick? = nil
            ) -> (String, AnyView) {
                let part = days.map { PumpCard.Part(kind: .site, look: .set, days: $0) }
                let quick = QuickActions(now: { SetNow(offer: offer, part: part) })
                quick.start(stored: stored, reservoir: reservoir)
                quick.side = side
                quick.choosing = cards
                if let when, side == .set { quick.when.pick = when }
                return (
                    name,
                    AnyView(
                        AddTreatmentView(
                            focus: .carbs, when: .init(side == .treatment ? when ?? .now : .now), timeOpen: when != nil,
                            quick: quick, save: { _, _ in }, cancel: {}))
                )
            }
            let logged = Treatment(id: "s", k: .site, a: 0, t: t0 - 600, u: 1, o: .mac, st: "minimed-extended", sd: 7)
            return [
                scene("quick-treatment", one, days: 2, side: .treatment),
                scene("quick-set", one, days: -1),
                scene("quick-set-several", two, days: 0),
                scene("quick-set-cards", two, days: 0, cards: true),
                scene(
                    "quick-set-cards-many",
                    SetChoice(
                        sets: two.sets + [
                            MySet(id: "own-1a2b3c4d", days: 4, name: "The blue one", look: "pod"),
                            MySet(id: "minimed-sure-t", days: 2), MySet(id: "minimed-silhouette", days: 3),
                        ], next: extended.id), days: -1, cards: true),
                scene("quick-set-none", SetChoice(), days: nil),
                scene("quick-set-logged", two, days: 7, stored: logged),
                scene("quick-set-reservoir", one, days: 0, reservoir: t0 - 1320),
                scene("quick-treatment-time", one, days: 2, side: .treatment, when: .now),
                scene(
                    "quick-treatment-day", one, days: 2, side: .treatment,
                    when: .at(.init(year: 2025, month: 12, day: 24), minute: 20 * 60 + 14)),
                scene(
                    "quick-set-time", two, days: 2,
                    when: .at(TreatmentForm.Day(Date()).adding(-1), minute: 20 * 60 + 14)),
            ]
        }

        private static func waitingScenes(follow: FollowModel) -> [(String, AnyView)] {
            var out: [(String, AnyView)] = []
            let now = Date()
            func settings() -> SettingsModel {
                let store = InMemorySettingsStore()
                store.set(SourceKind.sukrara.rawValue, for: MacSettings.sourceKind)
                let m = SettingsModel(store: store, follow: follow, version: "0.20.0")
                m.source.following = { true }
                m.pane = .source
                return m
            }
            func add(_ name: String, _ m: SettingsModel, _ kind: SourceKind) {
                m.pages = [.connect(kind)]
                m.source.pending = kind
                out.append(
                    (
                        "settings-source-waiting-\(name)",
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                            ).settingsWindow(m, width: 560, height: 1300))
                    ))
            }
            // Nightscout waits while no site is saved: the form, and a pasted address's problem
            for name in ["form", "problem"] {
                let m = settings()
                m.nightscout.available = { true }
                m.nightscout.now = { now }
                if name == "problem" {
                    m.nightscout.siteDraft = "http://ns.example.org"
                    m.nightscout.connect()
                }
                add("nightscout-\(name)", m, .nightscout)
            }
            for (name, result) in [("form", LluConnectResult?.none), ("refused", .badCredentials)] {
                let m = settings()
                m.libreLinkUp.available = { true }
                m.libreLinkUp.now = { now }
                m.libreLinkUp.result = result
                if result != nil {
                    m.libreLinkUp.emailDraft = "alex@example.com"
                    m.libreLinkUp.passwordDraft = "synthetic"
                }
                add("librelinkup-\(name)", m, .libreLinkUp)
            }
            for (name, result) in [
                ("form", DexcomShareResult?.none), ("refused", .refused(again: true)),
                ("locked", .locked(until: now.addingTimeInterval(14 * 60))),
                ("noanswer", .unreachable), ("ratelimited", .rateLimited), ("stopped", .stopped),
            ] {
                let m = settings()
                m.dexcomShare.available = { true }
                m.dexcomShare.now = { now }
                m.dexcomShare.regionDraft = .ous
                m.dexcomShare.result = result
                if case .locked(let until) = result {
                    var s = DexcomShareSnapshot.off
                    s.locked = .init(region: .ous, name: "alex.example", until: until)
                    m.dexcomShare.snapshot = { [s] in s }
                }
                if result != nil {
                    m.dexcomShare.nameDraft = "alex.example"
                    m.dexcomShare.passwordDraft = "synthetic"
                }
                add("dexcomshare-\(name)", m, .dexcomShare)
            }
            let alex = CareLinkPatient(username: "wearer_a", name: "Alex Example")
            let leo = CareLinkPatient(username: "wearer_e", name: "Leo Example")
            let partner = CareLinkSnapshot(
                username: "partner_c", role: .carepartner, patients: [alex, leo], running: true)
            for (name, snapshot, result, signingIn) in [
                ("signin", CareLinkSnapshot.off, CareLinkConnectResult?.none, false),
                ("signingin", .off, nil, true), ("refused", .off, .refused, false),
                ("choose", partner, nil, false),
            ] {
                let m = settings()
                m.careLink.snapshot = { snapshot }
                m.careLink.available = { true }
                m.careLink.now = { now }
                m.careLink.result = result
                m.careLink.busy = signingIn
                m.careLink.signingIn = signingIn
                if name == "choose" { m.careLink.picked = leo.username }
                add("carelink-\(name)", m, .miniMed)
            }
            return out
        }

        /// MiniMed (CareLink) as the source (#216, docs/51): the online sources with it picked, the sign-in in each
        /// state, Settings › Source in each health state.
        private static func careLinkScenes(follow: FollowModel) -> [(String, AnyView)] {
            var out: [(String, AnyView)] = []
            let now = Date()
            let alex = CareLinkPatient(username: "wearer_a", name: "Alex Example")
            let leo = CareLinkPatient(username: "wearer_e", name: "Leo Example")
            func scratch(patient: String = "") -> InMemorySettingsStore {
                let s = InMemorySettingsStore()
                s.set(SourceKind.miniMed.rawValue, for: MacSettings.sourceKind)
                s.set(patient, for: MacSettings.careLinkPatient)
                s.set("ES", for: MacSettings.careLinkCountry)
                return s
            }
            func snap(
                _ outcome: SourceHealth.Outcome?, _ ages: [TimeInterval], username: String = "lucia_g",
                role: CareLinkRole = .patient, patients: [CareLinkPatient] = [], patient: String = "",
                signInAgain: Bool = false, blank: Bool = false
            ) -> CareLinkSnapshot {
                let readings = ages.map { Reading(t: now.addingTimeInterval(-$0), mgdl: 118) }
                return CareLinkSnapshot(
                    username: username, role: role, signInAgain: signInAgain, patients: patients, patient: patient,
                    name: patients.first { $0.username == patient }?.name ?? "", running: true, outcome: outcome,
                    readings: readings, monitoring: outcome == .ok,
                    sensor: CareLinkSensor(id: "s", end: Int(now.timeIntervalSince1970) + 9 * 86_400, state: .active),
                    blank: blank, lastUpload: blank ? readings.last?.t.addingTimeInterval(84) : nil)
            }
            let online = SetupModel(settings: SettingsModel(store: scratch(), follow: follow, version: "0.20.0"))
            online.pickedPhone = false
            online.pickedKind = .miniMed
            online.flow.open(.source)
            out.append(("setup-source-online-carelink", AnyView(SetupView(model: online, close: {}))))
            let connects: [(String, String, CareLinkSnapshot, CareLinkConnectResult?)] = [
                ("signin", "", .off, nil),
                ("refused", "", .off, .refused),
                ("choose", "", snap(nil, [], username: "partner_c", role: .carepartner, patients: [alex, leo]), nil),
                ("noone", "", snap(.notShared, [], username: "partner_c", role: .carepartner), .noOne),
                ("waiting", "", snap(nil, []), nil),
                ("received", "", snap(.ok, (0..<288).map { Double((287 - $0) * 300 + 100) }), nil),
            ]
            for (name, patient, snapshot, result) in connects {
                let m = SetupModel(
                    settings: SettingsModel(store: scratch(patient: patient), follow: follow, version: "0.20.0"))
                let cl = m.settings.careLink
                cl.snapshot = { snapshot }
                cl.available = { true }
                cl.now = { now }
                cl.result = result
                if name == "choose" { cl.picked = leo.username }
                m.flow.open(.follow)
                out.append(("setup-connect-carelink-\(name)", AnyView(SetupView(model: m, close: {}))))
            }
            let states: [(String, String, CareLinkSnapshot)] = [
                ("live", "", snap(.ok, [100, 400])),
                (
                    "carepartner", leo.username,
                    snap(
                        .ok, [100], username: "partner_c", role: .carepartner, patients: [alex, leo],
                        patient: leo.username)
                ),
                ("blank", "", snap(.ok, [1500, 1800], blank: true)),
                ("signedout", "", snap(.refused, [1500], signInAgain: true)),
                ("stopped", "", snap(.retired, [4000])),
                ("signin", "", .off),
            ]
            for (name, patient, snapshot) in states {
                let store = scratch(patient: patient)
                let m = SettingsModel(store: store, follow: follow, version: "0.20.0")
                m.careLink.snapshot = { snapshot }
                m.careLink.available = { true }
                m.careLink.now = { now }
                m.sensorLife.now = { now }
                m.sensorLife.sensor = {
                    snapshot.sensor.flatMap {
                        SensorLifeSettings(store: store).life(
                            .miniMed, said: SensorLives.Said(id: $0.id, end: $0.end), now: now.timeIntervalSince1970)
                    }
                }
                m.pane = .source
                m.pages = [.service(.miniMed)]
                out.append(
                    (
                        "settings-source-carelink-\(name)",
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                            ).settingsWindow(m, width: 560, height: 1120))
                    ))
            }
            return out
        }

        /// LibreLinkUp as the source (#213 step 2): the online sources with LibreLinkUp picked, Connect in each state,
        /// Settings › Source in each health state, and the treatment log this Mac keeps.
        private static func libreLinkUpScenes(follow: FollowModel) -> [(String, AnyView)] {
            var out: [(String, AnyView)] = []
            let now = Date()
            let ana = LluPerson(id: "11111111-2222-4333-8444-555555555555", name: "Ana Example")
            let leo = LluPerson(id: "66666666-7777-4888-9999-aaaaaaaaaaaa", name: "Leo")
            func scratch(patient: String = "") -> InMemorySettingsStore {
                let s = InMemorySettingsStore()
                s.set(SourceKind.libreLinkUp.rawValue, for: MacSettings.sourceKind)
                s.set(patient, for: MacSettings.libreLinkUpPatient)
                return s
            }
            func snap(
                _ outcome: SourceHealth.Outcome?, _ ages: [TimeInterval], email: String = "alex@example.com",
                people: [LluPerson] = [ana], signInAgain: Bool = false, sensorAgo: Int = 4 * 86_400
            ) -> LibreLinkUpSnapshot {
                LibreLinkUpSnapshot(
                    email: email, signInAgain: signInAgain, people: people, patient: ana.id, name: ana.name,
                    running: true, outcome: outcome,
                    readings: ages.map { Reading(t: now.addingTimeInterval(-$0), mgdl: 118) },
                    monitoring: outcome == .ok,
                    sensor: LluSensor(serial: "0D00ABC123", start: Int(now.timeIntervalSince1970) - sensorAgo))
            }
            // the sources this Mac reads itself, LibreLinkUp picked
            let online = SetupModel(settings: SettingsModel(store: scratch(), follow: follow, version: "0.15.0"))
            online.pickedPhone = false
            online.pickedKind = .libreLinkUp
            online.flow.open(.source)
            out.append(("setup-source-online-librelinkup", AnyView(SetupView(model: online, close: {}))))
            // Connect: the form, refused, several people, no one shared, waiting, received
            let connects: [(String, String, LibreLinkUpSnapshot, LluConnectResult?)] = [
                ("form", "", .off, nil),
                ("refused", "", .off, .badCredentials),
                ("toomany", "", .off, .rateLimited),
                ("choose", "", snap(nil, [], people: [ana, leo]), nil),
                ("noone", "", snap(nil, [], people: []), .noOne),
                ("pickedgone", ana.id, snap(.notShared, [3000], people: [leo]), nil),
                ("waiting", ana.id, snap(nil, []), nil),
                ("received", ana.id, snap(.ok, [60]), nil),
            ]
            for (name, patient, snapshot, result) in connects {
                let m = SetupModel(
                    settings: SettingsModel(store: scratch(patient: patient), follow: follow, version: "0.15.0"))
                let llu = m.settings.libreLinkUp
                llu.snapshot = { snapshot }
                llu.available = { true }
                llu.now = { now }
                llu.result = result
                if result == .badCredentials || result == .rateLimited {
                    llu.emailDraft = "alex@example.com"
                    llu.passwordDraft = "synthetic"
                }
                if name == "choose" { llu.picked = leo.id }
                m.flow.open(.follow)
                out.append(("setup-connect-librelinkup-\(name)", AnyView(SetupView(model: m, close: {}))))
            }
            // Settings › Source: live (one person), several people, new terms, not shared, password refused, signed out
            let states: [(String, String, LibreLinkUpSnapshot)] = [
                ("live", ana.id, snap(.ok, [70, 130])),
                // its sensor's 15 days were over 9 min ago, and it still sends (#343)
                ("pastend", ana.id, snap(.ok, [70, 130], sensorAgo: 15 * 86_400 + 540)),
                ("several", ana.id, snap(.ok, [70], people: [ana, leo])),
                ("terms", ana.id, snap(.terms, [1500])),
                ("notshared", ana.id, snap(.notShared, [3000], people: [])),
                ("pickedgone", ana.id, snap(.notShared, [3000], people: [leo])),
                ("refused", ana.id, snap(.refused, [1500], signInAgain: true)),
                ("signedout", "", .off),
            ]
            for (name, patient, snapshot) in states {
                let store = scratch(patient: patient)
                let m = SettingsModel(store: store, follow: follow, version: "0.15.0")
                m.libreLinkUp.snapshot = { snapshot }
                m.libreLinkUp.available = { true }
                m.libreLinkUp.now = { now }
                m.sensorLife.now = { now }
                m.sensorLife.sensor = {
                    snapshot.sensor.flatMap {
                        SensorLifeSettings(store: store).life(
                            .libreLinkUp, said: SensorLives.Said(id: $0.serial, start: $0.start),
                            now: now.timeIntervalSince1970)
                    }
                }
                m.sensorLife.latest = { snapshot.readings.map(\.t.timeIntervalSince1970).max() }
                if snapshot.signInAgain { m.libreLinkUp.emailDraft = snapshot.email }
                m.pane = .source
                m.pages = [.service(.libreLinkUp)]
                out.append(
                    (
                        "settings-source-librelinkup-\(name)",
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                            ).settingsWindow(m, width: 560, height: 1120))
                    ))
            }
            return out
        }

        /// Dexcom Share as the source (docs/56): the sources with it picked, Connect in each state, Settings › Source in
        /// each health state with the sensor started by hand.
        private static func dexcomShareScenes(follow: FollowModel) -> [(String, AnyView)] {
            var out: [(String, AnyView)] = []
            let now = Date()
            let id = "ous:11111111-2222-4333-8444-555555555555"
            func scratch(_ account: String = "", started: Bool = false) -> InMemorySettingsStore {
                let s = InMemorySettingsStore()
                s.set(SourceKind.dexcomShare.rawValue, for: MacSettings.sourceKind)
                s.set(account, for: MacSettings.dexcomShareAccount)
                if started { s.set(now.timeIntervalSince1970 - 3 * 86_400, for: MacSettings.manualStart) }
                return s
            }
            func snap(
                _ outcome: SourceHealth.Outcome?, _ ages: [TimeInterval], online: Bool = true, signInAgain: Bool = false
            ) -> DexcomShareSnapshot {
                DexcomShareSnapshot(
                    name: "alex.example", region: .ous, signInAgain: signInAgain, account: id, held: id, running: true,
                    outcome: outcome, online: online,
                    readings: ages.map { Reading(t: now.addingTimeInterval(-$0), mgdl: 118) },
                    monitoring: outcome == .ok)
            }
            var locked = DexcomShareSnapshot.off
            locked.locked = .init(region: .ous, name: "alex.example", until: now.addingTimeInterval(14 * 60))
            let online = SetupModel(settings: SettingsModel(store: scratch(), follow: follow, version: "0.24.0"))
            online.pickedPhone = false
            online.pickedKind = .dexcomShare
            online.flow.open(.source)
            out.append(("setup-source-online-dexcomshare", AnyView(SetupView(model: online, close: {}))))
            // Connect: the form, refused once and twice, locked, no answer, no glucose, waiting, received
            let connects: [(String, String, DexcomShareSnapshot, DexcomShareResult?)] = [
                ("form", "", .off, nil),
                ("refused", "", .off, .refused(again: false)),
                ("refusedagain", "", .off, .refused(again: true)),
                ("locked", "", locked, .locked(until: now.addingTimeInterval(14 * 60))),
                ("signingin", "", .off, nil),
                ("noanswer", "", .off, .unreachable),
                ("ratelimited", "", .off, .rateLimited),
                ("stopped", "", .off, .stopped),
                ("noglucose", "", snap(.ok, []), nil),
                ("waiting", id, snap(nil, []), nil),
                ("received", id, snap(.ok, [60]), nil),
            ]
            for (name, account, snapshot, result) in connects {
                let m = SetupModel(
                    settings: SettingsModel(store: scratch(account), follow: follow, version: "0.24.0"))
                let dexcom = m.settings.dexcomShare
                dexcom.snapshot = { snapshot }
                dexcom.available = { true }
                dexcom.now = { now }
                dexcom.regionDraft = .ous
                dexcom.result = result
                dexcom.busy = name == "signingin"
                if result != nil || dexcom.busy {
                    dexcom.nameDraft = "alex.example"
                    dexcom.passwordDraft = "synthetic"
                }
                m.flow.open(.follow)
                out.append(("setup-connect-dexcomshare-\(name)", AnyView(SetupView(model: m, close: {}))))
            }
            let states: [(String, String, DexcomShareSnapshot)] = [
                ("live", id, snap(.ok, [70])),
                ("late", id, snap(.ok, [9 * 60])),
                ("nothingnew", id, snap(.ok, [35 * 60])),
                ("noglucose", id, snap(.ok, [])),
                ("noanswer", id, snap(.server, [20 * 60])),
                ("offline", id, snap(.network, [20 * 60], online: false)),
                ("wait", id, snap(.rateLimited, [20 * 60])),
                ("stopped", id, snap(.retired, [60 * 60])),
                ("refused", id, snap(.refused, [25 * 60], signInAgain: true)),
                ("signedout", "", .off),
                // another account signed in: *Is it the same person?*
                ("another", id, snap(.ok, [70])),
            ]
            for (name, account, snapshot) in states {
                let store = scratch(account, started: name == "live")
                let m = SettingsModel(store: store, follow: follow, version: "0.24.0")
                m.dexcomShare.snapshot = { snapshot }
                if name == "another" { m.dexcomShare.confirming = "ous:99999999-2222-4333-8444-555555555555" }
                m.dexcomShare.available = { true }
                m.dexcomShare.now = { now }
                m.dexcomShare.regionDraft = .ous
                m.sensorLife.now = { now }
                m.pane = .source
                m.pages = [.service(.dexcomShare)]
                out.append(
                    (
                        "settings-source-dexcomshare-\(name)",
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                            ).settingsWindow(m, width: 560, height: 760))
                    ))
            }
            return out
        }

        /// Nightscout as the source (#213 step 1): setup's first question, the online sources, Connect in each state,
        /// Settings › Source in each health state, and the treatment log with the site's read-only entries.
        private static func nightscoutScenes(follow: FollowModel) -> [(String, AnyView)] {
            var out: [(String, AnyView)] = []
            let now = Date()
            func scratch(_ kind: SourceKind?) -> InMemorySettingsStore {
                let s = InMemorySettingsStore()
                if let kind { s.set(kind.rawValue, for: MacSettings.sourceKind) }
                return s
            }
            func readings(_ ages: [TimeInterval]) -> [Reading] {
                ages.map { Reading(t: now.addingTimeInterval(-$0), mgdl: 118) }
            }
            func snap(_ outcome: SourceHealth.Outcome?, _ ages: [TimeInterval], readOnly: Bool = false)
                -> NightscoutSnapshot
            {
                NightscoutSnapshot(
                    outcome: outcome, host: "ns.example.org", readings: readings(ages), monitoring: outcome == .ok,
                    readOnly: readOnly)
            }
            // the first question: "No · Read it here"
            for (name, picked) in [("setup-phone-no", false as Bool?)] {
                let m = SetupModel(settings: SettingsModel(store: scratch(nil), follow: follow, version: "0.12.0"))
                m.pickedPhone = picked
                m.flow.open(.phone)
                out.append((name, AnyView(SetupView(model: m, close: {}))))
            }
            // the sources this Mac reads itself, Nightscout picked
            let online = SetupModel(settings: SettingsModel(store: scratch(nil), follow: follow, version: "0.12.0"))
            online.pickedPhone = false
            online.pickedKind = .nightscout
            online.flow.open(.source)
            out.append(("setup-source-online", AnyView(SetupView(model: online, close: {}))))
            // Connect: the form with a pasted address's problem, connecting, refused, waiting, received
            let connects: [(String, String, NightscoutSnapshot, NightscoutSite.Problem?)] = [
                ("form", "", .off, nil), ("problem", "", .off, .https), ("connecting", "x", snap(nil, []), nil),
                ("refused", "x", snap(.refused, []), nil), ("unreachable", "x", snap(.server, []), nil),
                ("waiting", "x", snap(.ok, []), nil), ("received", "x", snap(.ok, [60]), nil),
            ]
            for (name, site, snapshot, problem) in connects {
                let store = scratch(.nightscout)
                if !site.isEmpty { store.set("https://ns.example.org", for: MacSettings.nightscoutURL) }
                let m = SetupModel(settings: SettingsModel(store: store, follow: follow, version: "0.12.0"))
                m.settings.nightscout.snapshot = { snapshot }
                m.settings.nightscout.available = { true }
                m.flow.open(.follow)
                if problem != nil {
                    m.settings.nightscout.siteDraft = "http://ns.example.org"
                    m.settings.nightscout.connect()
                }
                out.append(("setup-connect-nightscout-\(name)", AnyView(SetupView(model: m, close: {}))))
            }
            // Settings › Source: live, late, signed out, nothing new, a token that can only read; the history row's
            // automatic fill (#299): filling by itself, bringing back, stopped by the person, retrying
            func filling(_ status: FillStatus) -> NightscoutSnapshot {
                var s = snap(.ok, [120, 420])
                s.fill = status
                if status == .running { s.bringingBackTo = now.addingTimeInterval(-400 * 86_400) }
                return s
            }
            let states: [(String, NightscoutSnapshot)] = [
                ("live", filling(.fills)), ("late", snap(.ok, [600])), ("signedout", snap(.refused, [1500])),
                ("silent", snap(.ok, [1500])), ("readonly", snap(.ok, [60], readOnly: true)),
                ("fill-running", filling(.running)), ("fill-stopped", filling(.stopped)),
                ("fill-retrying", filling(.retrying)),
            ]
            for (name, snapshot) in states {
                let store = scratch(.nightscout)
                store.set("https://ns.example.org", for: MacSettings.nightscoutURL)
                let m = SettingsModel(store: store, follow: follow, version: "0.12.0")
                m.nightscout.snapshot = { snapshot }
                m.nightscout.available = { true }
                m.nightscout.hasSecret = true
                m.pane = .source
                m.pages = [.service(.nightscout)]
                out.append(
                    (
                        "settings-source-nightscout-\(name)",
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                            ).settingsWindow(m, width: 560, height: 1180))
                    ))
            }
            // the sensor's start set by the person (a site without a Sensor Start), and the picker open on it
            for name in ["manual", "picking"] {
                let store = scratch(.nightscout)
                store.set("https://ns.example.org", for: MacSettings.nightscoutURL)
                store.set(
                    (now.timeIntervalSince1970 - 2 * 86_400 - 3 * 3600).rounded(.down), for: MacSettings.manualStart)
                store.setNumber(14_400, for: MacSettings.nightscoutWear)
                let m = SettingsModel(store: store, follow: follow, version: "0.15.0")
                let snapshot = snap(.ok, [120, 420])
                m.nightscout.snapshot = { snapshot }
                m.nightscout.available = { true }
                m.nightscout.hasSecret = true
                m.sensorLife.now = { now }
                if name == "picking" { m.sensorLife.pick() }
                m.pane = .source
                m.pages = [.service(.nightscout)]
                out.append(
                    (
                        "settings-source-nightscout-\(name)",
                        AnyView(
                            SettingsView(
                                model: m, loginItem: nil, updates: Self.updates, openFollow: {}, openAbout: {}
                            ).settingsWindow(m, width: 560, height: 1240))
                    ))
            }
            // the treatment log: this Mac's own and the site's, read-only
            let t0 = Int64(now.timeIntervalSince1970)
            let own = Treatment(id: "o1", k: .rapid, a: 3.5, t: t0 - 900, u: 1, o: .mac)
            let site = [
                Treatment(id: "s1", k: .carbs, a: 45, t: t0 - 1800, u: 1, o: .phone),
                Treatment(id: "s2", k: .rapid, a: 4.5, t: t0 - 1800, n: "", u: 1, o: .phone),
            ]
            let tm = TreatmentsModel(rows: [], canWrite: true, actions: nil)
            tm.pulled = Set(site.map(\.id))
            tm.sync([own] + site, deliveries: ["o1": .sent], canWrite: true)
            out.append(
                ("treatments-nightscout", AnyView(TreatmentsView(model: tm, add: {}).frame(width: 460, height: 380))))
            return out
        }

        /// Renders `view` inside an off-screen window: lists (NSTableView), tab strips and toolbars only draw their
        /// content once they're in a window.
        static func png(_ view: some View, appearance: NSAppearance.Name) throws -> Data {
            let host = NSHostingView(rootView: view)
            host.appearance = NSAppearance(named: appearance)
            let size = host.fittingSize
            let window = NSWindow(
                contentRect: CGRect(origin: CGPoint(x: -20_000, y: -20_000), size: size), styleMask: [.borderless],
                backing: .buffered, defer: false)
            window.isReleasedWhenClosed = false
            window.appearance = host.appearance
            window.contentView = host
            host.frame = CGRect(origin: .zero, size: size)
            window.orderFrontRegardless()
            for _ in 0..<4 {
                host.layoutSubtreeIfNeeded()
                host.displayIfNeeded()
                RunLoop.main.run(until: Date().addingTimeInterval(0.05))
            }
            defer { window.orderOut(nil) }
            guard let rep = host.bitmapImageRepForCachingDisplay(in: host.bounds) else { throw SnapError.render }
            host.cacheDisplay(in: host.bounds, to: rep)
            guard let data = rep.representation(using: .png, properties: [:]) else { throw SnapError.render }
            return data
        }

        enum SnapError: Error { case render }

        /// The brand's app icon for About (a render isn't the app bundle, whose icon this is).
        static var brandIcon: NSImage { BrandIcon.image ?? NSApp.applicationIconImage }

    }

    /// A login item service in a fixed state (snapshots never touch the real login items).
    struct SnapLogin: LoginService {
        var status: SMAppService.Status
        var refuses = false
        struct Refused: LocalizedError {
            var errorDescription: String? { "Operation not permitted" }
        }
        func register() throws { if refuses { throw Refused() } }
        func unregister() throws {}
    }

    /// Finishes the window a render draws in (`windowPNG`) as the app does: `configure` once it is in a window.
    struct SnapWindow: NSViewRepresentable {
        let configure: (NSWindow) -> AnyObject?

        final class Host: NSView {
            var configure: ((NSWindow) -> AnyObject?)?
            var kept: AnyObject?
            override func viewDidMoveToWindow() {
                super.viewDidMoveToWindow()
                guard let window, let configure else { return }
                self.configure = nil
                kept = configure(window)
            }
        }

        func makeNSView(context: Context) -> Host {
            let v = Host()
            v.configure = configure
            return v
        }
        func updateNSView(_ nsView: Host, context: Context) {}
    }

    extension View {
        /// The settings window as the app opens it (`SettingsWindowChrome`: the toolbar, the pane's title), drawn at
        /// `height` so the whole form shows.
        func settingsWindow(_ model: SettingsModel, width: CGFloat, height: CGFloat) -> some View {
            frame(width: SettingsWindowChrome.width, height: height)
                .background(
                    SnapWindow { SettingsWindowChrome(window: $0, model: model, fitsPane: false) })
        }

        /// The About window as the app opens it (`AboutWindow`).
        func aboutWindow() -> some View {
            background(
                SnapWindow {
                    AboutWindow.configure($0)
                    return nil
                })
        }
    }
#endif
