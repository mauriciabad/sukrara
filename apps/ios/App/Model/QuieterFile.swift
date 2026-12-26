// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore

/// All that gets quieter with the settings of a file, or with those from before it: said before they are taken. A page
/// of Settings asks about one touch (`Quieter`); a file changes everything at once and unseen, so this has every alert
/// too, its level, how often it repeats, the automatic mutes and the sensor's reminders, now and once what is off or
/// waits comes into force: nothing of that may be found out by an alert that didn't come.
struct QuieterFile: Equatable {
    /// What was compared are the followed person's rules, in part: those this iPhone goes by then.
    var isByTheirs = false
    /// A very low, no readings, or every alert at once: said in words, above the rest.
    var asked: AlertsDraft.Asked?
    var ways: [QuieterWay] = []
    var later: [Later] = []

    /// What nobody would hear of when it comes to hold.
    struct Later: Equatable {
        enum When: Equatable {
            /// All alerts are off with these settings, and are turned on again.
            case alertsOn
            /// What is off with these settings is turned on: Night Alerts, one alert. On a follower's iPhone the followed person
            /// turns on most of them, and nothing is touched here.
            case turnedOn
            /// *Settings From* is this iPhone: a follower alerts by the followed person's levels until then.
            case ownSettings
        }

        var when: When
        var ways: [QuieterWay]
    }

    var isEmpty: Bool { asked == nil && ways.isEmpty && later.isEmpty }
}

