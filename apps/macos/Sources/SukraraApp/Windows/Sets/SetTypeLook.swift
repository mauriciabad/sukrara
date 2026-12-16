// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import Foundation
import SukraraCore

/// An infusion set's name and drawing, and a *Set changed* entry's words. `mine` = *My infusion sets*: only her own list
/// knows a custom set's name and look, so it is always asked for (without it hers would be called *Infusion set*).
enum SetTypeLook {
    /// The name on the box, or a custom set's; an id this Mac doesn't know: *Infusion set*.
    static func name(_ id: String?, mine: [MySet]) -> String { known(id, mine) ?? L10n.t("Infusion set") }

    private static func known(_ id: String?, _ mine: [MySet]) -> String? {
        PumpSets.set(id)?.name ?? mine.first { $0.id == id }?.name
    }

    /// The set's drawing (`Resources/SetLooks`, drawn by tools/looks); nil for an unknown id.
    static func picture(_ id: String?, mine: [MySet]) -> NSImage? {
        picture(look: PumpSets.set(id)?.look ?? mine.first { $0.id == id }?.look)
    }

    static func picture(look: String?) -> NSImage? {
        guard let look,
            let url = Bundle.module.url(forResource: look, withExtension: "svg", subdirectory: "SetLooks")
        else { return nil }
        return NSImage(contentsOf: url)
    }

    /// "7 days", "1 day".
    static func days(_ n: Int) -> String { n == 1 ? L10n.t("1 day") : L10n.t("\(n) days") }

    /// "Extended, 7 days" (the set and the length the entry recorded); a set this Mac can't name: "4 days".
    static func typeAndLength(type: String?, days: Int?, mine: [MySet]) -> String? {
        switch (known(type, mine), days) {
        case (let name?, let d?): L10n.t("\(name), \(Self.days(d))")
        case (let name?, nil): name
        case (nil, let d?): Self.days(d)
        case (nil, nil): nil
        }
    }

    /// The Treatments window's line: "Set changed · Extended, 7 days".
    static func entry(_ t: Treatment, mine: [MySet]) -> String {
        typeAndLength(type: t.st, days: t.sd, mine: mine).map { L10n.t("Set changed · \($0)") }
            ?? L10n.t("Set changed")
    }
}
