// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// On Settings › Alerts: what happens when nobody answers a very low (contracts/alerts/SPEC.md §4). Of one's own glucose the
/// followers are told, which has a page; of somebody's who shares it with Sukrara, this iPhone alerts when they don't answer.
/// Of an account of somebody else nobody knows whether they answered: no row, as on Android.
struct NoAnswerRows: View {
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.source.isLinked {
            let why = Greyed.unless(draft.rules.on, "Needs Alerts on")
            Section {
                Toggle(isOn: $draft.rules.escalation.follow) {
                    Text("Tell Me When They Don't Answer", tableName: "Sharing")
                }
                .greyed(why)
            } header: {
                Text("If a Very Low Gets No Answer", tableName: "Sharing")
            } footer: {
                if let why {
                    Text(why.reason)
                } else {
                    Text(
                        "It alerts here once more when nobody answers a very low on their phone, also while this iPhone is muted.",
                        tableName: "Sharing")
                }
            }
        } else if model.source.person != .theirs {
            Section {
                NavigationLink(value: AlertsPage.noAnswer) {
                    LabeledContent {
                        Text(verbatim: Words.noAnswer(draft.rules))
                    } label: {
                        Label {
                            Text("Tell My Followers", tableName: "Sharing")
                        } icon: {
                            IconTile(mark: .symbol("person.2.fill"), colour: .tileGreen)
                        }
                    }
                }
            } header: {
                Text("If a Very Low Gets No Answer", tableName: "Sharing")
            }
        }
    }
}

/// Whether the followers are told that nobody answers a very low here, after how long, and what an answer is.
struct NoAnswerView: View {
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model

    var body: some View {
        let why = Greyed.unless(draft.rules.on, "Needs Alerts on")
        let minutes = Binding(
            get: { Double(draft.rules.escalation.min) }, set: { draft.rules.escalation.min = Int($0) })
        Form {
            Section {
                Toggle(isOn: $draft.rules.escalation.on) { Text("Tell My Followers", tableName: "Sharing") }
                    .greyed(why)
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if let why { Text(why.reason) }
                    Text(
                        "Whoever follows you gets an alert of its own, Very low · no response, when nobody answers it on this iPhone.",
                        tableName: "Sharing")
                    if let who = Words.nobodyToTell(model.sharing) { Text(verbatim: who) }
                }
            }
            NumberSection(
                title: "Tell Them After", table: "Sharing", spec: SettingsSpec.escalateMin,
                unitName: String(localized: "minutes"),
                shown: { Durations.text(Int($0)) }, level: minutes,
                greyed: why ?? .bySwitch(draft.rules.escalation.on))
            Section {
                Text(
                    "Touching Sukrara, tapping the alert, the Live Activity or a widget, Open on an alarm, Mute, or carbs you log.",
                    tableName: "Sharing")
            } header: {
                Text("What Counts as an Answer", tableName: "Sharing")
            } footer: {
                Text("Stop on an alarm doesn't: it only ends the sound.", tableName: "Sharing")
            }
        }
        .navigationTitle(Text("No Answer to a Very Low", tableName: "Sharing"))
        .navigationBarTitleDisplayMode(.inline)
        .changesAlerts(draft)
    }
}