extension QuieterFile {
    /// `inForce`: the rules that run here with settings as this iPhone's own; a follower's are the followed person's in
    /// part.
    init(
        from old: OwnSettings, to new: OwnSettings, alarmsAllowed: Bool, inForce: (AlertSettings) -> AlertSettings
    ) {
        let (before, after) = (inForce(old.alerts), inForce(new.alerts))
        let asked = Quieter.from(before, to: after, alarmsAllowed: alarmsAllowed)
            .map { AlertsDraft.Asked(by: nil, what: $0, before: before, rules: after) }
        // all of them off: of the alerts there is no more to say now
        var said = asked?.what.allOff == true ? [] : QuieterWay.all(before, to: after)
        self.init(
            isByTheirs: after.source == .wearer, asked: asked,
            // the sensor's reminders come with the alerts off too
            ways: said.compactMap { $0.without(asked?.what) } + QuieterWay.all(old.sensorEnd, to: new.sensorEnd)
                + QuieterWay.all(old.alerts.night, to: new.alerts.night))
        var waiting: [(when: Later.When, old: AlertSettings, new: AlertSettings)] = [
            (after.on ? .turnedOn : .alertsOn, before, after)
        ]
        if isByTheirs { waiting.append((.ownSettings, old.alerts, new.alerts)) }
        for one in waiting {
            let ways = QuieterWay.later(one.old, to: one.new).filter { way in !said.contains { $0.covers(way) } }
            guard !ways.isEmpty else { continue }
            said += ways
            later.append(Later(when: one.when, ways: ways))
        }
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
nonisolated struct QuieterWay: Hashable, Sendable {
    enum What: Hashable, Sendable {
        case alert(AlertKind, Quieter.When)
        case mute(AutomaticMute)
        /// Of the sensor's end: some are gone, or come less often.
        case fewerReminders
        /// They wait for the end of a longer night, whether or not it has alerts of its own.
        case remindersWait
        /// Of a very low that nobody answers: one's own followers hear later or not at all, or this iPhone doesn't of the followed
        /// person's.
        case noAnswer(toFollowers: Bool)
        /// Lows, or highs, near their level come later.
        case waits(AlertSide)
        /// More of a move back into range is taken for none.
        case bounces
        /// What *Mute* and *Repeat Less* do lasts longer: the one that was pressed before the file too, so the next low or high
        /// may come without a word.
        case pressed(Pressed)
        case sensorEnded
        /// *High That Won't Come Down*: whether the infusion set still works is asked no more.
        case highCheck
        /// Alarms of a followed person's pump.
        case pumpAlarms(Set<PumpAlertKind>)
    }

    /// How long the buttons of an alert hold.
    enum Pressed: Hashable, Sendable {
        case mute, repeatLess
        /// How far back in range, and for how long, glucose must be before both end by themselves.
        case backBy, backFor
    }

    enum Part: Hashable, Sendable {
        /// Another alert came at the same glucose: a milder one, which this one takes the place of.
        case instead(AlertKind)
        case reach(Reach)
        case level(Double)
        /// Minutes between; 0 = once.
        case repeats(Int)
        /// nil = it is off.
        case mute(minutes: Double?)
        /// Minutes without an answer; nil = nobody is told.
        case told(after: Int?)
        /// Minutes; 0 = none.
        case wait(Int)
        case margin(Int)
        case isOn(Bool)
    }

    var what: What
    var now: [Part] = []
    var then: [Part] = []

    /// Without what the words of `asked` say already; nil = nothing is left.
    func without(_ asked: Quieter?) -> QuieterWay? {
        if what == .waits(.low), asked?.lowWaits != nil { return nil }
        guard case .alert(let kind, _) = what, !isInstead else { return self }
        let said = Set((asked?.losses ?? []).filter { $0.kind == kind }.map { Part.reach($0.to) })
        guard let i = then.firstIndex(where: said.contains) else { return self }
        var rest = self
        rest.now.remove(at: i)
        rest.then.remove(at: i)
        return rest.then.isEmpty ? nil : rest
    }

    private var isInstead: Bool {
        if case .instead? = now.first { true } else { false }
    }

    /// Whoever read this knows `other` too.
    func covers(_ other: QuieterWay) -> Bool {
        guard now == other.now, then == other.then else { return false }
        if case .alert(let kind, .always) = what, case .alert(kind, _) = other.what { return true }
        return what == other.what
    }

    /// What keeps a person safe first.
    private static let order: [AlertKind] = [
        .veryLow, .low, .noData, .extremelyHigh, .veryHigh, .high, .fallingFast, .risingFast,
    ]

    /// From the rules `old` to `new`; nothing when the alerts were off.
    static func all(_ old: AlertSettings, to new: AlertSettings) -> [QuieterWay] {
        guard old.on else { return [] }
        let day = Day(old.night, new.night)
        let alerts = order.flatMap { ways($0, old, new, day) }
        return alerts + AutomaticMute.allCases.compactMap { way($0, old, new) }
            + ways(old.escalation, to: new.escalation) + rest(old, to: new)
    }

    /// What no alert has of its own.
    private static func rest(_ old: AlertSettings, to new: AlertSettings) -> [QuieterWay] {
        var ways: [QuieterWay] = []
        func wait(_ what: What, _ at: KeyPath<PersistenceSettings, Int>) {
            let (before, after) = (old.persistence[keyPath: at], new.persistence[keyPath: at])
            if after > before { ways.append(.init(what: what, now: [.wait(before)], then: [.wait(after)])) }
        }
        wait(.waits(.low), \.lowMin)
        wait(.waits(.high), \.highMin)
        if new.persistence.marginMgdl > old.persistence.marginMgdl {
            ways.append(
                .init(
                    what: .bounces, now: [.margin(old.persistence.marginMgdl)],
                    then: [.margin(new.persistence.marginMgdl)]))
        }
        func pressed(_ what: Pressed, _ at: KeyPath<NotificationActionSettings, Int>, _ part: (Int) -> Part) {
            let (before, after) = (old.notificationActions[keyPath: at], new.notificationActions[keyPath: at])
            if after > before { ways.append(.init(what: .pressed(what), now: [part(before)], then: [part(after)])) }
        }
        pressed(.mute, \.muteMin) { .wait($0) }
        pressed(.repeatLess, \.relaxMin) { .wait($0) }
        pressed(.backBy, \.backMgdl) { .margin($0) }
        pressed(.backFor, \.backMin) { .wait($0) }
        if old.sensorEnded, !new.sensorEnded {
            ways.append(.init(what: .sensorEnded, now: [.isOn(true)], then: [.isOn(false)]))
        }
        if old.highCheck, !new.highCheck {
            ways.append(.init(what: .highCheck, now: [.isOn(true)], then: [.isOn(false)]))
        }
        let gone = old.pump.subtracting(new.pump)
        if !gone.isEmpty { ways.append(.init(what: .pumpAlarms(gone), now: [.isOn(true)], then: [.isOn(false)])) }
        return ways
    }

    private static func ways(_ old: EscalationSettings, to new: EscalationSettings) -> [QuieterWay] {
        var ways: [QuieterWay] = []
        if old.on, !new.on || new.min > old.min {
            ways.append(
                QuieterWay(
                    what: .noAnswer(toFollowers: true), now: [.told(after: old.min)],
                    then: [.told(after: new.on ? new.min : nil)]))
        }
        if old.follow, !new.follow {
            ways.append(
                QuieterWay(what: .noAnswer(toFollowers: false), now: [.told(after: 0)], then: [.told(after: nil)]))
        }
        return ways
    }

    private static func way(_ mute: AutomaticMute, _ old: AlertSettings, _ new: AlertSettings) -> QuieterWay? {
        let (before, after) = (old[keyPath: mute.rule], new[keyPath: mute.rule])
        guard after.on else { return nil }
        var way = QuieterWay(
            what: .mute(mute), now: [.mute(minutes: before.on ? before.min : nil)], then: [.mute(minutes: after.min)])
        // a very high that falls is back in range at the level of *High*, also with that alert off
        let range = [false, true].map { (old.inForce(atNight: $0)[.high], new.inForce(atNight: $0)[.high]) }
            .first { !$1.on && $1.threshold > $0.threshold }
        if mute == .fallingHigh, before.on, let (from, to) = range {
            way.now.append(.level(from.threshold))
            way.then.append(.level(to.threshold))
        } else if before.on, after.min <= before.min {
            return nil
        }
        return way
    }

    /// From `old` to `new` once what is off in `new` is turned on, one after the other, for what is off may hide another:
    /// all alerts, Night Alerts, each alert. Compared is what each would have been without the file.
    static func later(_ old: AlertSettings, to new: AlertSettings) -> [QuieterWay] {
        var (old, new) = (old, new)
        var ways: [QuieterWay] = []
        func compare() { ways += all(old, to: new).filter { way in !ways.contains { $0.covers(way) } } }
        if !new.on { (old.on, new.on) = (true, true) }
        compare()
        if !new.night.applies {
            old.turnOnNight()
            new.turnOnNight()
            compare()
        }
        for kind in order {
            if !new[kind].on { (old[kind].on, new[kind].on) = (true, true) }
            if !new.night[kind].on { (old.night[kind].on, new.night[kind].on) = (true, true) }
        }
        compare()
        return ways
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

    /// Whose night it is at each minute: a day has four such times at most.
    private struct Day {
        struct Time: Hashable { var oldNight: Bool, newNight: Bool }

        let times: [Time]
        /// Of the night the hours are said by.
        let night: NightSettings

        init(_ old: NightSettings, _ new: NightSettings) {
            times = (0..<Quieter.day).map { Time(oldNight: old.covers($0), newNight: new.covers($0)) }
            night = new.applies ? new : old
        }
    }

    private static func ways(_ kind: AlertKind, _ old: AlertSettings, _ new: AlertSettings, _ day: Day) -> [QuieterWay]
    {
        // as they are set: whether iOS lets alarms ring now may change
        func comes(_ kind: AlertKind, _ rules: AlertSettings) -> Coming {
            Coming(reach: rules.reach(kind, atNight: false, alarmsAllowed: true), rule: rules[kind])
        }
        /// `find` is told the rules of a time before and after.
        func spread(_ find: (_ old: AlertSettings, _ new: AlertSettings) -> Change?) -> [QuieterWay] {
            var changes: [Change: [Bool]] = [:]
            for time in Set(day.times) {
                guard let change = find(old.inForce(atNight: time.oldNight), new.inForce(atNight: time.newNight))
                else { continue }
                let isIn = day.times.map { $0 == time }
                changes[change] = changes[change].map { zip($0, isIn).map { $0 || $1 } } ?? isIn
            }
            return changes.flatMap { change, isIn in
                Quieter.spans(isIn).map { (from: $0.from, when: Quieter.when($0, day.night), change) }
            }
            .sorted { ($0.when.isNight ? 1 : 0, $0.from) < ($1.when.isNight ? 1 : 0, $1.from) }
            .map { QuieterWay(what: .alert(kind, $0.when), now: $0.2.now, then: $0.2.then) }
        }
        let milder = AlertKind.levelsByPriority.filter { $0.side == kind.side && $0.severity < kind.severity }
        return spread { change(kind, from: comes(kind, $0), to: comes(kind, $1)) }
            + milder.flatMap { other in
                spread {
                    takesOver(kind, from: other, $0, $1)
                        ? change(kind, from: comes(other, $0), of: other, to: comes(kind, $1)) : nil
                }
            }
    }

    /// nil = nothing of it gets quieter. `other`: `old` is how that one came, which `kind` takes the place of.
    private static func change(
        _ kind: AlertKind, from old: Coming, of other: AlertKind? = nil, to new: Coming
    ) -> Change? {
        guard old.reach != .off else { return nil }
        // off: where it was is all there is to say
        guard new.reach != .off else { return Change(now: [.level(old.rule.threshold)], then: [.reach(.off)]) }
        var change = Change(now: other.map { [.instead($0)] } ?? [], then: [])
        if new.reach < old.reach {
            change.now.append(.reach(old.reach))
            change.then.append(.reach(new.reach))
        }
        // a low alerts later the lower its level is, everything else the higher
        let (before, after) = (old.rule.threshold, new.rule.threshold)
        if other == nil, kind.side == .low && kind.group == .level ? after < before : after > before {
            change.now.append(.level(before))
            change.then.append(.level(after))
        }
        if isRarer(new.rule.repeatMin, than: old.rule.repeatMin) {
            change.now.append(.repeats(old.rule.repeatMin))
            change.then.append(.repeats(new.rule.repeatMin))
        }
        return change.then.isEmpty ? nil : change
    }

    /// The strongest alert that is on speaks alone (`AlertEngine.level`), however softly: there is a glucose at which `other`
    /// came, and now `kind` does.
    private static func takesOver(
        _ kind: AlertKind, from other: AlertKind, _ old: AlertSettings, _ new: AlertSettings
    ) -> Bool {
        func speaks(_ rules: AlertSettings, _ mgdl: Double) -> AlertKind? {
            AlertEngine.level(of: GlucoseSample(at: .distantPast, mgdl: mgdl), rules, at: .distantPast)
        }
        let levels = AlertKind.levelsByPriority.flatMap { [old[$0].threshold, new[$0].threshold] }
        // LO, HI, and each level with what is just beside it
        return ([39, 501] + levels.flatMap { [$0 - 1, $0, $0 + 1] })
            .contains { speaks(old, $0) == other && speaks(new, $0) == kind }
    }

    /// 0 = it comes once.
    private static func isRarer(_ new: Int, than old: Int) -> Bool { old > 0 && (new == 0 || new > old) }
}

nonisolated extension AlertSettings {
    /// These with the rules of the day, or of the night where it has its own, as the only ones (`at(_:in:)` for a moment).
    fileprivate func inForce(atNight: Bool) -> AlertSettings {
        var rules = self
        if atNight, night.applies { for kind in AlertKind.allCases { rules[kind] = night[kind] } }
        return rules
    }

    /// Night Alerts as they would begin. When they never apply nobody knows the hours they will get: the standard's.
    fileprivate mutating func turnOnNight() {
        night = nightOrDay
        night.on = true
        if night.isNever { (night.from, night.to) = (NightSettings.defaultFrom, NightSettings.defaultTo) }
    }
}

nonisolated extension Quieter.When {
    fileprivate var isNight: Bool { self == .night }
}
