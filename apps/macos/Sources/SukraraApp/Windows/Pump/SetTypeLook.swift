// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The set types' names (contracts/pump/sets.json `types`) and a *Set changed* entry's words.
enum SetTypeLook {
    static func name(_ id: String?) -> String {
        switch id {
        case "set3": L10n.t("3-day set")
        case "set2": L10n.t("2-day set")
        case "extended": L10n.t("Extended")
        case "tubeless": L10n.t("Tubeless set")
        case "pod": L10n.t("Pod")
        case "patch": L10n.t("Patch")
        case "patch7": L10n.t("7-day patch")
        case "own": L10n.t("Your own")
        default: L10n.t("Set")
        }
    }

    /// "7 days", "1 day".
    static func days(_ n: Int) -> String { n == 1 ? L10n.t("1 day") : L10n.t("\(n) days") }

    /// "Extended, 7 days" (the type and the length the entry recorded); "Set changed" when it said neither.
    static func typeAndLength(type: String?, days: Int?) -> String? {
        switch (type, days) {
        case (let t?, let d?): L10n.t("\(name(t)), \(Self.days(d))")
        case (let t?, nil): name(t)
        case (nil, let d?): Self.days(d)
        case (nil, nil): nil
        }
    }

    /// The Treatments window's line: "Set changed · Extended, 7 days".
    static func entry(_ t: Treatment) -> String {
        typeAndLength(type: t.st, days: t.sd).map { L10n.t("Set changed · \($0)") } ?? L10n.t("Set changed")
    }
}
