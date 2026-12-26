// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Network
import SukraraCore
import SukraraGraph
import SukraraIntents
import SukraraShare

/// The menu bar app shell. Services start only through `plan.services.start(using:)` (`AppServices`), before the
/// model and UI exist, so a notification answer that launched the app finds the alert engine already restored.
public final class AppDelegate: NSObject, NSApplicationDelegate {
    public let model: AppModel
    private let services: AppServices
    private let contextMenu = ContextMenu()
    private var statusItem: StatusItemController?
    private var observers: [NSObjectProtocol] = []
    private let network = NWPathMonitor()
    /// The last path status (nil before the monitor's first report).
    private var networkSatisfied: Bool?
    private let store: DefaultsSettingsStore
    private var windows: WindowCoordinator?
    /// The wearer's mirrored settings while following (nil otherwise).
    private var wearer: WearerSettings?
    private var settingsPending = false
    /// `sukrara:` links held until the windows exist (a link that launches the app arrives before them).
    private var linkInbox = LinkInbox()
    /// *Read Glucose Aloud* and its system-wide keys (none in a snapshot run).
    private let readAloud = ReadAloud()
    private var shortcut: GlobalShortcut?

    /// What ChatGPT, Claude, Spotlight and Shortcuts ask (docs/69).
    private let assistants: AssistantsModel

    /// `updater`: the GitHub executable's Sparkle (started only when the plan allows `.updater`); nil in the App Store
    /// executable.
    public init(plan: LaunchPlan, updater: (() -> any UpdaterEngine)? = nil) {
        let services = AppServices(plan: plan, updater: updater)
        plan.services.start(using: services)
        self.services = services
        store = DefaultsSettingsStore(defaults: services.defaults)
        assistants = AssistantsModel(
            file: plan.data.paths.appSupport.appending(path: "assistants.json"), socket: Self.assistantSocket(plan))
        model = services.model()
        model.stops = services.stops
        model.unit = store.unit
        model.graph = GraphConfig.load(from: store, wearer: nil)
        model.menubarStyle = MenubarStyle(store: store)
        model.widgetGraph = GraphConfig.load(from: store, wearer: nil, place: .widget)
        model.setConfig = SetConfig(store: store)
        model.takePump(from: store)
        // 0.22's switch, left behind by the update: only a reason to ask, never an answer
        model.pumpAsked = services.defaults.bool(forKey: "pumpUser") /* settings-ok: 0.22's, no setting any more */
        if model.lan != nil || model.nightscout != nil {
            let secrets = services.secrets
            self.secrets = secrets
            lanSecret = KeptSecret { try JugglucoModel.readSecret(secrets) }
            nightscoutSecret = KeptSecret { try NightscoutModel.readSecret(secrets) }
        }
    }

    /// The Nightscout source's token or API secret (nil when this run has no source of its own).
    private var nightscoutSecret: KeptSecret?

    /// The site, token and treatments switch while Nightscout is the source with a site, else nil.
    private var nightscoutConfig: NightscoutConfig? {
        let site = store.value(MacSettings.nightscoutURL)
        guard storedKind == .nightscout, !site.isEmpty else { return nil }
        return NightscoutConfig(
            site: site, secret: nightscoutSecret?.value ?? "",
            treatments: store.value(MacSettings.nightscoutTreatments),
            unreadable: nightscoutSecret?.unreadable ?? false,
            refused: nightscoutSecret?.refused ?? false)
    }

    /// Whom LibreLinkUp reads while it is the source and someone is picked, else nil (its account is the source's own,
    /// in the Keychain).
    private var libreLinkUpConfig: LibreLinkUpConfig? {
        let patient = store.value(MacSettings.libreLinkUpPatient)
        guard storedKind == .libreLinkUp, !patient.isEmpty else { return nil }
        return LibreLinkUpConfig(patient: patient)
    }

