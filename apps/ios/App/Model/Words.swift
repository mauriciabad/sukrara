// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore

/// The sentences that are put together: a treatment, a time, an alert's line. Texts of one piece stay in the views.
/// Titles, buttons and names of alerts are in Title Case in English, sentences aren't; Spanish never is.
nonisolated enum Words {
    // MARK: Treatments

    /// "6u rapid insulin", "55g carbs", a note's own words.
    static func treatment(_ entry: Treatment) -> String {
        switch entry.k {
        case .rapid: String(localized: "\(units(entry.a))u rapid insulin")
        case .long: String(localized: "\(units(entry.a))u long-acting insulin")
        case .carbs: carbs(entry.a)
        case .note: entry.n
        case .site: String(localized: "Set changed")
        }
    }

    static func carbs(_ grams: Double) -> String { String(localized: "\(AmountText.grams(grams))g carbs") }

    static func units(_ amount: Double) -> String { AmountText.of(amount, locale: AppLanguage.current.locale) }

    /// "6:52 PM · 8m", in its first minute "7:00 PM · now".
    static func timeAndAge(_ t: Int64, now: Date) -> String {
        "\(time(t)) · \(age(t, now: now))"
    }

    static func time(_ t: Int64) -> String { Clock.time(Date(timeIntervalSince1970: TimeInterval(t))) }

    /// "8m", "3h 50m", "now".
    static func age(_ t: Int64, now: Date) -> String {
        let minutes = Int(now.timeIntervalSince1970 - TimeInterval(t)) / 60
        return minutes < 1 ? String(localized: "now") : Durations.compact(minutes, .current)
    }

    /// VoiceOver's: "6 rapid insulin…, 6:52 PM, 8 minutes ago".
    static func spokenTimeAndAge(_ t: Int64, now: Date) -> String {
        let minutes = Int(now.timeIntervalSince1970 - TimeInterval(t)) / 60
        let ago =
            minutes < 1
            ? String(localized: "now") : String(localized: "\(Durations.spoken(minutes)) ago")
        return "\(time(t)), \(ago)"
    }

    /// "Today", "Yesterday", "Mon, 26 Oct".
    static func day(_ day: Date, now: Date, calendar: Calendar = .current) -> String {
        if calendar.isDate(day, inSameDayAs: now) { return String(localized: "Today") }
        if let before = calendar.date(byAdding: .day, value: -1, to: now), calendar.isDate(day, inSameDayAs: before) {
            return String(localized: "Yesterday")
        }
        return day.formatted(.dateTime.weekday(.wide).day().month(.abbreviated))
    }

    /// "Undo 2u rapid insulin, 20g carbs".
    static func undo(_ change: LogChange) -> String {
        let what = change.entries.map(treatment).joined(separator: ", ")
        return switch change.kind {
        case .added: String(localized: "Undo \(what)")
        case .edited: String(localized: "Undo the change to \(what)")
        case .deleted: String(localized: "Undo deleting \(what)")
        }
    }

    /// What Save would mute, under the form: "Mutes highs for 1 h, lows for 15 min". nil = nothing, or not this phone's
    /// to say. The minutes are the settings' that are left at `now` for entries at `at`.
    static func mutes(rapid: Bool, carbs: Bool, at: Int64, now: Int64, rules: AlertSettings, mirroring: Bool)
        -> String?
    {
        guard rules.on, !mirroring else { return nil }
        func left(_ logged: Bool, _ rule: QuietRule) -> String? {
            let minutes = Int((at + Int64(rule.min * 60) - now) / 60)
            return logged && rule.on && minutes > 0 ? Durations.text(minutes) : nil
        }
        return switch (left(rapid, rules.muteAfterInsulin), left(carbs, rules.muteAfterCarbs)) {
        case (let highs?, let lows?): String(localized: "Mutes highs for \(highs), lows for \(lows)")
        case (let highs?, nil): String(localized: "Mutes highs for \(highs)")
        case (nil, let lows?): String(localized: "Mutes lows for \(lows)")
        case (nil, nil): nil
        }
    }

    // MARK: Alerts

    static func alert(_ kind: AlertKind) -> String {
        switch kind {
        case .veryLow: String(localized: "Very Low")
        case .low: String(localized: "Low")
        case .high: String(localized: "High")
        case .veryHigh: String(localized: "Very High")
        case .extremelyHigh: String(localized: "Extremely High")
        case .fallingFast: String(localized: "Falling Fast")
        case .risingFast: String(localized: "Rising Fast")
        case .noData: String(localized: "No Readings")
        }
    }

    /// "Lows muted · 15 min left"; without an end of its own (glucose on its way back), "Lows muted while rising back
    /// into range".
    static func muted(_ side: AlertSide, until: Date?, now: Date) -> String {
        if side == .noData {
            let left = Durations.text(minutesLeft(until ?? now, now))
            return String(localized: "No readings muted · \(left) left")
        }
        guard let until else { return side == .low ? MuteCopy.sideRising(side) : MuteCopy.sideFalling(side) }
        return MuteCopy.sideMuted(side, leftMin: minutesLeft(until, now))
    }

    /// "Alerts muted · 1 h left", "Alerts muted until you turn it off".
    static func muted(_ mute: MuteAll, now: Date) -> String {
        switch mute {
        case .until(let end): MuteCopy.allTimed(leftMin: minutesLeft(end, now))
        case .untilTurnedOff: MuteCopy.allForever()
        }
    }

    private static func minutesLeft(_ end: Date, _ now: Date) -> Int {
        Durations.minutesLeft(end.timeIntervalSince(now))
    }

    /// "Repeats every 5 min".
    static func repeats(everyMin minutes: Int) -> String {
        minutes > 0
            ? String(localized: "Repeats every \(Durations.text(minutes))") : String(localized: "Doesn't repeat")
    }

    /// An alert's level as its row says it: "Below 70", "55 or less", "180 or more", "After 20 min".
    static func level(_ kind: AlertKind, _ threshold: Double, _ unit: GlucoseUnit) -> String {
        let text = localNumber(AlertLimits.threshold(kind).text(threshold, unit))
        return switch kind {
        case .low: String(localized: "Below \(text)")
        case .veryLow: String(localized: "\(text) or less")
        case .high, .veryHigh, .extremelyHigh: String(localized: "\(text) or more")
        case .fallingFast, .risingFast: String(localized: "\(text) \(unit.rateSymbol) or more")
        case .noData: String(localized: "After \(Durations.text(Int(threshold)))")
        }
    }

    /// A number written with a point, with the decimal separator of the person's language.
    static func localNumber(_ text: String) -> String {
        text.replacingOccurrences(of: ".", with: AppLanguage.current.locale.decimalSeparator ?? ".")
    }

    // MARK: Following

    /// "Last heard just now", "Last heard 12m ago".
    static func lastHeard(_ at: Date?, now: Date) -> String {
        guard let at else { return String(localized: "Not heard yet") }
        let minutes = Int(now.timeIntervalSince(at)) / 60
        return minutes < 1
            ? String(localized: "Last heard just now")
            : String(localized: "Last heard \(Durations.compact(minutes, .current)) ago")
    }

    /// The person followed: their name, or "the person you follow".
    static func person(_ name: String?) -> String { name ?? String(localized: "the person you follow") }

    // MARK: What didn't work

    static func title(_ problem: Problem) -> String {
        switch problem.doing {
        case .log: String(localized: "Not Saved")
        case .undo: String(localized: "Not Undone")
        case .mute: String(localized: "Not Muted")
        case .unmute: String(localized: "Still Muted")
        case .repeating, .settings, .choose: String(localized: "Not Changed")
        case .invite: String(localized: "This Invite Can't Be Used")
        case .follow: String(localized: "Not Following Yet")
        case .stopFollowing: String(localized: "Still Following")
        case .scan: String(localized: "The Sensor Wasn't Read")
        case .signIn: String(localized: "Not Signed In")
        }
    }

    static func text(_ problem: Problem) -> String {
        switch problem.why {
        case .noLogic: String(localized: "This version of Sukrara can't do it yet.")
        case .offline: String(localized: "No internet. Connect and try again.")
        case .notAllowed: String(localized: "They don't let this phone add treatments.")
        case .refused: String(localized: "The email or the password isn't right.")
        case .used: String(localized: "Another device used it. Ask for a new one.")
        case .expired: String(localized: "It's too old. Ask for a new one.")
        case .version: String(localized: "It comes from another version of Sukrara. Update both apps.")
        case .notAnInvite: String(localized: "It isn't an invite to follow someone in Sukrara.")
        case .notStored, .cancelled: String(localized: "Something went wrong. Try again.")
        }
    }
}
