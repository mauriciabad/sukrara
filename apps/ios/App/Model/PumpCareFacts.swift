// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What a person set about the pump they wear (`live/pump-care.json`): their infusion sets, when to be reminded of the next change,
/// and whether to hear that the pump's clock is another than this iPhone's.
nonisolated struct KeptPumpCare: Codable, Equatable, Sendable {
    /// *My Infusion Sets*, in their order (schema `pump.sets`).
    var sets: [MySet] = []
    var reminders = SetReminders()
    var clockPrompt = true
    /// *Difference Allowed*, in minutes.
    var clockApartMin = Int(SettingsSpec.clockApart.default)

    /// As it may be used: what isn't a set is left out.
    var checked: KeptPumpCare {
        var kept = self
        kept.sets = SetConfig(json: SetConfig(sets).json).sets
        kept.reminders.set(reminders.reminders)
        return kept
    }
}

/// Settings › Infusion Set › Reminders (schema `pump.setReminders`, with Android's defaults and names).
nonisolated struct SetReminders: Codable, Equatable, Sendable {
    /// So many `days` before the day the change is due (0 = that day), at `minute` of the day.
    struct Reminder: Codable, Hashable, Sendable {
        var days = 0
        var minute = Self.evening

        static let evening = 20 * 60
    }

    static let most = 6

    var on = true
    /// Earliest first.
    private(set) var reminders = [Reminder()]
    /// Once it is late, every day until it is changed.
    var daily = true

    /// Two at the same time are one.
    mutating func set(_ new: [Reminder]) {
        reminders = Array(
            Set(new).sorted { ($1.days, $0.minute) < ($0.days, $1.minute) }.prefix(Self.most))
    }
}

/// The pump's own clock as its cloud last placed it: its distance from UTC, and when that was heard last (epoch s).
nonisolated struct PumpClock: Equatable, Sendable {
    var offsetS: Int64
    var t: Int64
}

/// Android's rules of when a set's reminders come and when the pump's clock is worth a word (`SetReminderPlan`, `SetCarePlan`,
/// `PumpClockPrompt`), compiled for Apple. All times are epoch seconds.
@MainActor protocol PumpCareRules {
    /// The reminders around `now` of a set that went in at `start` for `lifeDays` days, soonest first, passed ones too.
    /// `reminded` = when one was told last: that day has had its one.
    func slots(
        start: Int64, lifeDays: Int, _ reminders: SetReminders, dayStartMin: Int, zone: TimeZone,
        now: Int64,
        reminded: Int64
    ) -> [Int64]
    /// When *Snooze* at `now` brings it back: never in the night.
    func snoozed(at now: Int64, night: Night, zone: TimeZone) -> Int64
    func clock(
        _ pump: PumpClock?, _ asked: ClockAsked, phoneOffsetS: Int64, now: Int64, on: Bool,
        apartS: Int64
    )
        -> ClockAsked
}

/// THE night, minutes after midnight.
nonisolated struct Night: Equatable, Sendable {
    var from: Int
    var to: Int
}

/// The two clocks that differ: which pair was told, which one the person swiped away, and by how much they differ now.
nonisolated struct ClockAsked: Codable, Equatable, Sendable {
    var asked = ""
    var seen = ""
    /// How far the pump's clock is behind this iPhone's (s; below 0: ahead); 0 = they match, or nobody says.
    var apartS: Int64 = 0
}
