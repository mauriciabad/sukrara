// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts

/// What a change of the alerts' settings makes quieter of the two that keep a person safe, a very low and no readings: asked
/// before it holds (the owner, 2026-12-25). Whatever changed it: what would ring at each minute of a day is compared before
/// and after. So is a low that would wait longer, and one that the pump would ring for, alone or louder than Sukrara. Levels,
/// repeats and the other alerts are no part of it.
nonisolated struct Quieter: Equatable, Sendable {
    /// One alert that comes more quietly then.
    struct Loss: Hashable, Sendable {
        var kind: AlertKind
        var when: When
        /// How it comes then.
        var to: Reach
    }

    enum When: Hashable, Sendable {
        case always, day, night
        /// Minutes after midnight: only a part of the day or of the night, for the night's hours were changed.
        case hours(from: Int, to: Int)
    }

    /// The switch of all alerts.
    var allOff = false
    var losses: [Loss]
    /// How a low that rang here comes with the pump in *Alert sources*: without Sukrara as `.silent`, and so do highs and fast
    /// changes; beside Sukrara one that rang like an alarm as `.notification` (SPEC §2). nil = as before.
    var lowsByPump: Reach?
    /// A low alerts later than before: only after this many minutes in a row. nil = no later.
    var lowWaits: Int?

    static let kinds: [AlertKind] = [.veryLow, .noData]

    /// nil = nothing gets quieter, so nothing is asked. `alarmsAllowed`: iOS lets Sukrara ring alarms.
    static func from(_ old: AlertSettings, to new: AlertSettings, alarmsAllowed: Bool) -> Quieter? {
        let losses = kinds.flatMap { losses($0, old, new, alarmsAllowed) }
        let allOff = old.on && !new.on
        let lowWaits = lowWaits(old, new)
        let lowsByPump = lowsByPump(old, new, alarmsAllowed)
        guard !losses.isEmpty || allOff || lowsByPump != nil || lowWaits != nil else { return nil }
        return Quieter(allOff: allOff, losses: losses, lowsByPump: lowsByPump, lowWaits: lowWaits)
    }

    /// Only what the answer about the pump takes: what else changed with it is told by itself.
    private static func lowsByPump(_ old: AlertSettings, _ new: AlertSettings, _ alarmsAllowed: Bool) -> Reach? {
        let comes = [false, true].map { atNight in
            { (preset: RingPreset) in
                new.reach(.low, atNight: atNight, alarmsAllowed: alarmsAllowed, by: preset)
            }
        }
        return comes.filter { _ in new.preset == .quiet }.compactMap {
            $0(new.preset) < $0(old.preset) ? $0(new.preset) : nil
        }.min()
    }

    /// Only a low that comes at some time of the day, before and after, can come later.
    private static func lowWaits(_ old: AlertSettings, _ new: AlertSettings) -> Int? {
        let comes = { (rules: AlertSettings) in
            rules.on && (rules[.low].on || rules.night.applies && rules.night[.low].on)
        }
        let minutes = new.persistence.lowMin
        return minutes > old.persistence.lowMin && comes(old) && comes(new) ? minutes : nil
    }

    private static func losses(
        _ kind: AlertKind, _ old: AlertSettings, _ new: AlertSettings, _ alarmsAllowed: Bool
    ) -> [Loss] {
        func reaches(_ rules: AlertSettings) -> (Int) -> Reach {
            let (byDay, atNight) = (
                rules.reach(kind, atNight: false, alarmsAllowed: alarmsAllowed),
                rules.reach(kind, atNight: true, alarmsAllowed: alarmsAllowed)
            )
            return { rules.night.covers($0) ? atNight : byDay }
        }
        let (before, after) = (reaches(old), reaches(new))
        let quieter = (0..<day).map { after($0) < before($0) ? after($0) : nil }
        // the night whose rules begin, or that ends with this change
        let night = new.night.applies ? new.night : old.night
        return Set(quieter.compactMap(\.self)).sorted().flatMap { to in
            spans(quieter.map { $0 == to }).map { span in
                var when = when(span, night)
                // the night was as quiet already, or gets so too: "by day" would sound as if it still rang then
                if when == .day, after(night.from) <= to { when = .always }
                return Loss(kind: kind, when: when, to: to)
            }
        }
    }

    static let day = 1440

    static func when(_ span: (from: Int, to: Int), _ night: NightSettings) -> When {
        if span.from == span.to { return .always }
        if night.applies {
            if span == (night.from, night.to) { return .night }
            if span == (night.to, night.from) { return .day }
        }
        return .hours(from: span.from, to: span.to)
    }

    /// The stretches of a day where `isIn`, one over midnight in one piece; the whole day ends where it begins.
    static func spans(_ isIn: [Bool]) -> [(from: Int, to: Int)] {
        if isIn.allSatisfy(\.self) { return [(0, 0)] }
        return isIn.indices.filter { isIn[$0] && !isIn[($0 + day - 1) % day] }.map { from in
            var to = from
            while isIn[to] { to = (to + 1) % day }
            return (from, to)
        }
    }
}

/// What a person touches to change what rings: a question comes out of it.
nonisolated enum AlertControl: Hashable, Sendable {
    case alerts, source, night, nightStart, nightEnd, sound
    /// *Where should your alerts ring?*
    case rings
    case alert(AlertKind, atNight: Bool)
    case alarm(AlertKind, atNight: Bool)
}

nonisolated extension NightSettings {
    /// The night's own rules are in force at `minute` after midnight.
    func covers(_ minute: Int) -> Bool {
        guard applies else { return false }
        return from < to ? (from..<to).contains(minute) : minute >= from || minute < to
    }
}
