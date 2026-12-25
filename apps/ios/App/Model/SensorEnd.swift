// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// Settings › Sensor › Sensor End (schema `sensor.reminders`, with Android's defaults and the names it stores them by).
nonisolated struct SensorEndSettings: Codable, Equatable, Sendable {
    /// So many `days` before the day it ends (0 = that day) at `minute` of the day, or `hours` before the end itself.
    struct Reminder: Codable, Hashable, Sendable {
        var days = 0
        var minute = 0
        var hours: Int?

        /// How long before the end, roughly, in minutes: the list's order.
        var lead: Int { hours.map { $0 * 60 } ?? days * 1440 + 1440 - minute }

        static let nine = 9 * 60
    }

    static let most = 6
    static let defaults = [3, 1, 0].map { Reminder(days: $0, minute: Reminder.nine) }

    /// Earliest first.
    private(set) var reminders = Self.defaults
    /// One more the evening before an end in the night.
    var evening = true
    /// *Sensor ended* comes again every so many hours, out of the night; 0 = it doesn't.
    var endedRepeatHours = Int(SettingsSpec.endedRepeatHours.default)

    /// Two at the same time are one.
    mutating func set(_ new: [Reminder]) {
        reminders = Array(Set(new).sorted { ($0.lead, $0.days) > ($1.lead, $1.days) }.prefix(Self.most))
    }
}
