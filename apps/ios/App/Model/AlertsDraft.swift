// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Observation
import SukraraAlerts

/// Changes the alerts' settings: shows what was picked at once, and goes back when it couldn't be kept. With `isKept` off
/// (the first start) nothing is saved until the page asks for it.
///
/// What could leave a very low unheard is asked first (`Quieter`): it shows as picked meanwhile, and nothing is kept before
/// *yes*.
@Observable
final class AlertsDraft {
    private var draft: AlertSettings?
    private let model: AppModel
    private let isKept: Bool
    var problem: Problem?
    /// The change that waits for the person's answer.
    private(set) var asked: Asked?

    struct Asked: Equatable {
        let what: Quieter
        fileprivate let rules: AlertSettings
    }

    init(_ model: AppModel, isKept: Bool = true) {
        self.model = model
        self.isKept = isKept
    }

    /// Not kept until the page asks for it, and beginning with other rules than those in force.
    init(_ model: AppModel, from rules: AlertSettings) {
        self.model = model
        isKept = false
        draft = rules
    }

    var rules: AlertSettings {
        get { asked?.rules ?? held }
        set {
            asked = held.quieter(newValue, alarmsAllowed: model.phone.alarms != .denied).map {
                Asked(what: $0, rules: newValue)
            }
            if asked == nil { keep(newValue) }
        }
    }

    /// *Cancel*: everything is as it was.
    func cancel() { asked = nil }

    /// The person wants it quieter. `question`: the one they answered, which iOS may have closed already.
    func goOn(_ question: Asked) {
        asked = nil
        keep(question.rules)
    }

    /// What holds: kept, or on its way.
    private var held: AlertSettings { draft ?? model.alerts.rules }

    private func keep(_ new: AlertSettings) {
        draft = new
        guard isKept else { return }
        Task {
            problem = await model.set(alerts: new)
            // a newer pick waits for its own answer
            if draft == new { draft = nil }
        }
    }
}
