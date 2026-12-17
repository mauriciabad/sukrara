// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// *Where should your alerts ring?* (contracts/alerts/SPEC.md §2 "Alert sources", docs/50 "Alerts and prompts"): the
/// pump, its app and Sukrara as check boxes, any mix, each saved at once; none = not chosen (Sukrara as set). Beside a
/// source she unticked, how to quiet it (Sukrara can't; the Mac only says it); under it, what Sukrara does. Settings ›
/// Alerts and the setup window's pump step show the same.
struct AlertSourcesChoice: View {
    let rings: Set<AlertRinger>
    let set: (Set<AlertRinger>) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            row(
                .pump, L10n.t("Your pump"),
                note: L10n.t(
                    "It rings until you turn its alerts off in its own menu. Its urgent low alarm usually can't be turned off."
                ))
            row(
                .app, L10n.t("Your pump's app"),
                note: L10n.t("It rings on your phone until you turn its notifications down there."))
            row(.sukrara, L10n.t("Sukrara"), note: nil)
            Text(Self.effect(rings))
                .font(.callout)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 4)
        }
        .animation(.snappy, value: rings)
    }

    private func row(_ r: AlertRinger, _ title: String, note: String?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Toggle(
                title,
                isOn: Binding(
                    get: { rings.contains(r) },
                    set: { on in
                        NSHapticFeedbackManager.defaultPerformer.perform(.generic, performanceTime: .now)
                        set(on ? rings.union([r]) : rings.subtracting([r]))
                    })
            )
            .toggleStyle(.checkbox)
            if let note, !rings.isEmpty, !rings.contains(r) {
                Text(note)
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.leading, 20)
                    .transition(.opacity)
            }
        }
    }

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
