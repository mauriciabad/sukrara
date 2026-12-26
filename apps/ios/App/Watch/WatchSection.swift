// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// In Alert Reliability, only for who has an Apple Watch: which alerts come to the wrist alone while the iPhone is locked, and the way
/// to have one ring on the iPhone too. It says so and changes nothing.
struct WatchSection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let wrist = WristAlerts(
            model.inForce(model.alerts.rules), alarmsAllowed: model.phone.alarms == .allowed, kinds: AlertKind.asListed,
            by: model.ringPreset)
        // without notifications nothing comes to the watch: the permissions above say what is missing
        if WatchPaired.shared.isPaired == true, wrist.areOn, model.phone.isKnown, model.phone.notifications == .allowed
        {
            Section {
                if wrist.isNone {
                    label(.watch("On iPhone and Watch"), wrist)
                } else {
                    NavigationLink(value: SettingsPage.alerts) { label(.watch("Only on Your Watch"), wrist) }
                }
            } header: {
                Text(.watch("With Your Apple Watch On"))
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if !wrist.isNone {
                        Text(
                            .watch(
                                "While iPhone is locked, its notifications come only to the watch you wear. For an alert to ring on iPhone too, turn on its Ring Like an Alarm."
                            ))
                    }
                    Text(
                        .watch(
                            "Try an alarm below with your watch on: some people report that their iPhone made no sound."
                        ))
                }
            }
        }
    }

    private func label(_ title: LocalizedStringResource, _ wrist: WristAlerts) -> some View {
        HStack(spacing: 14) {
            IconTile(mark: .symbol("applewatch"), colour: .tileTeal)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                ForEach(wrist.lines, id: \.self) { line in
                    Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
                }
            }
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
        }
        .accessibilityElement(children: .combine)
    }
}

/// In Settings › Live Activity, only for who has an Apple Watch: it is there too, and by itself.
struct WatchPlaceSection: View {
    var body: some View {
        if WatchPaired.shared.isPaired == true {
            Section {
                Text(
                    .watch(
                        "On your watch it's at the top of the Smart Stack: the glucose, its arrow, its time and the graph."
                    ))
            } header: {
                Text(verbatim: "Apple Watch")
            }
        }
    }
}
