// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import OSLog
import SukraraCore
import UIKit
import UserNotifications

/// The real app's one hub and its model. Made when iOS starts the app, with or without a screen.
final class Live {
    static let shared = Live()

    let logic: LiveLogic
    let model: AppModel
    /// The glucose comes from the made-up servers of a debug build: the screens say *Example data*.
    let isMadeUp: Bool

    private init() {
        var places = SourcePlaces.atLaunch
        let time = ThisApp.time
        places.careLink = AwakeCareLinkHTTP(inner: places.careLink) {
            time.take($0, anew: $1)
        } left: {
            await MainActor.run {
                let app = UIApplication.shared
                return app.applicationState == .background ? app.backgroundTimeRemaining : .infinity
            }
        }
        let files = LiveFiles(paths: places.paths)
        isMadeUp = places.isMadeUp
        // started before the iPhone was unlocked for the first time: nothing kept can be read, and nothing may be written
        // over it. iOS or the person starts the app again
        let locked = LockedStart(paths: files.paths, system: IPhoneRings.shared)
        if files.isLocked {
            locked.startedLocked()
            exit(0)
        }
        if let line = locked.unlocked() { Libre3Source.log.add(line) }
        let desk = SourceDesk(places: places, sensor: Libre3Source())
        if places.isMadeUp {
            // made-up glucose never leaves the app: no widget, no Live Activity, no alert, and followers only over the made-up
            // relay of this computer
            logic = LiveLogic(
                desk: desk, files: files, notifier: SilentNotifier(), outside: nil, secrets: places.secrets,
                isMadeUp: true,
                shares: Self.sharing(files, places.secrets, isMadeUp: true, relay: places.madeUpRelay),
                uploads: Self.libreView(files, places.secrets, isMadeUp: true),
                hold: { ThisApp.time.take($0) })
            model = AppModel(logic: logic, phone: ThisPhone())
        } else {
            logic = Self.ringing(
                desk: desk, files: files, outside: OutsideTheApp.shared, secrets: places.secrets,
                shares: Self.sharing(files, places.secrets, isMadeUp: false),
                uploads: Self.libreView(files, places.secrets, isMadeUp: false))
            model = AppModel(logic: logic, phone: ThisPhone())
            Self.connect(logic, model)
            CrashKeeper.shared.start()
            (logic.parts.running.system, logic.parts.running.beforeUnlock) = (IPhoneRings.shared, locked)
        }
        BackgroundLook.start(
            { [logic] isIdle in
                let came = await isIdle ? logic.wakeWhileIdle() : logic.wake()
                // asleep again in a moment, unless the person opened it meanwhile
                if UIApplication.shared.applicationState == .background { await logic.wentAway() }
                return came
            }, log: Libre3Source.log.add)
    }

    /// The hub whose alerts ring on this iPhone.
    private static func ringing(
        desk: any Desk, files: LiveFiles, outside: (any Outside)?, secrets: any SecretStoring,
        isMadeUp: Bool = false,
        shares: (engine: LiveShare.Engine, secrets: any SecretStoring)?, uploads: LiveLibreView.Engine?
    ) -> LiveLogic {
        weak var made: LiveLogic?
        // while nobody can say whether the answer to *Alert sources* holds, every alert rings as set
        let kept = files.loadAlertSettings().ringingAsSet
        let notifier = PhoneAlerts.shared.start(
            paths: files.paths, clock: PhoneClock(), unit: { made?.look.unit ?? LookFacts().unit },
            settings: { made?.alerts.ringSettings(at: $0) ?? kept })
        let logic = LiveLogic(
            desk: desk, files: files, notifier: notifier, outside: outside, secrets: secrets,
            isMadeUp: isMadeUp, shares: shares, cloud: isMadeUp ? NoCloud() : IdentityInCloud(), uploads: uploads,
            hold: { ThisApp.time.take($0) }, pumpRules: PumpHubPart.rules)
        made = logic
        return logic
    }

