// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import ServiceManagement
import SukraraAlerts
import SukraraCore
import SukraraShare
@preconcurrency import UserNotifications

/// The app's `ServiceStarting`: the only code that creates the notification center, copies alert sounds, runs the
/// alert engine, writes the widget's data, starts the updater, touches the login item or may open the camera.
/// `ServicesPlan.start(using:)` calls it, so an offline run (dev build, snapshot) creates none of them. Bluetooth runs
/// inside the follower runtime.
final class AppServices: ServiceStarting {
    let plan: LaunchPlan
    private(set) var center: SystemNotificationCenter?
    private(set) var alerts: AlertController?
    /// The updater (Sparkle) of the GitHub version: nil unless the plan allows `.updater` and this executable has
    /// one (the App Store executable passes none).
    private(set) var updates: Updates?
    private(set) var loginItem: LoginItem?
    private(set) var sounds: SoundLibrary?
    /// Brings Sukrara back after a crash; nil unless the plan allows `.restart`.
    private(set) var stops: StopKeeper?
    /// The follower runtime (relays, and Bluetooth when the plan allows it). Created here, started by `AppModel`.
    private(set) var follower: FollowerRuntime?
    /// Juggluco on the home network: created idle, switched on and off by `AppModel` from the person's setting.
    private(set) var lan: JugglucoLanSource?
    /// A Nightscout site: created idle, switched on and off by `AppModel` while it is the person's source.
    private(set) var nightscout: NightscoutSource?
    /// LibreLinkUp: created idle, switched on and off by `AppModel` while it is the person's source (its account in
    /// the Keychain).
    private(set) var libreLinkUp: LibreLinkUpSource?
    /// Dexcom Share: created idle, switched on and off by `AppModel` while it is the person's source (its account in the
    /// Keychain).
    private(set) var dexcomShare: DexcomShareSource?
    /// MiniMed's CareLink: created idle, switched on and off by `AppModel` while MiniMed is the person's source (its
    /// tokens in the Keychain).
    private(set) var careLink: CareLinkSource?
    /// Medtrum EasyView, a pump source: created idle, switched on by `AppModel`; it calls EasyView only while a follower
    /// account is signed in (its account in the Keychain).
    private(set) var easyView: EasyViewPumpSource?
    /// Hands the card to the widgets (App Group file + timeline reloads). Fed by `AppModel` on every change.
    private(set) var widget: WidgetFeed?
    /// Makes the Mac's camera for the QR scanner (`SystemCamera`; it opens the camera only while the scanner is on
    /// screen). nil unless the plan allows `.camera`: never in a dev, fixture or snapshot run.
    private(set) var makeCamera: (() -> any QRCamera)?
    private let makeWidget: () -> WidgetFeed
    let responder = NotificationResponder()
    /// Makes the updater (the `Sukrara` executable's Sparkle; nil in the App Store executable and in tests).
    private let makeUpdater: (() -> any UpdaterEngine)?
    /// Re-read what notifications may do (after the authorization prompt).
    var permissionChanged: (() -> Void)?
    /// A tap on a notification's body: open the panel.
    var openPanel: (() -> Void)?
    /// A follower's *No data* alarm's *Update* (docs/48): what the panel's *Update…* does.
    var updateSukrara: (() -> Void)?
    /// The unexplained-high checklist's *Set Changed* (SPEC §9): logs a new set now.
    var logSetChange: (() -> Void)?
    let defaults: UserDefaults
    /// What this build's provisioning profile grants (none without one): Time Sensitive alarms and the
    /// data-protection keychain.
    let entitlements: Entitlements
    /// The follower key, Juggluco's secret and Nightscout's token, in the keychain this build may use
    /// (`KeychainStore.secrets`).
    let secrets: any SecretStoring

    /// `widget`: creates the widget feed when the plan allows it (tests write to a scratch file). `updater`: makes the
    /// updater when the plan allows it.
    init(
        plan: LaunchPlan, entitlements: Entitlements = .current(),
        widget: @escaping () -> WidgetFeed = { WidgetFeed() },
        updater: (() -> any UpdaterEngine)? = nil
    ) {
        self.plan = plan
        makeUpdater = updater
        self.entitlements = entitlements
        var secrets = KeychainStore.secrets(service: plan.data.keychainService, entitlements: entitlements)
        #if DEBUG
            // a dev run with online sources on this Mac keeps its accounts in memory: never the login Keychain
            if DevOnline.allowed(plan, ProcessInfo.processInfo.environment) { secrets = DevSecrets() }
        #endif
        self.secrets = secrets
        makeWidget = widget
        defaults = plan.data.defaultsSuite.flatMap(UserDefaults.init(suiteName:)) ?? .standard
    }

