// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts

/// The words of *Where should your alerts ring?*.
enum AlertSourcesText {
    /// What Sukrara does for `rings` (SPEC §2 "Alert sources").
    static func effect(_ rings: Set<AlertRinger>) -> String {
        if rings.isEmpty { return L10n.t("Until you choose, Sukrara rings every alert as you set it.") }
        switch RingPreset(rings) {
        case .asSet: return L10n.t("Sukrara rings every alert as you set it.")
        case .beside:
            return L10n.t(
                "Sukrara rings beside them as a notification, never like an alarm. Very low, extremely high and no data still ring as you set them. If your pump's data stops, Sukrara rings every alert as you set it."
            )
        case .quiet:
            return L10n.t(
                "Sukrara shows lows, highs and fast changes without a sound. Very low, extremely high and no data still ring as you set them. Your followers still get every alert. If your pump's data stops, Sukrara rings every alert as you set it."
            )
        }
    }
}
