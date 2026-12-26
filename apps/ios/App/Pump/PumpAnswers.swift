// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later

/// What is answered on the notifications about the pump, and on *Still high after your bolus* (SPEC §9).
enum PumpAnswers {
    static func connect(_ logic: LiveLogic, _ model: AppModel) {
        let alerts = PhoneAlerts.shared
        alerts.logSetChange = { [weak logic] in Task { _ = await logic?.parts.pump.answer(.changed) } }
        alerts.turnHighCheckOff = { [weak logic] in Task { await logic?.parts.pump.turnHighCheckOff() } }
        alerts.answerPump = { [weak logic] in _ = await logic?.parts.pump.answer($0) }
        alerts.openPump = { [weak model] in model?.opens(pump: $0) }
    }
}