    /// The wearer's mirrored settings while following (from the follower snapshots), nil otherwise.
    private var wearer: WearerSettings?

    /// The rules this Mac runs: its own alert settings with the mirrored values from "Settings from"
    /// (`AlertSettings.inUse`: the wearer's, the defaults, or this Mac's own in Custom).
    var alertSettings: AlertSettings {
        let own = defaults.data(forKey: SettingsSpec.Keys.alerts).map(AlertSettings.decode) ?? AlertSettings()
        return own.inUse(from: DefaultsSettingsStore(defaults: defaults).settingsFrom, wearer: wearer)
    }

    /// The alert settings changed (Settings window, a mirrored wearer setting): the rules and the copied sounds follow
    /// at once. Called on every defaults change and snapshot; does nothing when the alert settings are the same.
    func settingsChanged() {
        guard let alerts else { return }
        let s = alertSettings
        guard s != alerts.settings else { return }
        alerts.settings(s)
        sounds?.sync(s)
    }

    /// The unexplained-high checklist's *Turn Off* (SPEC §9): its switch off in this Mac's own alert settings (the rules
    /// follow through `settingsChanged`); Settings › Alerts turns it on again.
    func highCheckOff() {
        AlertSettingsStore(store: DefaultsSettingsStore(defaults: defaults)).update { $0.highCheck = false }
        settingsChanged()
    }

    func wearerSettings(_ settings: WearerSettings?) {
        guard settings != wearer else { return }
        wearer = settings
        settingsChanged()
    }

