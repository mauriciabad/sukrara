// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import Foundation
import SukraraAlerts
import SukraraCore
import UIKit
import WidgetKit

#if ASKS_YES
    import SukraraIntents
#endif

/// Where Siri, Shortcuts, the controls and an alert's text field reach the real app: set once at its start, on the screen or not.
enum QuickDoor {
    private(set) static var quick: QuickLog?
    private static let voice = GlucoseVoice()

    static func connect(_ logic: LiveLogic, _ model: AppModel) {
        let quick = QuickLog(
            app: QuickLog.App(logic, model),
            system: IPhoneRings.shared, clock: PhoneClock(), paths: SourcePlaces.atLaunch.paths,
            hold: { ThisApp.time.take("quick log") })
        self.quick = quick
        PhoneAlerts.shared.quick = quick
        // what was said yes to and had to wait when iOS ended Sukrara
        Task { await quick.finish() }
        ControlDoor.addTreatment = { [weak model] in
            // a press on the control is somebody there, as a tap on an alert
            PhoneAlerts.shared.opened?()
            model?.answersAlert = .rapidInsulin
        }
        ControlDoor.readAloud = { [weak logic, weak model] in
            guard let logic, let model else { return }
            try await voice.toggle { await AskedGlucose(logic: logic, model: model, sees: sees).aloud() }
        }
        #if ASKS_YES
            AssistantDoor.answer = { [weak logic, weak model] question in
                guard let logic, let model else { return .closed() }
                let release = ThisApp.time.take("question")
                defer { release() }
                return await AskedGlucose(logic: logic, model: model, sees: sees).answer(question)
            }
        #endif
    }

    /// Whoever holds the locked iPhone hears what its Lock Screen shows them anyway, and nothing more: a widget there names nobody.
    private static func sees() async -> AskedGlucose.InSight {
        guard !UIApplication.shared.isProtectedDataAvailable else { return .all }
        let isLive =
            await OutsideTheApp.allActivities()?.all.contains { [.active, .stale].contains($0.activityState) } ?? false
        guard !isLive else { return .all }
        let widgets = (try? await WidgetCenter.shared.currentConfigurations()) ?? []
        let isThere = widgets.contains {
            [.accessoryCircular, .accessoryRectangular, .accessoryInline].contains($0.family)
        }
        return isThere ? .nameless : .nothing
    }
}
