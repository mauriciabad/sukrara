// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// The words of an infusion set (Android `SetText`).
enum SetWords {
    /// "5 days left", "change today", "2 days late".
    static func left(_ n: Int) -> String {
        switch n {
        case 1: L10n.t("1 day left")
        case 2...: L10n.t("\(n) days left")
        case 0: L10n.t("change today")
        case -1: L10n.t("1 day late")
        default: L10n.t("\(-n) days late")
        }
    }

    /// A line's first word with its capital.
    static func sentence(_ s: String) -> String { s.prefix(1).capitalized(with: L10n.locale) + s.dropFirst() }

    /// "Straight": how it sits on the body, in a list.
    static func kind(_ k: SetKind) -> String {
        switch k {
        case .straight: L10n.t("Straight")
        case .angled: L10n.t("Angled")
        case .steel: L10n.t("Steel needle")
        case .short: L10n.t("Short tube, for Mobi")
        case .shortPatch: L10n.t("Short tube")
        case .tubeless, .pod, .patch: L10n.t("No tube")
        }
    }

    /// The whole of it: "Straight, soft, with a tube".
    static func type(_ k: SetKind) -> String {
        switch k {
        case .straight: L10n.t("Straight, soft, with a tube")
        case .angled: L10n.t("Angled, soft, with a tube")
        case .steel: L10n.t("Steel needle, with a tube")
        case .short: L10n.t("Straight, soft, with a 12 cm tube")
        case .shortPatch: L10n.t("Straight, soft, with a short tube to its pump")
        case .tubeless: L10n.t("Angled, soft, without a tube")
        case .pod: L10n.t("Without a tube, thrown away whole")
        case .patch: L10n.t("Without a tube, part of it is used again")
        }
    }

    /// "MiniMed 780G, Flex, 770G": a maker's name once.
    static func pumps(_ models: [String]) -> String {
        var maker = ""
        return models.compactMap { SetCatalog.pumps[$0] }.map { name in
            let first = String(name.prefix { $0 != " " })
            if first == maker, name.count > first.count { return String(name.dropFirst(first.count + 1)) }
            maker = first
            return name
        }.joined(separator: ", ")
    }

    /// What VoiceOver calls a custom set's drawing.
    static func look(_ look: String) -> String {
        switch look {
        case "wings": L10n.t("Clip with two arms")
        case "grip": L10n.t("Clip with a wide grip")
        case "spin": L10n.t("Round, with a cap that turns")
        case "bell-clear": L10n.t("With a grey inserter")
        case "bell-blue": L10n.t("With a blue inserter")
        case "tower": L10n.t("With a purple inserter")
        case "angled": L10n.t("Angled, like an arrow")
        case "steel": L10n.t("Two round pads")
        case "pod": L10n.t("Pod")
        case "patch-small": L10n.t("Small patch")
        case "patch-tube": L10n.t("Patch with a short tube")
        default: L10n.t("Round, with a ring")
        }
    }
}
