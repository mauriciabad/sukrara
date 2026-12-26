// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore

/// All that gets quieter with the settings of a file, or with those from before it: said before they are taken. A page
/// of Settings asks about one touch (`Quieter`); a file changes everything at once and unseen, so this has every alert
/// too, its level, how often it repeats, the automatic mutes and the sensor's reminders.
struct QuieterFile: Equatable {
    /// A very low, no readings, or every alert at once: said in words, above the rest.
    var asked: AlertsDraft.Asked?
    var ways: [QuieterWay] = []
    /// What waits: a follower alerts by the followed person's levels, and by these once *Settings From* is this iPhone.
    var later: [QuieterWay] = []

    var isEmpty: Bool { asked == nil && ways.isEmpty && later.isEmpty }
}

extension AlertsDraft.Asked {
    /// What a file, and no touch, makes quieter: worded as if that one alert had been touched, so that its name is
    /// said.
    init(of what: Quieter, before: AlertSettings, rules: AlertSettings) {
        var by: AlertControl?
        let isAtNight = what.losses.allSatisfy { $0.when == .night }
        if what.allOff {
            by = .alerts
        } else if Set(what.losses.map(\.to)).count == 1, let first = what.losses.first {
            switch (first.to, Set(what.losses.map(\.kind)).count) {
            case (.silent, _): by = .sound
            case (.off, 1): by = .alert(first.kind, atNight: isAtNight)
            case (.notification, 1): by = .alarm(first.kind, atNight: isAtNight)
            default: break
            }
        }
        self.init(by: by, what: what, before: before, rules: rules)
    }
}