    /// The setup walk's "Allow…": asks (or re-reads) the notification permission. False when this run posts none.
    func requestNotifications() async -> Bool {
        guard center != nil else { return false }
        let granted =
            (try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]))
            ?? false
        permissionChanged?()
        return granted
    }

    func start(_ service: Service) {
        switch service {
        case .restart: stops = .installed(paths: plan.data.paths)
        case .notifications:
            let center = SystemNotificationCenter(entitled: entitlements.timeSensitive)
            self.center = center
            let un = UNUserNotificationCenter.current()
            un.delegate = responder
            un.setNotificationCategories(Notifier.categories(.preferred()))
            un.requestAuthorization(options: [.alert, .sound, .badge]) { [weak self] _, _ in
                Task { @MainActor in self?.permissionChanged?() }
            }
        case .alerts:
            let sounds = Bundle.main.resourceURL.map {
                SoundLibrary(source: $0.appending(path: "Sounds"), paths: plan.data.paths)
            }
            sounds?.sync(alertSettings)
            self.sounds = sounds
            let posting: any NotificationPosting = center ?? SilentCenter()
            let settings = alertSettings
            var controller: AlertController?
            let defaults = self.defaults
            let notifier = Notifier(
                center: posting, sounds: sounds, clock: SystemClock(),
                unit: { DefaultsSettingsStore(defaults: defaults).unit },
                throughFocus: { DefaultsSettingsStore(defaults: defaults).value(MacSettings.throughFocus) }
            ) {
                controller?.ringSettings ?? settings
            }
            notifier.eventLog = RotatingFileLog(directory: plan.data.paths.logs)
            // an alert macOS refused: the panel says so until one of its group is posted
            notifier.onFailedSteps = { controller?.failedSteps = $0 }
            controller = AlertController(
                settings: settings, clock: SystemClock(), store: AlertStateFile(paths: plan.data.paths),
                notifier: notifier, wake: TaskWake())
            alerts = controller
            responder.handle = { [weak self] actionID, side, typed, firing in
                // the unexplained-high checklist (SPEC §9): dismissed or clicked = away for the rest of the high
                if side == Notifier.highCheckSide {
                    switch actionID {
                    case AlertNotificationIDs.highCheckChangedAction: self?.logSetChange?()
                    case AlertNotificationIDs.highCheckOffAction: self?.highCheckOff()
                    case UNNotificationDefaultActionIdentifier:
                        self?.alerts?.highCheckSeen()
                        self?.openPanel?()
                    default: self?.alerts?.highCheckSeen()
                    }
                    return
                }
                // *Sensor ended* (SPEC §10): dismissed or clicked = seen; a click opens the panel
                if side == Notifier.sensorEndedSide {
                    self?.alerts?.sensorEndedSeen()
                    if actionID == UNNotificationDefaultActionIdentifier { self?.openPanel?() }
                    return
                }
                // a pump alarm (SPEC §8): dismissed or clicked = seen until its next ring; a click opens the panel
                if let pump = side.flatMap(PumpAlertKind.init(rawValue:)) {
                    if actionID == UNNotificationDismissActionIdentifier
                        || actionID == UNNotificationDefaultActionIdentifier
                    {
                        self?.alerts?.pumpSeen(pump)
                    }
                    if actionID == UNNotificationDefaultActionIdentifier { self?.openPanel?() }
                    return
                }
                // #195: an alert clicked or dismissed is seen: it stays away until its next ring
                if let firing, let side = side.flatMap(AlertSide.init(rawValue:)),
                    actionID == UNNotificationDefaultActionIdentifier
                        || actionID == UNNotificationDismissActionIdentifier
                {
                    self?.alerts?.dismissed(side, firing: firing)
                }
                if actionID == UNNotificationDismissActionIdentifier { return }
                if actionID == UNNotificationDefaultActionIdentifier {
                    self?.openPanel?()
                    return
                }
                if actionID == AlertNotificationIDs.updateAction {
                    self?.updateSukrara?()
                    return
                }
                guard let alerts = self?.alerts else { return }
                if let treated = Notifier.treatment(actionID: actionID, side: side) {
                    alerts.perform(.treatment(treated))
                    return
                }
                guard
                    let action = Notifier.action(
                        actionID: actionID, side: side, typed: typed, settings: alerts.settings)
                else { return }
                alerts.perform(action)
            }
        case .updater:
            guard let makeUpdater else { break }
            let updates = Updates(engine: makeUpdater())
            updates.start()
            self.updates = updates
        case .loginItem:
            loginItem = LoginItem(service: SMAppService.mainApp)
        case .relays:
            let crypto = NostrSDKCrypto()
            let nearby: FollowerRuntime.NearbyFactory? =
                plan.services.ble ? { @Sendable identity in NearbyCentral(identity: identity, crypto: crypto) } : nil
            follower = FollowerRuntime(
                secrets: secrets,
                stores: .files(plan.data.paths, clock: SystemClock()), crypto: crypto, clock: SystemClock(),
                me: Profile(name: Host.current().localizedName ?? "Mac", avatar: nil),
                makeRelays: { relays, key in RelayPool(relays: relays, authKey: key, crypto: crypto) },
                makeNearby: nearby)
        case .widgetFeed:
            widget = makeWidget()
        case .ble:
            break  // Bluetooth runs inside the follower runtime (`relays`)
        case .camera:
            makeCamera = { SystemCamera() }
        case .lan:
            lan = JugglucoLanSource.files(
                directory: plan.data.paths.appSupport.appending(path: "juggluco", directoryHint: .isDirectory),
                kept: plan.data.paths.kept)
        case .nightscout:
            nightscout = NightscoutSource.files(kept: plan.data.paths.kept)
        case .libreLinkUp:
            libreLinkUp = LibreLinkUpSource.files(
                directory: plan.data.paths.appSupport.appending(path: "librelinkup", directoryHint: .isDirectory),
                kept: plan.data.paths.kept, secrets: secrets)
        case .dexcomShare:
            dexcomShare = DexcomShareSource.files(
                directory: plan.data.paths.appSupport.appending(path: "dexcomshare", directoryHint: .isDirectory),
                kept: plan.data.paths.kept, secrets: secrets)
        case .careLink:
            careLink = CareLinkSource.files(
                directory: plan.data.paths.appSupport.appending(path: "carelink", directoryHint: .isDirectory),
                kept: plan.data.paths.kept, secrets: secrets)
        case .easyView:
            easyView = EasyViewPumpSource.files(
                directory: plan.data.paths.appSupport.appending(path: "easyview", directoryHint: .isDirectory),
                secrets: secrets)
        }
    }

    /// The QR scanner's camera in this run: the Mac's when the plan allows it; in a debug dev or fixture run the made-up
    /// feed (`SyntheticCamera`: never the real camera); none in a snapshot run or a release dev copy (the scanner says
    /// this run doesn't use the camera).
    var scannerCamera: (() -> any QRCamera)? {
        if let makeCamera { return makeCamera }
        #if DEBUG
            if case .snapshot = plan.mode { return nil }
            return { SyntheticCamera.feed() }
        #else
            return nil
        #endif
    }

    /// The app's model over what this run started: the follower runtime (the fixture follower in a fixture run), the
    /// alert engine, the updater, the login item and the widget feed.
    func model(clock: any TimeSource = SystemClock()) -> AppModel {
        var follower: (any FollowerService)? = follower
        var nightscout: (any NightscoutSourcing)? = nightscout
        var libreLinkUp: (any LibreLinkUpSourcing)? = libreLinkUp
        var dexcomShare: (any DexcomShareSourcing)? = dexcomShare
        var careLink: (any CareLinkSourcing)? = careLink
        #if DEBUG
            if plan.mode == .fixture { follower = FixtureFollower(kept: plan.data.paths.kept) }
            // a dev run asked to: the online sources against servers on this Mac (Appendix G finding 17)
            let env = ProcessInfo.processInfo.environment
            if DevOnline.allowed(plan, env) {
                let support = plan.data.paths.appSupport
                if nightscout == nil, DevOnline.nightscout(env) {
                    nightscout = NightscoutSource.files(kept: plan.data.paths.kept)
                }
                if libreLinkUp == nil, let base = DevOnline.libreLinkUp(env) {
                    libreLinkUp = LibreLinkUpSource.files(
                        directory: support.appending(path: "librelinkup", directoryHint: .isDirectory),
                        kept: plan.data.paths.kept, secrets: secrets, http: LoopbackLibreLinkUpHTTP(base: base))
                }
                if dexcomShare == nil, let base = DevOnline.dexcomShare(env) {
                    dexcomShare = DexcomShareSource.files(
                        directory: support.appending(path: "dexcomshare", directoryHint: .isDirectory),
                        kept: plan.data.paths.kept, secrets: secrets, http: LoopbackDexcomShareHTTP(base: base))
                }
                if careLink == nil, let base = DevOnline.careLink(env) {
                    careLink = CareLinkSource.files(
                        directory: support.appending(path: "carelink", directoryHint: .isDirectory),
                        kept: plan.data.paths.kept, secrets: secrets, http: LoopbackCareLinkHTTP(base: base))
                }
            }
        #endif
        // before anything opens a history: the sources and the pump stores read their files from here on
        let aside = OldHistories(paths: plan.data.paths).carryOverNow()
        if aside > 0 { alerts?.note(AlertLog.setAside(aside)) }
        let model = AppModel(
            plan: plan, clock: clock, alerts: alerts, updates: updates, loginItem: loginItem, follower: follower,
            widget: widget, lan: lan, nightscout: nightscout, libreLinkUp: libreLinkUp, dexcomShare: dexcomShare,
            careLink: careLink, easyView: easyView, kept: plan.data.paths.kept,
            pumpStore: PumpFileStore(
                directory: plan.data.paths.appSupport.appending(
                    path: PumpFileStore.folderName, directoryHint: .isDirectory)))
        #if DEBUG
            // a fixture run asked for the made-up pump: `SUKRARA_PUMP=<state,…>[@loop]` (contracts/pump/synthetic.json)
            if plan.mode == .fixture, let value = ProcessInfo.processInfo.environment["SUKRARA_PUMP"] {
                if let pump = SyntheticPump(env: value) {
                    model.attachPump(pump)
                } else {
                    NSLog("SUKRARA_PUMP=%@: unknown state or kind (contracts/pump/synthetic.json)", value)
                }
            }
        #endif
        return model
    }
}

