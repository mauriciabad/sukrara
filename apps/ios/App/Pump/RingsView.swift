// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// *Where Should Your Alerts Ring?* (contracts/alerts/SPEC.md §2 "Alert sources"): the pump, its app and Sukrara, any mix, each
/// kept at once. How to quiet the ones not chosen stands under each; what Sukrara does, under all of them.
struct RingsView: View {
    @Environment(AppModel.self) private var model
    @State private var draft: Set<AlertRinger>?
    @State private var problem: Problem?

    var body: some View {
        let rings = draft ?? model.alerts.rules.rings
        let why = model.pumpCare.map { Self.greyed(model, $0) } ?? .notYet
        List {
            Section {
                row(.pump, .pump("Your Pump"), rings) {
                    Text(
                        .pump(
                            "It rings until you turn its alerts off in its own menu. Its urgent low alarm usually can’t be turned off."
                        ))
                }
                .greyed(why)
                row(.app, .pump("Your Pump’s App"), rings) {
                    Text(.pump("It rings until you turn its notifications off in iPhone’s Settings › Notifications."))
                }
                .greyed(why)
                row(.sukrara, .pump("Sukrara"), rings) { EmptyView() }.greyed(why)
            } header: {
                Text(.pump("Where should your alerts ring?"))
            } footer: {
                Text(verbatim: AlertSourcesText.effect(rings))
            }
        }
        .navigationTitle(Text(.pump("Where Alerts Ring")))
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.selection, trigger: rings)
        .problemAlert($problem)
    }

    private func row(
        _ ringer: AlertRinger, _ title: LocalizedStringResource, _ rings: Set<AlertRinger>,
        @ViewBuilder note: () -> some View
    ) -> some View {
        Toggle(
            isOn: Binding {
                rings.contains(ringer)
            } set: { on in
                keep(on ? rings.union([ringer]) : rings.subtracting([ringer]))
            }
        ) {
            Text(title)
            if !rings.isEmpty, !rings.contains(ringer) { note() }
        }
    }

    private func keep(_ rings: Set<AlertRinger>) {
        draft = rings
        Task {
            var rules = model.alerts.rules
            (rules.rings, rules.ringsPump) = (rings, rings.isEmpty ? "" : model.pumpCare?.alarmPump?.rawValue ?? "")
            problem = await model.set(alerts: rules)
            if draft == rings { draft = nil }
        }
    }

    /// Only for one's own glucose, beside a pump: a person who follows hears every alert as the rules decide.
    static func greyed(_ model: AppModel, _ care: PumpCare) -> Greyed? {
        care.noPump ?? .unless(!model.isFollowing && care.alarmPump != nil, .pump("Only with your own glucose"))
    }

    /// "Your Pump, Sukrara".
    static func summary(_ rings: Set<AlertRinger>) -> String {
        if rings.isEmpty { return PumpText.t("Not chosen") }
        return AlertRinger.allCases.filter(rings.contains).map {
            switch $0 {
            case .pump: PumpText.t("Your Pump")
            case .app: PumpText.t("Your Pump’s App")
            case .sukrara: PumpText.t("Sukrara")
            }
        }.formatted(.list(type: .and, width: .narrow).locale(L10n.locale))
    }
}

/// The two about a pump among the alerts.
struct PumpWearerRows: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Section {
            NavigationLink {
                RingsView()
            } label: {
                LabeledContent {
                    Text(verbatim: RingsView.summary(model.alerts.rules.rings))
                } label: {
                    Text(.pump("Where Alerts Ring"))
                }
            }
            .greyed(model.pumpCare.map { RingsView.greyed(model, $0) } ?? .notYet)
            HighCheckRow()
        } header: {
            Text(.pump("With an Insulin Pump"))
        } footer: {
            Text(
                .pump(
                    "When a high hasn’t come down 90 minutes after your bolus, Sukrara asks you to check the set and your ketones."
                ))
        }
    }
}

/// On home, once a pump shows and nobody said where its wearer's alerts ring; and the question about a new reservoir.
struct PumpQuestions: View {
    /// Opens the page of the rings.
    let choose: () -> Void
    let openSet: () -> Void
    @Environment(AppModel.self) private var model

    var body: some View {
        if let care = model.pumpCare {
            if let at = care.refill {
                Section {
                    RefillQuestion(care: care, at: at)
                        .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16))
                        .listRowBackground(Color.group)
                }
            }
            if care.isWearers, let set = care.worn, let left = care.left(set), left <= 0 {
                Section {
                    VStack(alignment: .leading, spacing: 12) {
                        Text(verbatim: PumpText.reminder(left: left, isPod: set.look == .pod)).font(.headline)
                        Text(
                            verbatim: PumpText.wornSince(
                                set.start, name: SetTypeLook.name(set.type, mine: care.sets), isPod: set.look == .pod)
                        )
                        .foregroundStyle(.secondary)
                        Button(action: openSet) {
                            Text(.pump("Log Change…")).foregroundStyle(Color.primary).frame(maxWidth: .infinity)
                        }
                        .blockButton()
                    }
                    .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16))
                    .listRowBackground(Color.group)
                }
            }
            if care.asksWhereAlertsRing(model.alerts.rules) {
                Section {
                    VStack(alignment: .leading, spacing: 12) {
                        Text(.pump("Where should your alerts ring?")).font(.headline)
                        Text(.pump("Your pump rings too. Choose who does, so you don’t hear each low three times."))
                            .font(.subheadline).foregroundStyle(.secondary)
                        ButtonPair {
                            Button(action: choose) {
                                Text(.pump("Choose")).fontWeight(.semibold).frame(maxWidth: .infinity)
                            }
                            .blockButton(.accentColor)
                            Button {
                                care.closeRingsTip()
                            } label: {
                                Text(.pump("Not Now")).foregroundStyle(Color.primary).frame(maxWidth: .infinity)
                            }
                            .blockButton()
                        }
                    }
                    .listRowInsets(EdgeInsets(top: 14, leading: 16, bottom: 16, trailing: 16))
                    .listRowBackground(Color.group)
                }
            }
        }
    }
}

/// *New reservoir at 20:14 · Did you change the set too?*, as its notification asks.
struct RefillQuestion: View {
    let care: PumpCare
    let at: Int64
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(.pump("New reservoir at \(PumpText.time(at))")).font(.headline)
            Text(.pump("Did you change the set too?")).foregroundStyle(.secondary)
            ButtonPair {
                button(.pump("Yes, the Set Too"), isSetToo: true)
                button(.pump("No, Only Insulin"), isSetToo: false)
            }
        }
        .problemAlert($problem)
    }

    private func button(_ title: LocalizedStringResource, isSetToo: Bool) -> some View {
        Button {
            Task { problem = model.settingProblem(await care.answer(.refill(isSetToo: isSetToo))) }
        } label: {
            Text(title).foregroundStyle(Color.primary).frame(maxWidth: .infinity)
        }
        .blockButton()
    }
}