    /// Who sends one's own glucose to followers: Android's engine, over the relays that `SharingRelays` allows. nil = nobody: the row
    /// stays greyed, as in a build without Kotlin (docs/DEVELOPMENT.md).
    private static func sharing(
        _ files: LiveFiles, _ secrets: any SecretStoring, isMadeUp: Bool, relay: URL? = nil
    ) -> (engine: LiveShare.Engine, secrets: any SecretStoring)? {
        #if canImport(SukraraKotlin)
            let relays = SharingRelays.of(
                isMadeUp: isMadeUp, relay: relay, isSimulator: isSimulator, port: relayOfThisComputer)
            guard relays != .none else { return nil }
            let line = Logger(subsystem: SukraraIDs.appBundleID, category: "sharing")
            return (
                { log, telling in
                    KotlinSharing(
                        log: log, secrets: secrets, handled: files.sharingHandled, testRelays: relays.instead,
                        // what is made up goes to nobody beside this iPhone either
                        radio: relays == .real && ThisBluetooth.isThere ? NearbyPeripheral() : nil,
                        failed: { line.error("survived \($0, privacy: .public)") }, telling: telling)
                }, secrets
            )
        #else
            return nil
        #endif
    }

    /// Who sends the sensor's glucose to LibreView: Android's uploader, to the one that `LibreViewPlace` allows. nil = nobody, as in a
    /// build without Kotlin.
    private static func libreView(
        _ files: LiveFiles, _ secrets: any SecretStoring, isMadeUp: Bool
    ) -> LiveLibreView.Engine? {
        #if canImport(SukraraKotlin)
            let place = LibreViewPlace.of(
                isMadeUp: isMadeUp, isDebug: isDebug, isSimulator: isSimulator, isOpen: LibreViewPlace.isInThisBuild,
                url: ProcessInfo.processInfo.environment["LIBREVIEW_URL"])
            guard place != .none else { return nil }
            let line = Logger(subsystem: SukraraIDs.appBundleID, category: "libreview")
            let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
            return { histories, telling, lacks in
                KotlinLibreView(
                    place: place, version: version, folder: files.libreView, secrets: secrets, histories: histories,
                    log: { line.notice("\($0, privacy: .public)") }, telling: telling, lacks: lacks)
            }
        #else
            return nil
        #endif
    }

    private static var isDebug: Bool {
        #if DEBUG
            true
        #else
            false
        #endif
    }

    private static var isSimulator: Bool {
        #if targetEnvironment(simulator)
            true
        #else
            false
        #endif
    }

    /// `-relay 7447`, in a debug build on a simulator: tools/relay on this computer.
    private static var relayOfThisComputer: String? {
        #if DEBUG && targetEnvironment(simulator)
            UserDefaults.standard.string(forKey: "relay")  // settings-ok: said at the start, never kept
        #else
            nil
        #endif
    }