/// Posts nothing: alerts allowed but notifications not (never in a real plan; keeps the engine's state right).
private struct SilentCenter: NotificationPosting {
    var timeSensitiveAllowed: Bool { false }
    func add(_ request: UNNotificationRequest, done: @escaping @MainActor ((any Error)?) -> Void) { done(nil) }
    func removeDelivered(ids: [String]) {}
}

/// The notification center's delegate. UserNotifications calls it off the main thread, so it is nonisolated, copies
/// out the Sendable action id, side and typed text, and hands them to the main actor.
final class NotificationResponder: NSObject, UNUserNotificationCenterDelegate {
    /// Set once at launch on the main actor, before the delegate is installed; read on the main actor only. The action,
    /// the side, the typed text and the alert's firing id (nil on the muted note).
    var handle: ((String, String?, String?, String?) -> Void)?

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        Notifier.presentation(notification.request.content)
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse
    ) async {
        let actionID = response.actionIdentifier
        // a pump alarm's kind (SPEC §8) rides in the side's place: its ids (`pump_…`) are no side's
        let info = response.notification.request.content.userInfo
        let side =
            (info[Notifier.sideKey] as? String) ?? (info[Notifier.pumpKey] as? String)
            ?? (info[Notifier.highCheckKey] as? String) ?? (info[Notifier.sensorEndedKey] as? String)
        let typed = (response as? UNTextInputNotificationResponse)?.userText
        let firing = response.notification.request.content.userInfo[Notifier.firingKey] as? String
        await MainActor.run { handle?(actionID, side, typed, firing) }
    }
}
