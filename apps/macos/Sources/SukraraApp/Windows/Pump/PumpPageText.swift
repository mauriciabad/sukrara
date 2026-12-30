// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// The words of the Pump page.
enum PumpPageText {
    /// "Day 2 of 3", "Due today", "1 day late".
    static func setState(left: Int, life: Int) -> String {
        if left > 0 { return L10n.t("Day \(life - left) of \(life)") }
        if left == 0 { return L10n.t("Due today") }
        return -left == 1 ? L10n.t("1 day late") : L10n.t("\(-left) days late")
    }

    /// "Changed Mon 20:14", "Changed today 20:14".
    static func changed(_ t: Int64, now: Date) -> String {
        let d = Date(timeIntervalSince1970: TimeInterval(t))
        let cal = Calendar.current
        if cal.isDate(d, inSameDayAs: now) { return L10n.t("Changed today \(Clock.time(d))") }
        if let y = cal.date(byAdding: .day, value: -1, to: now), cal.isDate(d, inSameDayAs: y) {
            return L10n.t("Changed yesterday \(Clock.time(d))")
        }
        return L10n.t(
            "Changed \(d.formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated))) \(Clock.time(d))")
    }

    /// The source's name, one per source and the same as Android's Pump page ("CareLink", "Nightscout", "Medtrum
    /// EasyView"…); an unknown source its id.
    static func source(_ id: String) -> String {
        switch id {
        case "minimed", "carelink": "CareLink"
        case "medtrum": "Medtrum EasyView"
        case "sukrara": "Sukrara"
        case "tidepool": "Tidepool"
        case "tandem-source": "Tandem Source"
        case "synthetic": L10n.t("the test pump")
        default: id == "nightscout" || id.hasPrefix("nightscout:") ? "Nightscout" : id
        }
    }

    /// What the pump's active insulin counts.
    static func counts(_ c: IobCounts) -> String {
        switch c {
        case .bolus: L10n.t("boluses only")
        case .net: L10n.t("net of basal")
        case .delivered: L10n.t("all insulin")
        }
    }

    /// "From MiniMed · boluses only · 2 min ago".
    static func line(_ state: PumpState, now: Date) -> String? {
        guard let src = state.source else { return nil }
        var parts = [L10n.t("From \(source(src.id))")]
        if let c = state.status?.iob?.counts { parts.append(counts(c)) }
        if let t = state.status?.t {
            let m = max(0, Int(now.timeIntervalSince1970) - Int(t)) / 60
            parts.append(m < 1 ? L10n.t("just now") : L10n.t("\(Durations.compact(m, .current)) ago"))
        }
        return parts.joined(separator: " · ")
    }
}
