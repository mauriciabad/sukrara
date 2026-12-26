// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore

/// One alert of a settings file as its sheet lists it: its level, and beside it whatever else isn't as now, so that an alert that
/// lost its alarm never looks like one that stays the same.
struct FiledAlert: Equatable, Identifiable {
    var name: String
    var then: String
    /// Only what differs; nil = it stays the same.
    var now: String?
    var id: String { name }

    /// Every alert by day, or all day; then those that change at night in a way of their own. In the file's unit, what is
    /// now too.
    static func all(_ old: AlertSettings, to new: AlertSettings, _ unit: GlucoseUnit) -> [FiledAlert] {
        func line(_ kind: AlertKind, _ name: String, atNight: Bool) -> FiledAlert {
            let (now, then) = (Coming(kind, old, atNight: atNight), Coming(kind, new, atNight: atNight))
            return FiledAlert(name: name, then: then.text(beside: now, unit), now: now.differing(from: then, unit))
        }
        let kinds = AlertKind.asListed
        let byDay = kinds.map { line($0, Words.alert($0), atNight: false) }
        guard old.on, new.on, old.night.applies || new.night.applies else { return byDay }
        return byDay
            + zip(kinds, byDay).compactMap { kind, day in
                let night = line(kind, Words.alertAtNight(kind), atNight: true)
                return night.now == nil || (night.then, night.now) == (day.then, day.now) ? nil : night
            }
    }

    private struct Coming {
        let kind: AlertKind
        let reach: Reach
        let rule: AlertRule

        init(_ kind: AlertKind, _ rules: AlertSettings, atNight: Bool) {
            self.kind = kind
            // as it is set: whether iOS lets alarms ring now may change
            reach = rules.reach(kind, atNight: atNight, alarmsAllowed: true)
            rule = atNight && rules.night.applies ? rules.night[kind] : rules[kind]
        }

        private func level(_ unit: GlucoseUnit) -> String { Words.level(kind, rule.threshold, unit) }

        /// "55 mg/dL or less · Notification".
        func text(beside other: Coming, _ unit: GlucoseUnit) -> String {
            guard reach != .off else { return Words.reach(.off) }
            return ([level(unit)] + more(than: other)).joined(separator: " · ")
        }

        /// "Alarm": without what is the same in `other`.
        func differing(from other: Coming, _ unit: GlucoseUnit) -> String? {
            guard (reach == .off) == (other.reach == .off) else {
                return reach == .off ? Words.reach(.off) : level(unit)
            }
            guard reach != .off else { return nil }
            let isMoved = level(unit) != other.level(unit)
            let parts = (isMoved ? [level(unit)] : []) + more(than: other, isFirst: !isMoved)
            return parts.isEmpty ? nil : parts.joined(separator: " · ")
        }

        /// How often and how it comes, where `other` does otherwise. One that is off has nothing to compare.
        private func more(than other: Coming, isFirst: Bool = false) -> [String] {
            guard other.reach != .off else { return [] }
            return
                (rule.repeatMin == other.rule.repeatMin ? [] : [Words.repeats(short: rule.repeatMin, isFirst: isFirst)])
                + (reach == other.reach ? [] : [Words.reach(reach)])
        }
    }
}
