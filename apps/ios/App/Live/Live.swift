// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import OSLog
import SukraraCore
import UIKit

/// The real app's one hub and its model. Made when iOS starts the app, with or without a screen.
final class Live {
    static let shared = Live()

    let logic: LiveLogic
    let model: AppModel
    /// The glucose comes from the made-up servers of a debug build: the screens say *Example data*.
    let isMadeUp: Bool

    private init() {
        let places = SourcePlaces.atLaunch
        let files = LiveFiles(paths: places.paths)
        isMadeUp = places.isMadeUp
        // started before the iPhone was unlocked for the first time: nothing kept can be read, and nothing may be written
        // over it. iOS or the person starts the app again
        if files.isLocked { exit(0) }
        let desk = SourceDesk(places: places, sensor: Libre3Source())
        if places.isMadeUp {
            // made-up glucose never leaves the app: no widget, no Live Activity, no alert, and followers only over the made-up
            // relay of this computer
            logic = LiveLogic(
                desk: desk, files: files, notifier: SilentNotifier(), outside: nil,
                shares: Self.sharing(files, places.secrets, isMadeUp: true, relay: places.madeUpRelay),
                hold: { ThisApp.time.take($0) })
            model = AppModel(logic: logic, phone: ThisPhone())
        } else {
            logic = Self.ringing(
                desk: desk, files: files, outside: OutsideTheApp.shared,
                shares: Self.sharing(files, places.secrets, isMadeUp: false))
            model = AppModel(logic: logic, phone: ThisPhone())
            Self.connect(logic, model)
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
        desk: any Desk, files: LiveFiles, outside: (any Outside)?,
        shares: (engine: LiveShare.Engine, secrets: any SecretStoring)?
    ) -> LiveLogic {
        weak var made: LiveLogic?
        let kept = files.loadAlertSettings()
        let notifier = PhoneAlerts.shared.start(
            paths: files.paths, clock: PhoneClock(), unit: { made?.look.unit ?? LookFacts().unit },
            settings: { made?.alerts.ringSettings ?? kept })
        let logic = LiveLogic(
            desk: desk, files: files, notifier: notifier, outside: outside, shares: shares,
            hold: { ThisApp.time.take($0) }, pumpRules: pumpRules)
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
                        failed: { line.error("survived \($0, privacy: .public)") }, telling: telling)
                }, secrets
            )
        #else
            return nil
        #endif
    }

    /// When a set's reminders come; nil in a build without Kotlin: their rows stay greyed.
    private static var pumpRules: (any PumpCareRules)? {
        #if canImport(SukraraKotlin)
            KotlinPumpCareRules()
        #else
            nil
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
        logic.alerts.openAddTreatment = { [weak model] side in
            model?.answersAlert = side.mainKind.treatment
        }
        PhoneAlerts.shared.forgetSensor = { [weak logic, weak model] in
            guard let model, await logic?.canForgetSensor() == true else { return }
            if model.asksToForgetSensor {
                // another sheet kept the question from coming up the last time: only a change asks again
                model.asksToForgetSensor = false
                try? await Task.sleep(for: .milliseconds(100))
            }
            model.asksToForgetSensor = true
        }
        PhoneAlerts.shared.opened = { [weak logic] in logic?.opened() }
        model.tellsOpened = { [weak logic] in logic?.opened() }
        connectPump(logic, model)
        PhoneAlerts.shared.answers(to: logic.alerts)
        model.tellsSharing = { SharingNotices.shared.look($0, shown: $1) }
        PhoneAlerts.shared.openRequest = { [weak model] in model?.opensSharing = true }
        let closed = ClosedNotice(system: IPhoneRings())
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

    /// What is answered on the notifications about the pump, and on *Still high after your bolus* (SPEC §9).
    private static func connectPump(_ logic: LiveLogic, _ model: AppModel) {
        PhoneAlerts.shared.logSetChange = { [weak logic] in
            Task { _ = await logic?.answerPump(.changed) }
        }
        PhoneAlerts.shared.turnHighCheckOff = { [weak logic] in
            Task { await logic?.turnHighCheckOff() }
        }
        PhoneAlerts.shared.answerPump = { [weak logic] in _ = await logic?.answerPump($0) }
        PhoneAlerts.shared.openPump = { [weak model] in model?.opensPump = $0 }
    }

    #if DEBUG
        /// The hub of `example`.
        private(set) static var exampleLogic: LiveLogic?

        /// `-example live`: made-up glucose through the real hub, in files of its own.
        static func example(every seconds: Double) -> AppModel {
            let home = URL.temporaryDirectory.appending(path: "example", directoryHint: .isDirectory)
            let files = LiveFiles(paths: SukraraPaths(home: home))
            let shares = sharing(
                files, KeychainStore(service: "\(SukraraIDs.keychainService).example"), isMadeUp: true)
            #if targetEnvironment(simulator)
                // `-rings 1`: to try the alerts themselves, never on a person's iPhone
                if UserDefaults.standard.bool(forKey: "rings") {
                    let logic = ringing(
                        desk: ExampleDesk(every: seconds), files: files, outside: OutsideTheApp.shared,
                        shares: shares)
                    exampleLogic = logic
                    let model = AppModel(logic: logic, phone: ThisPhone())
                    connect(logic, model)
                    return model
                }
            #endif
            let logic = LiveLogic(
                desk: ExampleDesk(every: seconds), files: files, notifier: SilentNotifier(), outside: nil,
                shares: shares, hold: { ThisApp.time.take($0) })
            exampleLogic = logic
            let model = AppModel(logic: logic, phone: UnconnectedPhone())
            model.tellsSharing = { SharingNotices.shared.look($0, shown: $1) }
            return model
        }
    #endif
}
