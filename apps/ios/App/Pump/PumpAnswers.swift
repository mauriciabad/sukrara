// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// What is answered on the notifications about the pump, and on *Still high after your bolus* (SPEC §9).
enum PumpAnswers {
    static func connect(_ logic: LiveLogic, _ model: AppModel) {
        let alerts = PhoneAlerts.shared
        let notices = OutsideTheApp.shared.pumpNotices
        let answer: (PumpAnswer) async -> Void = { [weak logic] said in
            guard let pump = logic?.parts.pump else { return }
            await notices.take(said) { await pump.answer($0) }
        }
        alerts.logSetChange = { Task { await answer(.changed) } }
        alerts.turnHighCheckOff = { [weak logic] in Task { await logic?.parts.pump.turnHighCheckOff() } }
        alerts.answerPump = answer
        alerts.openPump = { [weak model] in model?.opens(pump: $0) }
    }
}
