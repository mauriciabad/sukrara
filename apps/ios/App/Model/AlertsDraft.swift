// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Observation
import SukraraAlerts

/// Changes the alerts' settings: shows what was picked at once, and goes back when it couldn't be kept. With `isKept` off
/// (the first start) nothing is saved until the page asks for it.
///
/// What makes a very low or no readings quieter is asked first (`Quieter`): it shows as picked meanwhile, and nothing is kept
/// before *yes*.
@Observable
final class AlertsDraft {
    private var draft: AlertSettings?
    private let model: AppModel
    private let isKept: Bool
    var problem: Problem?
    /// The change that waits for the person's answer.
    private(set) var asked: Asked?
    /// Where a wheel is that isn't closed yet, and whose it is.
    private var turned: (rules: AlertSettings, by: AlertControl)?

    struct Asked: Equatable {
        /// What was touched, and has the question; nil = the page has it.
        let by: AlertControl?
        let what: Quieter
        /// As they were when it was asked, and as they would be.
        let before: AlertSettings
        let rules: AlertSettings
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
        get { turned?.rules ?? asked?.rules ?? held }
        set { change(to: newValue, by: nil) }
    }

    /// Every change comes through here: what it makes quieter is asked, whatever was touched. `control`: it must have the
    /// question too (`asksFirst(_:at:)`); nil = the page has it.
    func change(to new: AlertSettings, by control: AlertControl?) {
        let new = asked.map { now(new, since: $0.before) } ?? new
        let quieter = Quieter.from(
            model.inForce(held), to: model.inForce(new), alarmsAllowed: model.phone.alarms != .denied)
        asked = quieter.map { Asked(by: control ?? asked?.by, what: $0, before: held, rules: new) }
        if asked == nil { keep(new) }
    }

    /// `new`, which was made of `before`, on what holds now: the followed person's night may have changed since, or this
    /// iPhone's own along with it, and one that `new` leaves as it was isn't chosen by it.
    private func now(_ new: AlertSettings, since before: AlertSettings) -> AlertSettings {
        guard new.night == before.night else { return new }
        var rules = new
        rules.night = held.night
        return rules
    }

    /// A wheel is turned to `new`: it shows, and is a change only once the wheel is closed (`closeWheel`). What it passed on
    /// the way was never chosen, and isn't what *Cancel* goes back to.
    func turn(to new: AlertSettings, by control: AlertControl) { turned = (new, control) }

    func closeWheel() {
        guard let last = turned else { return }
        turned = nil
        change(to: last.rules, by: last.by)
    }

    /// What the first start's page keeps: whether a low rings like an alarm, and the other alarm switches. Nothing else is as the page
    /// took it when it opened: the followed person's night came or changed since, also by an answer given here before.
    func answered(low rings: Bool) -> AlertSettings {
        var rules = model.alerts.rules
        for kind in Quieter.kinds { rules[kind].alarm = held[kind].alarm }
        rules[.low].alarm = rings
        rules[.high].alarm = held[.high].alarm
        return rules
    }

    /// *Cancel*: everything is as it was.
    func cancel() { asked = nil }

    /// The person wants it quieter. `question`: the one they answered, which iOS may have closed already.
    func goOn(_ question: Asked) {
        asked = nil
        keep(now(question.rules, since: question.before))
    }

    /// What holds: kept, or on its way.
    private var held: AlertSettings { draft ?? model.alerts.rules }

    private func keep(_ new: AlertSettings) {
        guard isKept else { return draft = new }
        // as it will be: a night that goes by the day here changes with it, and isn't taken for one that was set by the change
        // that comes right after
        let shown = model.inForce(new)
        draft = shown
        Task {
            problem = await model.set(alerts: new)
            // a newer pick waits for its own answer
            if draft == shown { draft = nil }
        }
    }
}