    /// The alerts' answers reach the rules, and *Treatment* on one of them opens the form.
    private static func connect(_ logic: LiveLogic, _ model: AppModel) {
        logic.alerts.canLog = { [weak model] in model?.canLog ?? false }
        logic.alerts.openAddTreatment = { [weak model] side in model?.answersAlert = side.mainKind.treatment }
        PhoneAlerts.shared.forgetSensor = { [weak logic, weak model] in
            guard let model, await logic?.canForgetSensor() == true else { return }
            if model.asksToForgetSensor {
                // another sheet kept the question from coming up the last time: only a change asks again
                model.asksToForgetSensor = false
                try? await Task.sleep(for: .milliseconds(100))
            }
            model.asksToForgetSensor = true
        }
        #if PENS_YES
            PenControlDoor.read = { [weak model] in model?.doors.pens.readIfPossible() }
        #endif
        #if WATCH
            let wrist = WristNotes(isThere: { WatchLine.hasSukrara }) { [weak logic, weak model] in
                guard let logic, let model else { return nil }
                return logic.wristAlert(model.glucose, inOneTap: model.logsInOneTap)
            }
            PhoneAlerts.shared.carries = wrist.info
        #endif
        PhoneAlerts.shared.opened = { [weak logic] in logic?.opened() }
        QuickDoor.connect(logic, model)
        PumpAnswers.connect(logic, model)
        model.tellsOpened = { [weak logic] in logic?.opened() }
        PhoneAlerts.shared.answers(to: logic.alerts)
        model.tellsSharing = { SharingNotices.shared.look($0, shown: $1) }
        WatchLink.shared.counts = { [weak logic] in await logic?.fileDesk?.counted(days: WatchMessage.periods) ?? [] }
        WatchLink.shared.offers = { [weak model] in model.map(WatchOffer.of) }
        WatchLink.shared.bells = { [weak model] in model.map { WatchBell($0) } }
        WatchLink.shared.connect(
            WatchDesk(
                app: WatchDesk.App(logic, model, heard: PhoneAlerts.shared.answeredOnWatch), clock: PhoneClock(),
                paths: SourcePlaces.atLaunch.paths,
                hold: { ThisApp.time.take("watch acts") }
            ) { id, content in
                guard let content else { return IPhoneRings.shared.removeDelivered([id]) }
                let request = UNNotificationRequest(identifier: id, content: content, trigger: nil)
                _ = await atMost(PhoneCenter.patience) { await IPhoneRings.shared.add(request) }
            })
        WatchLink.shared.watchOpensOn = { [weak logic] in await logic?.hear(watchOpensOn: $0) }
        PhoneAlerts.shared.openRequest = { [weak model] in model?.opensSharing = true }
        let closed = ClosedNotice(system: IPhoneRings.shared)
        logic.readsAgain = { closed.readsAgain() }
        // `queue` nil: at once, for iOS ends the app when this comes back
        NotificationCenter.default.addObserver(
            forName: UIApplication.willTerminateNotification, object: nil, queue: nil
        ) { [weak logic] _ in
            MainActor.assumeIsolated {
                Libre3Source.log.add("Sukrara is closed: iOS said goodbye")
                if logic?.isCountedOn == true { closed.closing() }
            }
        }
    }

    #if DEBUG
        /// The hub of `example`.
        private(set) static var exampleLogic: LiveLogic?

        /// `-example live`: made-up glucose through the real hub, in files of its own.
        static func example(every seconds: Double) -> AppModel {
            let home = URL.temporaryDirectory.appending(path: "example", directoryHint: .isDirectory)
            let files = LiveFiles(paths: SukraraPaths(home: home))
            let secrets = KeychainStore(service: "\(SukraraIDs.keychainService).example")
            let shares = sharing(files, secrets, isMadeUp: true)
            let uploads = libreView(files, secrets, isMadeUp: true)
            #if targetEnvironment(simulator)
                // `-rings 1`: to try the alerts themselves, never on a person's iPhone
                if UserDefaults.standard.bool(forKey: "rings") {
                    let logic = ringing(
                        desk: ExampleDesk(every: seconds, hold: { ThisApp.time.take($0) }), files: files,
                        outside: OutsideTheApp.shared, secrets: secrets, isMadeUp: true, shares: shares,
                        uploads: uploads)
                    exampleLogic = logic
                    let model = AppModel(logic: logic, phone: ThisPhone())
                    connect(logic, model)
                    return model
                }
            #endif
            let logic = LiveLogic(
                desk: ExampleDesk(every: seconds, hold: { ThisApp.time.take($0) }), files: files,
                notifier: SilentNotifier(), outside: nil, secrets: secrets, isMadeUp: true,
                shares: shares, uploads: uploads, hold: { ThisApp.time.take($0) })
            exampleLogic = logic
            let model = AppModel(logic: logic, phone: UnconnectedPhone())
            model.tellsSharing = { SharingNotices.shared.look($0, shown: $1) }
            return model
        }
    #endif
}
