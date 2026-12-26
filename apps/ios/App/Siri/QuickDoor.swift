// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// Where Siri, Shortcuts, the controls and an alert's text field reach the real app: set once at its start, on the screen or not.
enum QuickDoor {
    private(set) static var quick: QuickLog?
    private static let voice = GlucoseVoice()

    static func connect(_ logic: LiveLogic, _ model: AppModel) {
        let quick = QuickLog(
            app: QuickLog.App(logic, model),
            system: IPhoneRings(), clock: PhoneClock(), paths: SourcePlaces.atLaunch.paths,
            hold: { ThisApp.time.take("quick log") })
        self.quick = quick
        PhoneAlerts.shared.quick = quick
        ControlDoor.addTreatment = { [weak model] in
            // a press on the control is somebody there, as a tap on an alert
            PhoneAlerts.shared.opened?()
            model?.answersAlert = .rapidInsulin
        }
        ControlDoor.readAloud = { [weak logic, weak model] in
            guard let logic, let model else { return }
            try await voice.toggle {
                await logic.settled()
                // an account or a site is asked first, and a sensor that is due is waited for, a moment
                if model.readings.last.map({ Date.now.timeIntervalSince1970 - $0.t > 75 }) ?? true {
                    await logic.wake(atMost: 4)
                }
                return model.spokenGlucose
            }
        }
    }
}
