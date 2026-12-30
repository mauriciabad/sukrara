// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI

/// *Where Should Your Alerts Ring?* (contracts/alerts/SPEC.md §2 "Alert sources"): the pump, its app and Sukrara, any mix, each
/// kept at once; lows without a sound are asked first. How to quiet the ones not chosen stands under each; what Sukrara does,
/// under all of them.
struct RingsView: View {
    @Environment(AppModel.self) private var model

    var body: some View { RingsList(model: model) }

    /// Only for one's own glucose, beside a pump that gets it too: a person who follows hears every alert as the rules decide.
    static func greyed(_ model: AppModel, _ care: PumpCare) -> Greyed? {
        care.noPump ?? .unless(care.isWearers, .pump("Only with your own glucose"))
            ?? .unless(!care.isSensorHere, .pump("Your pump doesn’t get this sensor’s glucose"))
            ?? .unless(care.alarmPump != nil, .pump("Only with your own glucose"))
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

private struct RingsList: View {
    let model: AppModel
    @State private var draft: AlertsDraft

    init(model: AppModel) {
        self.model = model
        draft = AlertsDraft(model)
    }

    /// Until somebody answers Sukrara rings, so its switch is on.
    private var rings: Set<AlertRinger> { draft.rules.rings.isEmpty ? [.sukrara] : draft.rules.rings }

    var body: some View {
        let why = model.pumpCare.map { RingsView.greyed(model, $0) } ?? .notYet
        List {
            Section {
                row(.pump, .pump("Your Pump"), why) {
                    Text(
                        .pump(
                            "It rings until you turn its alerts off in its own menu. Its urgent low alarm usually can’t be turned off."
                        ))
                }
                row(.app, .pump("Your Pump’s App"), why) {
                    Text(.pump("It rings until you turn its notifications off in iPhone’s Settings › Notifications."))
                }
                row(
                    .sukrara, .pump("Sukrara"),
                    why ?? .unless(rings != [.sukrara], .pump("Something has to ring: turn on another one first"))
                ) { EmptyView() }
            } header: {
                Text(.pump("Where should your alerts ring?"))
            } footer: {
                Text(verbatim: effect)
            }
        }
        .navigationTitle(Text(.pump("Where Alerts Ring")))
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.selection, trigger: rings)
        .changesAlerts(draft)
    }

    /// A pump that Sukrara can't read has no data that could stop: the shared words promise that it rings again then.
    private var effect: String {
        let isRead = model.pumpCare?.alarmPump?.unread != true
        return switch RingPreset(draft.rules.rings) {
        case .beside where !isRead:
            PumpText.t(
                "Sukrara rings beside them as a notification, never like an alarm. A very low, an extremely high and no readings still ring as you set them."
            )
        case .quiet where !isRead:
            PumpText.t(
                "Sukrara shows lows, highs and fast changes without a sound. A very low, an extremely high and no readings still ring as you set them. Your followers still get every alert. Sukrara can’t read this pump, so it won’t know if it stops ringing."
            )
        default: AlertSourcesText.effect(draft.rules.rings)
        }
    }

    private func row(
        _ ringer: AlertRinger, _ title: LocalizedStringResource, _ why: Greyed?, @ViewBuilder note: () -> some View
    ) -> some View {
        Toggle(
            isOn: Binding {
                rings.contains(ringer)
            } set: { on in
                var rules = draft.rules
                rules.rings = on ? rings.union([ringer]) : rings.subtracting([ringer])
                rules.ringsPump = rules.rings.isEmpty ? "" : model.pumpCare?.alarmPump?.rawValue ?? ""
                touched = ringer
                draft.change(to: rules, by: .rings)
            }
        ) {
            Text(title)
            if !draft.rules.rings.isEmpty, !rings.contains(ringer) { note() }
        }
        .asksFirst(draft, at: .rings, isHere: touched == ringer)
        .greyed(why)
    }
    /// The question comes out of the switch that was touched.
    @State private var touched: AlertRinger?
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
