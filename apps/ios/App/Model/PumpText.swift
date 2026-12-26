// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraAlerts
import SukraraCore
import SukraraGraph

/// The words of the pump's pages and notifications, from their own table (App/Texts/Pump.xcstrings).
nonisolated enum PumpText {
    /// What **+** calls the set's side: *Set*, or a pod or a patch by the pump's model.
    @MainActor static func set(_ care: PumpCare?) -> String {
        switch PumpSets.word(model: care?.model, look: care?.worn?.look) {
        case .set: t("Set")
        case .pod: t("Pod")
        case .patch: t("Patch")
        }
    }

    /// Over the question of ✕, about what is typed on the side that doesn't show (`QuickForm.unseen`).
    static func unsaved(_ entries: [Treatment]) -> String {
        if entries.isEmpty { return t("Not saved yet: treatment") }
        if entries.contains(where: { $0.k == .site }) { return t("Not saved yet: set change") }
        return t("Not saved yet: \(QuickWords.list(entries))")
    }

    static let table = "Pump"

    static func t(_ key: String.LocalizationValue) -> String { String(localized: key, table: table) }

    /// A pump's alarm as its notification calls it.
    @MainActor static func alarm(_ kind: PumpAlertKind) -> String { AlertText.preferred().pumpHeadline(kind) }

    /// How many of a followed pump's alarms ring here: "3 of 7", or *Off*.
    static func alarms(_ rules: AlertSettings) -> String {
        guard rules.on, !rules.pump.isEmpty else { return String(localized: "Off") }
        return t("\(rules.pump.count) of \(PumpAlertKind.allCases.count)")
    }

    static func time(_ t: Int64) -> String {
        SukraraCore.Clock.time(Date(timeIntervalSince1970: TimeInterval(t)), locale: L10n.regionLocale)
    }

    /// "Set change due today", "Pod change 2 days late".
    static func reminder(left: Int, isPod: Bool) -> String {
        switch left {
        case 0: isPod ? t("Pod change due today") : t("Set change due today")
        case 1: isPod ? t("Pod change due tomorrow") : t("Set change due tomorrow")
        case 2...: isPod ? t("Pod change due in \(left) days") : t("Set change due in \(left) days")
        case -1: isPod ? t("Pod change 1 day late") : t("Set change 1 day late")
        default: isPod ? t("Pod change \(-left) days late") : t("Set change \(-left) days late")
        }
    }

    /// "Extended, in since Mon 20:14".
    static func wornSince(_ start: Int64, name: String?, isPod: Bool) -> String {
        let at = Date(timeIntervalSince1970: TimeInterval(start))
        let day = at.formatted(Date.FormatStyle(locale: L10n.regionLocale).weekday(.abbreviated))
        return t("\(name ?? (isPod ? t("Pod") : t("Infusion set"))), in since \(day) \(time(start))")
    }

    /// "Your pump’s clock is 6 h behind".
    static func clock(apartS: Int64) -> String {
        let apart = Durations.text(Int(abs(apartS) / 60))
        return apartS > 0
            ? t("Your pump’s clock is \(apart) behind") : t("Your pump’s clock is \(apart) ahead")
    }

    /// "Mon 21 Dec".
    static func day(_ day: Date) -> String {
        day.formatted(
            Date.FormatStyle(locale: L10n.regionLocale).weekday(.abbreviated).day().month(.abbreviated))
    }

    /// "today, 20:14", else its day.
    static func when(_ t: Int64, now: Date) -> String {
        let at = Date(timeIntervalSince1970: TimeInterval(t))
        if Calendar.current.isDate(at, inSameDayAs: now) { return self.t("today, \(time(t))") }
        return "\(day(at)), \(time(t))"
    }
}
