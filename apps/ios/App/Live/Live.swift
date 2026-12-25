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
                shares: places.madeUpRelay.flatMap { Self.sharing(files, places.secrets, over: $0) },
                hold: { ThisApp.time.take($0) })
            model = AppModel(logic: logic, phone: ThisPhone())
        } else {
            logic = Self.ringing(
                desk: desk, files: files, outside: OutsideTheApp.shared, shares: Self.sharing(files, places.secrets))
            model = AppModel(logic: logic, phone: ThisPhone())
            Self.connect(logic, model)
        }
        BackgroundLook.start { [logic] in
            await logic.wake()
            // asleep again in a moment, unless the person opened it meanwhile
            if UIApplication.shared.applicationState == .background { await logic.wentAway() }
        }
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
            hold: { ThisApp.time.take($0) })
        made = logic
        return logic
    }

    /// Who sends one's own glucose to followers: Android's engine, over the real relays, or only over `madeUp` when the glucose is
    /// made up. nil = this build has no Kotlin (docs/DEVELOPMENT.md): the row stays greyed.
    private static func sharing(
        _ files: LiveFiles, _ secrets: any SecretStoring, over madeUp: URL? = nil
    ) -> (engine: LiveShare.Engine, secrets: any SecretStoring)? {
        #if canImport(SukraraKotlin)
            #if targetEnvironment(simulator)
                // whatever gives glucose on a simulator is made up, also by the real app's own way: no real relay, ever
                guard let madeUp = madeUp ?? simulatedRelay else { return nil }
            #endif
            let line = Logger(subsystem: SukraraIDs.appBundleID, category: "sharing")
            return (
                { log, telling in
                    KotlinSharing(
                        log: log, secrets: secrets, handled: files.sharingHandled,
                        testRelays: madeUp.map { [$0.absoluteString] },
                        failed: { line.error("survived \($0, privacy: .public)") }, telling: telling)
                }, secrets
            )
        #else
            return nil
        #endif
    }

    #if targetEnvironment(simulator)
        /// `-relay 7447`, in a debug build: tools/relay on this computer.
        private static var simulatedRelay: URL? {
            #if DEBUG
                let port = UserDefaults.standard.string(forKey: "relay")  // settings-ok: said at the start, never kept
                return port.flatMap(Int.init).flatMap { URL(string: "ws://127.0.0.1:\($0)") }
            #else
                return nil
            #endif
        }
    #endif

    /// The alerts' answers reach the rules, and *Treatment* on one of them opens the form.
    private static func connect(_ logic: LiveLogic, _ model: AppModel) {
        logic.alerts.canLog = { [weak model] in model?.canLog ?? false }
        logic.alerts.openAddTreatment = { [weak model] side in model?.answersAlert = side.mainKind.treatment }
        PhoneAlerts.shared.answers(to: logic.alerts)
        model.tellsSharing = { SharingNotices.shared.look($0, isShown: $1) }
        PhoneAlerts.shared.openRequest = { [weak model] in model?.opensSharing = true }
    }

    #if DEBUG
        /// The hub of `example`.
        private(set) static var exampleLogic: LiveLogic?

        /// `-example live`: made-up glucose through the real hub, in files of its own.
        static func example(every seconds: Double) -> AppModel {
            let home = URL.temporaryDirectory.appending(path: "example", directoryHint: .isDirectory)
            let files = LiveFiles(paths: SukraraPaths(home: home))
            var shares: (engine: LiveShare.Engine, secrets: any SecretStoring)?
            #if targetEnvironment(simulator)
                shares = sharing(files, KeychainStore(service: "\(SukraraIDs.keychainService).example"))
                // `-rings 1`: to try the alerts themselves, never on a person's iPhone
                if UserDefaults.standard.bool(forKey: "rings") {
                    let logic = ringing(
                        desk: ExampleDesk(every: seconds), files: files, outside: OutsideTheApp.shared, shares: shares)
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
            model.tellsSharing = { SharingNotices.shared.look($0, isShown: $1) }
            return model
        }
    #endif
}
