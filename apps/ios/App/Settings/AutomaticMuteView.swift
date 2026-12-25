// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// The automatic mutes, each with what is set: on Settings › Alerts, and on the night's page, where they answer what stays
/// quiet.
struct AutomaticMuteRows: View {
    let title: LocalizedStringKey
    let rules: AlertSettings
    var footer: LocalizedStringKey?

    var body: some View {
        Section {
            ForEach(AutomaticMute.allCases, id: \.self) { mute in
                NavigationLink(value: AlertsPage.mute(mute)) {
                    Label {
                        Text(verbatim: Words.title(mute))
                        Text(verbatim: Words.line(mute, rules[keyPath: mute.rule]))
                    } icon: {
                        IconTile(mark: .symbol(mute.symbol), colour: mute.tile)
                    }
                }
            }
        } header: {
            Text(title)
        } footer: {
            if let footer { Text(footer) }
        }
    }
}

/// One automatic mute: its switch, its minutes, what it does and when it lets go.
struct AutomaticMuteView: View {
    let mute: AutomaticMute
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model

    var body: some View {
        let rule = $draft.rules[dynamicMember: mute.rule]
        let theirs = Greyed.unless(
            !model.alerts.mirroring,
            model.followed.whose == .yours ? "Comes from your other phone" : "Comes from their phone")
        let why = Greyed.unless(draft.rules.on, "Needs Alerts on") ?? theirs
        Form {
            Section {
                Toggle(isOn: rule.on) { Text(verbatim: Words.title(mute)) }.greyed(why)
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if let why { Text(why.reason) }
                    Text(verbatim: Words.what(mute, isTheirs: model.source.person == .theirs))
                }
            }
            NumberSection(
                title: mute.goesByTrend ? "Back in Range Within" : "How Long", spec: mute.minutes,
                unitName: String(localized: "minutes"), shown: { Durations.text(Int($0)) }, level: rule.min,
                greyed: why ?? .bySwitch(rule.wrappedValue.on))
        }
        .navigationTitle("Automatic Mute")
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($draft.problem)
    }
}

extension AutomaticMute {
    fileprivate var symbol: String {
        switch self {
        // insulin and carbs as the graph marks them
        case .afterInsulin: "arrowtriangle.down.fill"
        case .afterCarbs: "circle.fill"
        case .fallingHigh: "arrow.down.right"
        case .risingLow: "arrow.up.right"
        }
    }

    fileprivate var tile: Color {
        switch self {
        case .afterInsulin: .tileBlue
        case .afterCarbs: .tileOrange
        case .fallingHigh, .risingLow: .tileTeal
        }
    }
}
