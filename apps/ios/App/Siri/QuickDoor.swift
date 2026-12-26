// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraIntents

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
                await AskedGlucose(logic: logic, model: model).freshen()
                return model.spokenGlucose
            }
        }
        AssistantDoor.answer = { [weak logic, weak model] question in
            guard let logic, let model else { return .closed() }
            let release = ThisApp.time.take("question")
            defer { release() }
            return await AskedGlucose(logic: logic, model: model).answer(question)
        }
    }
}