extension AlertSettings {
    /// What of them a follower's phone alerts by when it goes by the followed person's settings: no sound, for one.
    var asFollowed: AlertSettings {
        let sent = WearerSettings(json: #"{"alerts":\#(String(decoding: encoded(), as: UTF8.self))}"#, wearer: nil)
        var theirs = AlertSettings().inUse(from: .wearer, wearer: sent)
        // with all of them off nothing goes out that could ring there
        theirs.on = on
        return theirs
    }
}

/// One thing that gets quieter: only the parts of it that do.
nonisolated struct QuieterWay: Equatable, Sendable {
    enum What: Hashable, Sendable {
        case alert(AlertKind, Quieter.When)
        case mute(AutomaticMute)
        /// Of the sensor's end: some are gone, or come less often.
        case fewerReminders
        /// They wait for the end of a longer night, whether or not it has alerts of its own.
        case remindersWait
    }

    enum Part: Hashable, Sendable {
        case reach(Reach)
        case level(Double)
        /// Minutes between; 0 = once.
        case repeats(Int)
        /// nil = it is off.
        case mute(minutes: Double?)
    }

    var what: What
    var now: [Part] = []
    var then: [Part] = []

    /// Without what the words of `asked` say already; nil = nothing is left.
    func without(_ asked: Quieter?) -> QuieterWay? {
        guard case .alert(let kind, _) = what else { return self }
        let said = Set((asked?.losses ?? []).filter { $0.kind == kind }.map { Part.reach($0.to) })
        guard let i = then.firstIndex(where: said.contains) else { return self }
        var rest = self
        rest.now.remove(at: i)
        rest.then.remove(at: i)
        return rest.then.isEmpty ? nil : rest
    }

    /// What keeps a person safe first.
    private static let order: [AlertKind] = [
        .veryLow, .low, .noData, .extremelyHigh, .veryHigh, .high, .fallingFast, .risingFast,
    ]

    /// From the rules `old` to `new`; nothing when the alerts were off.
    static func all(_ old: AlertSettings, to new: AlertSettings) -> [QuieterWay] {
        guard old.on else { return [] }
        let alerts = order.flatMap { ways($0, old, new) }
        let mutes = AutomaticMute.allCases.compactMap { mute -> QuieterWay? in
            let (before, after) = (old[keyPath: mute.rule], new[keyPath: mute.rule])
            guard after.on, !before.on || after.min > before.min else { return nil }
            return QuieterWay(
                what: .mute(mute), now: [.mute(minutes: before.on ? before.min : nil)],
                then: [.mute(minutes: after.min)])
        }
        return alerts + mutes
    }

    static func all(_ old: SensorEndSettings, to new: SensorEndSettings) -> [QuieterWay] {
        let isLess =
            !Set(old.reminders).isSubset(of: new.reminders) || old.evening && !new.evening
            || isRarer(new.endedRepeatHours, than: old.endedRepeatHours)
        return isLess ? [QuieterWay(what: .fewerReminders)] : []
    }

    /// The hours of the night, which the sensor's reminders keep to also with Night Alerts off.
    static func all(_ old: NightSettings, to new: NightSettings) -> [QuieterWay] {
        func hours(_ night: NightSettings) -> NightSettings {
            var night = night
            night.on = true
            return night
        }
        let (old, new) = (hours(old), hours(new))
        let isLonger = (0..<Quieter.day).contains { new.covers($0) && !old.covers($0) }
        return isLonger ? [QuieterWay(what: .remindersWait)] : []
    }

    /// How one alert comes at one time of the day.
    private struct Coming {
        var reach: Reach
        var rule: AlertRule
    }

    private struct Change: Hashable { var now: [Part], then: [Part] }

    private static func ways(_ kind: AlertKind, _ old: AlertSettings, _ new: AlertSettings) -> [QuieterWay] {
        // as they are set: whether iOS lets alarms ring now may change
        func comes(_ rules: AlertSettings, atNight: Bool) -> Coming {
            let rule = atNight && rules.night.applies ? rules.night[kind] : rules[kind]
            return Coming(reach: rules.reach(kind, atNight: atNight, alarmsAllowed: true), rule: rule)
        }
        /// Whose night it is at a minute: a day has four such times at most.
        struct Time: Hashable { var oldNight: Bool, newNight: Bool }
        let times = (0..<Quieter.day).map { Time(oldNight: old.night.covers($0), newNight: new.night.covers($0)) }
        let night = new.night.applies ? new.night : old.night
        var changes: [Change: [Bool]] = [:]
        for time in Set(times) {
            guard
                let change = change(
                    kind, from: comes(old, atNight: time.oldNight), to: comes(new, atNight: time.newNight))
            else { continue }
            let isIn = times.map { $0 == time }
            changes[change] = changes[change].map { zip($0, isIn).map { $0 || $1 } } ?? isIn
        }
        return changes.flatMap { change, isIn in
            Quieter.spans(isIn).map { (from: $0.from, when: Quieter.when($0, night), change) }
        }
        .sorted { ($0.when.isNight ? 1 : 0, $0.from) < ($1.when.isNight ? 1 : 0, $1.from) }
        .map { QuieterWay(what: .alert(kind, $0.when), now: $0.2.now, then: $0.2.then) }
    }

    /// nil = nothing of it gets quieter.
    private static func change(_ kind: AlertKind, from old: Coming, to new: Coming) -> Change? {
        guard old.reach != .off else { return nil }
        // off: where it was is all there is to say
        guard new.reach != .off else { return Change(now: [.level(old.rule.threshold)], then: [.reach(.off)]) }
        var change = Change(now: [], then: [])
        if new.reach < old.reach {
            change.now.append(.reach(old.reach))
            change.then.append(.reach(new.reach))
        }
        // a low alerts later the lower its level is, everything else the higher
        let (before, after) = (old.rule.threshold, new.rule.threshold)
        if kind.side == .low && kind.group == .level ? after < before : after > before {
            change.now.append(.level(before))
            change.then.append(.level(after))
        }
        if isRarer(new.rule.repeatMin, than: old.rule.repeatMin) {
            change.now.append(.repeats(old.rule.repeatMin))
            change.then.append(.repeats(new.rule.repeatMin))
        }
        return change.then.isEmpty ? nil : change
    }

    /// 0 = it comes once.
    private static func isRarer(_ new: Int, than old: Int) -> Bool { old > 0 && (new == 0 || new > old) }
}

nonisolated extension Quieter.When {
    fileprivate var isNight: Bool { self == .night }
}
