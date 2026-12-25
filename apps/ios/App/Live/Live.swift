// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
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
            // made-up glucose never leaves the app: no widget, no Live Activity, no alert
            logic = LiveLogic(desk: desk, files: files, notifier: SilentNotifier(), outside: nil)
            model = AppModel(logic: logic, phone: ThisPhone())
        } else {
            logic = Self.ringing(desk: desk, files: files, outside: OutsideTheApp.shared)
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
    private static func ringing(desk: any Desk, files: LiveFiles, outside: (any Outside)?) -> LiveLogic {
        weak var made: LiveLogic?
        let kept = files.loadAlertSettings()
        let notifier = PhoneAlerts.shared.start(
            paths: files.paths, clock: PhoneClock(), unit: { made?.look.unit ?? LookFacts().unit },
            settings: { made?.alerts.ringSettings ?? kept })
        let logic = LiveLogic(desk: desk, files: files, notifier: notifier, outside: outside)
        made = logic
        return logic
    }

    /// The alerts' answers reach the rules, and *Treatment* on one of them opens the form.
    private static func connect(_ logic: LiveLogic, _ model: AppModel) {
        logic.alerts.canLog = { [weak model] in model?.canLog ?? false }
        logic.alerts.openAddTreatment = { [weak model] side in model?.answersAlert = side.mainKind.treatment }
        PhoneAlerts.shared.forgetSensor = { [weak logic, weak model] in
            if await logic?.canForgetSensor() == true { model?.asksToForgetSensor = true }
        }
        PhoneAlerts.shared.answers(to: logic.alerts)
    }

    #if DEBUG
        /// The hub of `example`.
        private(set) static var exampleLogic: LiveLogic?

        /// `-example live`: made-up glucose through the real hub, in files of its own.
        static func example(every seconds: Double) -> AppModel {
            let home = URL.temporaryDirectory.appending(path: "example", directoryHint: .isDirectory)
            #if targetEnvironment(simulator)
                // `-rings 1`: to try the alerts themselves, never on a person's iPhone
                if UserDefaults.standard.bool(forKey: "rings") {
                    let logic = ringing(
                        desk: ExampleDesk(every: seconds), files: LiveFiles(paths: SukraraPaths(home: home)),
                        outside: OutsideTheApp.shared)
                    exampleLogic = logic
                    let model = AppModel(logic: logic, phone: ThisPhone())
                    connect(logic, model)
                    return model
                }
            #endif
            let logic = LiveLogic(
                desk: ExampleDesk(every: seconds), files: LiveFiles(paths: SukraraPaths(home: home)),
                notifier: SilentNotifier(), outside: nil)
            exampleLogic = logic
            return AppModel(logic: logic, phone: UnconnectedPhone())
        }
    #endif
}