    /// The Dexcom account read while Dexcom Share is the source, else nil (its name and password are the source's own, in
    /// the Keychain).
    private var dexcomShareConfig: DexcomShareConfig? {
        let account = store.value(MacSettings.dexcomShareAccount)
        guard storedKind == .dexcomShare, !account.isEmpty else { return nil }
        return DexcomShareConfig(account: account)
    }

    /// Whom CareLink reads while MiniMed is the source ("" = the account's own, or no one picked yet: the source
    /// says so); its account is the source's own, in the Keychain.
    private var careLinkConfig: CareLinkConfig? {
        guard storedKind == .miniMed else { return nil }
        return CareLinkConfig(patient: store.value(MacSettings.careLinkPatient))
    }

    /// The Keychain holding Juggluco's API secret (nil when this run has no Juggluco source).
    private var secrets: (any SecretStoring)?
    /// Juggluco's API secret (nil when this run has no source of its own).
    private var lanSecret: KeptSecret?

    /// Juggluco's address and secret while it is the source (`source.kind` lanJuggluco), else nil.
    private var lanConfig: LanConfig? {
        storedKind == .lanJuggluco
            ? LanConfig(address: store.value(MacSettings.jugglucoAddress), secret: lanSecret?.value ?? "") : nil
    }

    /// The source as answered (nil = not answered yet).
    private var storedKind: SourceKind? { SourceKind(rawValue: store.value(MacSettings.sourceKind)) }

