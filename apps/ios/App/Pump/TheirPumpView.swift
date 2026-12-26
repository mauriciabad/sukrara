// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// *Their Pump* (SPEC §8): which of a followed person's pump alarms ring here, one switch each. They are this iPhone's own,
/// also while it alerts by their settings.
struct TheirPumpView: View {
    @Environment(AppModel.self) private var model

    var body: some View { TheirPumpList(model: model) }
}

private struct TheirPumpList: View {
    let model: AppModel
    @State private var draft: AlertsDraft

    init(model: AppModel) {
        self.model = model
        draft = AlertsDraft(model)
    }

    var body: some View {
        List {
            Section {
                ForEach(PumpAlertKind.allCases, id: \.self) { kind in
                    Toggle(isOn: rings(kind)) {
                        Text(verbatim: PumpText.alarm(kind))
                        if kind == .stopped {
                            Text(.pump("Also an empty battery, an expired pod or a set that came off"))
                        }
                    }
                    .greyed(.unless(draft.rules.on, "Needs Alerts on"))
                }
            } footer: {
                Text(
                    .pump(
                        "Their pump already alerts them. These alert you here, once each; the first three mean insulin isn’t going in."
                    ))
            }
        }
        .navigationTitle(Text(.pump("Their Pump")))
        .navigationBarTitleDisplayMode(.inline)
        .changesAlerts(draft)
    }

    private func rings(_ kind: PumpAlertKind) -> Binding<Bool> {
        Binding {
            draft.rules.pump.contains(kind)
        } set: { on in
            if on { draft.rules.pump.insert(kind) } else { draft.rules.pump.remove(kind) }
        }
    }
}

/// The way there, where somebody is followed: only another Sukrara tells its pump's alarms.
struct TheirPumpRow: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.source.isLinked {
            Section {
                NavigationLink {
                    TheirPumpView()
                } label: {
                    LabeledContent {
                        Text(verbatim: PumpText.alarms(model.alerts.rules))
                    } label: {
                        Text(.pump("Their Pump"))
                    }
                }
            }
        }
    }
}