    public func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.mainMenu = MainMenu.make()
        let windows = WindowCoordinator(model: model, store: store) { [services] in
            await services.requestNotifications()
        }
        self.windows = windows
        windows.follow.makeCamera = services.scannerCamera
        windows.makeListener = services.speechListener
        services.alertSounded = { [weak windows] in windows?.alertSounded() }
        // the Keychain gave a source's secret after all, or the person refused it: the source hears it
        for secret in [lanSecret, nightscoutSecret] { secret?.onChange = { [weak self] in self?.settingsChanged() } }
        model.readSecrets = { [weak self] byPerson in
            self?.lanSecret?.readNow(byPerson: byPerson)
            self?.nightscoutSecret?.readNow(byPerson: byPerson)
        }
        let juggluco = windows.settings.juggluco
        juggluco.secrets = secrets
        juggluco.available = { [weak model] in model?.lan != nil }
        juggluco.state = { [weak model] in model?.lanSnapshot.state ?? .off }
        juggluco.snapshot = { [weak model] in model?.lanSnapshot ?? .off }
        juggluco.retry = { [weak model] in model?.retryLan() }
        juggluco.useOther = { [weak model] in model?.useOtherLanSensor($0) }
        juggluco.answer = { [weak model] in model?.answerLan($0, host: $1) }
        juggluco.bringBack = { [weak model] in model?.bringBackLan() }
        juggluco.stopBringingBack = { [weak model] in model?.stopLanBringBack() }
        juggluco.secretChanged = { [weak self] secret in
            self?.lanSecret?.set(secret)
            self?.settingsChanged()
        }
        let nightscout = windows.settings.nightscout
        nightscout.secrets = secrets
        nightscout.available = { [weak model] in model?.nightscout != nil }
        nightscout.snapshot = { [weak model] in model?.nightscoutSnapshot ?? .off }
        nightscout.retry = { [weak model] in model?.retryNightscout() }
        nightscout.bringBack = { [weak model] in model?.bringBackNightscout() }
        nightscout.stopBringingBack = { [weak model] in model?.stopNightscoutBringBack() }
        nightscout.moveSite = { [weak self, weak model] from, to in
            await model?.moveNightscout(from: from, to: to)
            self?.assistants.siteMoved(from: AppModel.nightscoutIdentity(from), to: AppModel.nightscoutIdentity(to))
        }
        nightscout.secretChanged = { [weak self] secret in
            self?.nightscoutSecret?.set(secret)
            self?.settingsChanged()
        }
        let libreLinkUp = windows.settings.libreLinkUp
        libreLinkUp.available = { [weak model] in model?.libreLinkUp != nil }
        libreLinkUp.snapshot = { [weak model] in model?.libreLinkUpSnapshot ?? .off }
        libreLinkUp.retry = { [weak model] in model?.retryLibreLinkUp() }
        libreLinkUp.signIn = { [weak model] email, password in
            await model?.connectLibreLinkUp(email: email, password: password)
        }
        libreLinkUp.recheckSource = { [weak model] saved in await model?.recheckLibreLinkUp(saved: saved) }
        libreLinkUp.signOutSource = { [weak model] in model?.signOutLibreLinkUp() }
        let dexcomShare = windows.settings.dexcomShare
        dexcomShare.available = { [weak model] in model?.dexcomShare != nil }
        dexcomShare.snapshot = { [weak model] in model?.dexcomShareSnapshot ?? .off }
        dexcomShare.sensor = { [weak model] in model?.dexcomShareSensor }
        dexcomShare.retry = { [weak model] in model?.retryDexcomShare() }
        dexcomShare.signIn = { [weak model] region, name, password in
            await model?.connectDexcomShare(region: region, name: name, password: password)
        }
        dexcomShare.checkSource = { [weak model] in await model?.checkDexcomShare() }
        dexcomShare.settle = { [weak model] same in await model?.settleDexcomShare(same: same) }
        dexcomShare.signOutSource = { [weak model] in model?.signOutDexcomShare() }
        let careLink = windows.settings.careLink
        careLink.available = { [weak model] in model?.careLink != nil }
        careLink.snapshot = { [weak model] in model?.careLinkSnapshot ?? .off }
        careLink.retry = { [weak model] in model?.retryCareLink() }
        careLink.begin = { [weak model] country in await model?.beginCareLink(country: country) }
        careLink.finish = { [weak model] callback in await model?.finishCareLink(callback: callback) }
        careLink.recheckSource = { [weak model] saved in await model?.recheckCareLink(saved: saved) }
        careLink.signOutSource = { [weak model] in model?.signOutCareLink() }
        windows.settings.need = { [weak model] window in model?.slots?.need(window) }
        let alsoSaved = windows.settings.alsoSaved
        alsoSaved.keptNotShown = { [weak model] in model?.keptNotShown() ?? [] }
        alsoSaved.deleteKept = { [weak model] id in model?.deleteKept(id) }
        alsoSaved.forgetNightscoutSource = { [weak model] in await model?.forgetNightscout() }
        // a Mac updated with a live follow behind another source: asked in Settings › Source, never left unasked
        model.onFollowBehind = { [weak windows] inUse in
            windows?.settings.leave.askBehind(inUse)
            windows?.openSettings(pane: .source)
        }
        windows.settings.sensorLife.sensor = { [weak model] in model?.sourceSensor }
        windows.settings.sensorLife.latest = { [weak model] in model?.readings.last?.t.timeIntervalSince1970 }
        windows.settings.sensorLife.sourceStart = { [weak model] in model?.sourceStart }
        model.onWearerSettings = { [weak self, weak windows] snapshot in
            let theirs = WindowCoordinator.wearerSettings(snapshot)
            windows?.settings.settleNight(snapshot.link, theirs)
            self?.services.wearerSettings(theirs)
        }
        model.onSnapshot = { [weak self, weak windows] snapshot in
            windows?.apply(snapshot)
            self?.wearerChanged(WindowCoordinator.wearerSettings(snapshot))
        }
        contextMenu.openSettings = { [weak windows] in windows?.openSettings() }
        contextMenu.openAbout = { [weak windows] in windows?.openAbout() }
        contextMenu.openTreatments = { [weak windows] in windows?.openTreatments() }
        contextMenu.openReport = { [weak windows] in windows?.openReport() }
        contextMenu.openPump = { [weak windows] in windows?.openPump() }
        contextMenu.logSetChange = { [weak windows] in windows?.logSetChange() }
        contextMenu.pumpLinked = { [weak model] in model?.pumpLinked ?? false }
        contextMenu.logsSetChanges = { [weak model] in model?.logsSetChanges ?? false }
        contextMenu.openGuide = { [weak windows] in windows?.openGuide() }
        var links = PanelLinks(
            setup: windows.setup, treatments: windows.treatments,
            openSetup: { [weak self] in self?.fromPanel { $0.openSetup() } },
            openFollow: { [weak self] in self?.fromPanel { $0.openFollow() } },
            openAddTreatment: { [weak self] in self?.fromPanel { $0.openAddTreatment() } },
            openTreatments: { [weak self] in self?.fromPanel { $0.openTreatments() } },
            openReport: { [weak self] in self?.fromPanel { $0.openReport() } },
            openSettings: { [weak self] in self?.fromPanel { $0.openSettings() } },
            openSettingsPane: { [weak self] pane in self?.fromPanel { $0.openSettings(pane: pane) } })
        links.openPump = { [weak self] in self?.fromPanel { $0.openPump() } }
        links.logSetChange = { [weak self] in self?.fromPanel { $0.logSetChange() } }
        links.treat = { [weak self] in self?.fromPanel { $0.openAddTreatment(treatment: true) } }
        links.openGuide = { [weak self] in self?.fromPanel { $0.openGuide() } }
        links.updateSukrara = { [weak model] in
            guard let model else { return }
            if let updates = model.updates {
                updates.checkNow()
            } else {
                NSWorkspace.shared.open(AppModel.appStorePage)
            }
        }
        let statusItem = StatusItemController(model: model, menu: contextMenu, links: links)
        statusItem.onOpen = { [weak self, weak model] in
            self?.refreshNotificationPermission()
            model?.loadHistory()
        }
        self.statusItem = statusItem
        statusItem.readAloud = { [weak self] in self?.readGlucoseAloud() }
        contextMenu.readAloud = { [weak self] in self?.readGlucoseAloud() }
        // only the real app takes the system-wide keys: a render, a synthetic or an offline dev run never answers them
        // (the person's own copy may be running beside it)
        if model.plan.mode == .normal && !model.plan.isOffline {
            shortcut = GlobalShortcut { [weak self] in self?.readGlucoseAloud() }
        }
        contextMenu.shortcutOn = { [weak self] in self?.shortcut?.isOn == true }
        shortcut?.set(on: store.value(MacSettings.readAloudShortcut))
        windows.statusItemFrame = { [weak statusItem] in statusItem?.screenFrame }
        contextMenu.hasUpdater = model.plan.distribution.hasOwnUpdater
        contextMenu.updates = model.updates
        services.openPanel = { [weak statusItem] in statusItem?.showPanel() }
        services.updateSukrara = links.updateSukrara
        services.logSetChange = { [weak windows] in windows?.logSetChange() }
        windows.follow.updateSukrara = links.updateSukrara
        windows.openPanel = { [weak statusItem] in statusItem?.showPanel() }
        // a notification's Treatment: only where Add Treatment can open, an answer to that side's alert (THE kinds' order
        // counts it as ringing: carbs focused for the alerts carbs answer)
        model.alerts?.canLog = { [weak model] in model.map { AddTreatmentAvailability($0) == .available } ?? false }
        model.alerts?.openAddTreatment = { [weak self] side in
            self?.fromPanel { $0.openAddTreatment(answering: side.mainKind) }
        }
        // the quiet-alerts warning hidden on purpose: the panel's Hide Warning and Settings › Alerts' Show Warning
        let hidden = QuietWarning.decode(store.value(MacSettings.quietHidden))
        model.quietHidden = hidden
        windows.settings.quietHidden = hidden
        model.onQuietHidden = { [weak self] in self?.storeQuietHidden($0) }
        // the one-time Alert sources tip (SPEC §2): closed for good with Not Now
        model.ringsTipClosed = store.value(MacSettings.alertRingsTipClosed)
        model.onRingsTipClosed = { [weak self] in self?.store.set(true, for: MacSettings.alertRingsTipClosed) }
        // the card guide's tip (#303): a day after the first use on this Mac, until See Examples or Not Now
        model.guideTipClosed = store.value(MacSettings.guideTipClosed)
        model.firstUse = GuideTip.firstUse(model.plan.data.paths)
        model.onGuideTipClosed = { [weak self] in self?.store.set(true, for: MacSettings.guideTipClosed) }
        windows.settings.showQuietWarning = { [weak model] in model?.hideQuietWarning(false) }
        windows.settings.checkNotifications = { [weak self] in self?.refreshNotificationPermission() }
        services.permissionChanged = { [weak self] in self?.refreshNotificationPermission() }
        assistants.facts = { [weak model] in model?.assistantFacts }
        assistants.refresh = { [weak model] in await model?.refreshHistory() }
        assistants.whose = { [weak model] in model?.glucoseWhose }
        assistants.person = { [weak model] in model?.shownIdentity }
        // after what the model is in the middle of: the switch going off is a change of the settings
        model.onPerson = { [assistants] in Task { assistants.checkPerson() } }
        assistants.turnOff = { [store] in store.set(false, for: MacSettings.assistantsAsk) }
        windows.settings.assistants = assistants
        AssistantSetup.clear()
        assistants.set(on: store.value(MacSettings.assistantsAsk))
        AssistantDoor.answer = { [assistants, started = ContinuousClock.now] in
            await assistants.answerSoon($0, started: started)
        }
        observeSystemTime()
        observeClockStyle()
        observeNetwork()
        refreshNotificationPermission()
        model.sourceKind = storedKind
        model.lanConfig = lanConfig
        model.nightscoutConfig = nightscoutConfig
        model.libreLinkUpConfig = libreLinkUpConfig
        model.dexcomShareConfig = dexcomShareConfig
        model.careLinkConfig = careLinkConfig
        model.sensorLifeSettings = SensorLifeSettings(store: store)
        model.alerts?.ringsHold = { [weak model] s, t in
            guard let model else { return false }
            return PumpRings.holds(
                answeredFor: s.ringsPump, pump: model.alarmPump, read: model.pump,
                now: Int64(t.timeIntervalSince1970))
        }
        model.onRingsStale = { [weak windows] in windows?.settings.forgetRings() }
        model.run()
        if case .snapshot = model.plan.mode {} else { windows.showSetupIfFirstRun() }
        // after the first-run setup window: an invite link that launched the app opens its Follow step
        for url in linkInbox.launched() { windows.open(url) }
        AppLog.app.info(
            "launched (offline: \(self.model.plan.isOffline, privacy: .public); \(self.services.entitlements.summary, privacy: .public))"
        )
    }

    /// Read Glucose Aloud (menu, VoiceOver action, ⌃⇧⌘G): what VoiceOver says for the menu bar value, said now.
    private func readGlucoseAloud() {
        readAloud.toggle(model.menubarTitle.accessibilityLabel, from: statusItem?.accessibilityElement)
    }

    /// A panel row: close the panel, then open its window.
    private func fromPanel(_ open: (WindowCoordinator) -> Void) {
        statusItem?.closePanel()
        if let windows { open(windows) }
    }

    /// Settings… ⌘, in the main menu (reached through the responder chain while a Sukrara window is key).
    @objc func showSettings(_ sender: Any?) {
        fromPanel { $0.openSettings() }
    }

    /// About Sukrara in the main menu.
    @objc func showAbout(_ sender: Any?) {
        fromPanel { $0.openAbout() }
    }

    /// Help › Graph and Metrics in the main menu.
    @objc func showGuide(_ sender: Any?) {
        fromPanel { $0.openGuide() }
    }

    public func applicationDidBecomeActive(_ notification: Notification) {
        refreshNotificationPermission()
        model.loginItem?.refresh()
        // back from System Settings › Local Network: look for Juggluco now, not in a minute
        if model.lanSnapshot.state == .localNetworkDenied { model.retryLan() }
    }

    /// How long Quit waits for the follower runtime and Juggluco to stop before it ends the app anyway.
    static let quitTimeout: Duration = .seconds(2)
    private var quitting = false
    private var quitAnswered = false

    /// Quit (menu, logout, restart) waits until the model has stopped what it started (relay sockets closed, the
    /// runtime's state saved), at most `quitTimeout`, then ends the app.
    public func applicationShouldTerminate(_ sender: NSApplication) -> NSApplication.TerminateReply {
        guard !quitting else { return .terminateLater }
        quitting = true
        services.stops?.quit()
        network.cancel()
        Task { [weak self] in
            await self?.model.stop()
            self?.answerQuit()
        }
        Task { [weak self] in
            try? await Task.sleep(for: Self.quitTimeout)
            self?.answerQuit()
        }
        return .terminateLater
    }

    private func answerQuit() {
        guard !quitAnswered else { return }
        quitAnswered = true
        NSApp.reply(toApplicationShouldTerminate: true)
    }

    public func applicationWillTerminate(_ notification: Notification) {
        network.cancel()
        AssistantSetup.clear()
    }

    /// `sukrara:` links (Info.plist CFBundleURLTypes) and the web invite `https://sukrara.mauri.app/join#…` (given to
    /// the app with `open -a Sukrara <link>` or dropped on it): invite links go to the follow step's confirmation,
    /// `sukrara://treatment/new` to Add treatment, `sukrara://open` to the panel; anything else is ignored
    /// (`AppLink`). A link that launches the app arrives before `applicationDidFinishLaunching` made the windows: it
    /// waits in `linkInbox` until then.
    public func application(_ application: NSApplication, open urls: [URL]) {
        for url in linkInbox.receive(urls) { windows?.open(url) }
    }

    /// A universal link: the web invite clicked in Safari, Mail, Messages… opens the app (Associated Domains,
    /// `applinks:sukrara.mauri.app`, only in a build with a provisioning profile; the site's
    /// `.well-known/apple-app-site-association` lists the app). It goes the way of every link: the follow step's
    /// confirmation, waiting out a launch in `linkInbox`. Anything else isn't Sukrara's (Safari opens it).
    public func application(
        _ application: NSApplication, continue userActivity: NSUserActivity,
        restorationHandler: @escaping ([any NSUserActivityRestoring]) -> Void
    ) -> Bool {
        guard let url = AppLink.universal(type: userActivity.activityType, url: userActivity.webpageURL) else {
            return false
        }
        for url in linkInbox.receive([url]) { windows?.open(url) }
        return true
    }

    /// Timers don't run while the Mac sleeps and a clock change moves every deadline: re-check alerts and freshness.
    private func observeSystemTime() {
        let workspace = NSWorkspace.shared.notificationCenter
        observers.append(
            workspace.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) {
                [weak self] _ in
                Task { @MainActor in self?.model.didWake() }
            })
        observers.append(
            NotificationCenter.default.addObserver(
                forName: UserDefaults.didChangeNotification, object: nil, queue: .main
            ) { [weak self] _ in
                Task { @MainActor in self?.scheduleSettingsChanged() }
            })
        observers.append(
            NotificationCenter.default.addObserver(forName: .NSSystemClockDidChange, object: nil, queue: .main) {
                [weak self] _ in
                Task { @MainActor in self?.model.systemTimeChanged() }
            })
    }

    /// System Settings › 24-hour time or the time zone changed: every time on screen and in the widgets follows.
    private func observeClockStyle() {
        for name in Clock.changeNotifications {
            observers.append(
                NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                    NSTimeZone.resetSystemTimeZone()  // Foundation may keep the zone it read first
                    Task { @MainActor in
                        self?.model.clockStyleChanged()
                        self?.windows?.treatments.clockStyle += 1
                    }
                })
        }
    }

    /// The network came back: reconnect the relays now instead of waiting for the pool's watchdog (up to 270 s).
    private func observeNetwork() {
        guard
            model.follower != nil || model.lan != nil || model.nightscout != nil || model.libreLinkUp != nil
                || model.dexcomShare != nil || model.careLink != nil
        else {
            return
        }
        // only a transition to satisfied: the monitor's first callback (at start) reports the current path, and the
        // runtime is connecting then anyway
        network.pathUpdateHandler = { [weak self] path in
            let satisfied = path.status == .satisfied
            Task { @MainActor in self?.pathChanged(satisfied: satisfied) }
        }
        network.start(queue: .main)
    }

    private func pathChanged(satisfied: Bool) {
        defer { networkSatisfied = satisfied }
        if satisfied && networkSatisfied == false { model.networkCameBack() }
        if satisfied != networkSatisfied { model.network(online: satisfied) }
    }

    /// Many defaults written together (one Settings edit stores every card setting) are handled once.
    private func scheduleSettingsChanged() {
        guard !settingsPending else { return }
        settingsPending = true
        Task { @MainActor in
            settingsPending = false
            settingsChanged()
        }
    }

    /// A defaults change (Settings window, another process): the alert rules, the unit and the card follow.
    private func settingsChanged() {
        services.settingsChanged()
        windows?.settings.alerts.reload()
        var graph = GraphConfig.load(from: store, wearer: wearer)
        var widgetGraph = GraphConfig.load(from: store, wearer: wearer, place: .widget)
        graph.pumpArrows = model.pumpArrows
        widgetGraph.pumpArrows = model.pumpArrows
        let changed = model.unit != store.unit || model.graph != graph || model.widgetGraph != widgetGraph
        if model.unit != store.unit { model.unit = store.unit }
        if model.graph != graph { model.graph = graph }
        let menubar = MenubarStyle(store: store)
        if model.menubarStyle != menubar { model.menubarStyle = menubar }
        if model.widgetGraph != widgetGraph { model.widgetGraph = widgetGraph }
        if changed { model.feedWidget(settingsChanged: true) }
        model.sourceKind = storedKind
        model.lanConfig = lanConfig
        model.nightscoutConfig = nightscoutConfig
        model.libreLinkUpConfig = libreLinkUpConfig
        model.dexcomShareConfig = dexcomShareConfig
        model.careLinkConfig = careLinkConfig
        model.sensorLifeSettings = SensorLifeSettings(store: store)
        model.setConfig = SetConfig(store: store)
        model.takePump(from: store)
        shortcut?.set(on: store.value(MacSettings.readAloudShortcut))
        assistants.set(on: store.value(MacSettings.assistantsAsk))
        assistants.checkPerson()
    }

    /// Where AI apps reach this run: the App Group's socket, only for the installed app. A debug dev run listens in the
    /// folder it is told (`SUKRARA_ASK`), so it never answers for the Sukrara beside it.
    private static func assistantSocket(_ plan: LaunchPlan) -> URL? {
        if plan.services.assistants { return AssistantLink.socket() }
        #if DEBUG
            if plan.data.isIsolated, let folder = ProcessInfo.processInfo.environment["SUKRARA_ASK"] {
                return URL(filePath: folder).appending(path: "ask")
            }
        #endif
        return nil
    }

    /// The wearer's mirrored settings arrived, changed or went away (stopped following).
    private func wearerChanged(_ settings: WearerSettings?) {
        guard settings != wearer else { return }
        wearer = settings
        services.wearerSettings(settings)
        settingsChanged()
    }

    private func refreshNotificationPermission() {
        guard let center = services.center else { return }
        Task {
            let permission = await center.refresh()
            model.notificationPermission = permission
            windows?.settings.timeSensitive = center.timeSensitive
            windows?.settings.notifications = permission
            windows?.settings.macSoundOff = MacSound.isOff
            // what came back up leaves the hidden warning, so turning it down again later warns again
            let kept = QuietWarning.kept(down: permission.down, hidden: model.quietHidden)
            if kept != model.quietHidden {
                model.quietHidden = kept
                storeQuietHidden(kept)
            }
        }
    }

    /// The hidden quiet-alerts warning (schema `alerts.quietHidden`), stored and shown in Settings › Alerts.
    private func storeQuietHidden(_ parts: Set<String>) {
        store.set(QuietWarning.encode(parts), for: MacSettings.quietHidden)
        windows?.settings.quietHidden = parts
    }
}
