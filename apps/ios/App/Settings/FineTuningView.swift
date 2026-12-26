// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SwiftUI

/// A number of the alerts on a row, with its choices on a page of its own: what it makes quieter is asked there.
struct NumberRow: View {
    let draft: AlertsDraft
    let title: LocalizedStringResource
    let spec: NumberSpec
    var unit = GlucoseUnit.mgdl
    let unitName: String
    let shown: (Double) -> String
    @Binding var value: Double
    var footer: LocalizedStringResource?
    var greyed: Greyed?

    var body: some View {
        NavigationLink {
            List {
                NumberSection(
                    title: "\(String(localized: title))", spec: spec, unit: unit, unitName: unitName,
                    shown: shown,
                    level: $value, greyed: greyed)
                if let footer {
                    Section {
                    } footer: {
                        Text(footer)
                    }
                }
            }
            .navigationTitle(Text(title))
            .navigationBarTitleDisplayMode(.inline)
            .changesAlerts(draft)
        } label: {
            LabeledContent {
                Text(verbatim: shown(value))
            } label: {
                Text(title)
            }
        }
        .greyed(greyed)
    }
}

/// Settings › Alerts › Fine-Tuning: how long a low or a high near its level waits, and what an alert's buttons do. Rarely needed.
struct FineTuningView: View {
    let draft: AlertsDraft
    @Environment(AppModel.self) private var model
    @State private var asksToReset = false

    var body: some View {
        let unit = model.look.unit
        let theirs = Greyed.unless(
            !model.alerts.settingsFromThem,
            model.followed.whose == .yours
                ? .settings("Comes from your other phone") : .settings("Comes from their phone"))
        List {
            Section {
                NumberRow(
                    draft: draft, title: .settings("Low Alerts Wait"), spec: SettingsSpec.persistLow,
                    unitName: minutes, shown: wait,
                    value: number(\.persistence.lowMin), footer: waits, greyed: theirs)
                NumberRow(
                    draft: draft, title: .settings("High Alerts Wait"), spec: SettingsSpec.persistHigh,
                    unitName: minutes,
                    shown: wait, value: number(\.persistence.highMin), footer: waits, greyed: theirs)
                NumberRow(
                    draft: draft, title: .settings("Ignore Bounces Within"), spec: SettingsSpec.persistMargin,
                    unit: unit,
                    unitName: unit.symbol, shown: glucose, value: number(\.persistence.marginMgdl),
                    footer: waits, greyed: theirs)
            } header: {
                Text(.settings("Near an Alert Level"))
            } footer: {
                if let theirs { Text(theirs.reason) } else { Text(waits) }
            }
            Section {
                NumberRow(
                    draft: draft, title: .settings("Mute For"), spec: SettingsSpec.actionMute,
                    unitName: minutes, shown: time,
                    value: number(\.notificationActions.muteMin))
                NumberRow(
                    draft: draft, title: .settings("Repeat Less: Every"), spec: SettingsSpec.actionRelax,
                    unitName: minutes,
                    shown: time, value: number(\.notificationActions.relaxMin))
            } header: {
                Text(.settings("An Alert's Buttons"))
            } footer: {
                Text(.settings("How long Mute lasts, and how often an alert repeats after Repeat Less."))
            }
            Section {
                NumberRow(
                    draft: draft, title: .settings("Back in Range By"), spec: SettingsSpec.backMgdl,
                    unit: unit,
                    unitName: unit.symbol, shown: glucose,
                    value: number(\.notificationActions.backMgdl))
                NumberRow(
                    draft: draft, title: .settings("Back in Range For"), spec: SettingsSpec.backMin,
                    unitName: minutes,
                    shown: time, value: number(\.notificationActions.backMin))
            } footer: {
                Text(
                    .settings(
                        "Mute and Repeat Less end by themselves once your glucose is this far back in range, for this long."
                    ))
            }
            Section {
                Button(.settings("Reset Fine-Tuning")) { asksToReset = true }
                    .greyed(.unless(!isStandard, .settings("Nothing to reset")))
                    .confirmationDialog(
                        Text(.settings("Reset fine-tuning?")), isPresented: $asksToReset,
                        titleVisibility: .visible
                    ) {
                        Button(.settings("Reset"), role: .destructive) { reset() }
                    } message: {
                        Text(
                            .settings(
                                "The waits near an alert level and what the buttons do go back to the standard."))
                    }
            } footer: {
                Text(.settings("Rarely needed: the standard suits most people."))
            }
        }
        .navigationTitle(Text(.settings("Fine-Tuning")))
        .navigationBarTitleDisplayMode(.inline)
        .changesAlerts(draft)
    }

    private var minutes: String { String(localized: "minutes") }
    private var waits: LocalizedStringResource {
        .settings(
            "A low or a high alerts only once your glucose has been out of range this long in a row. Very low and extremely high never wait. Coming back into range by less than the bounce is no new alert."
        )
    }
    private func time(_ minutes: Double) -> String { Durations.text(Int(minutes)) }
    private func wait(_ minutes: Double) -> String {
        minutes == 0 ? String(localized: .settings("Off")) : time(minutes)
    }

    /// A distance to a level, no reading.
    private func glucose(_ mgdl: Double) -> String {
        "\(model.look.unit.cardText(Int(mgdl.rounded()))) \(model.look.unit.symbol)"  // card-ok: a setting's number
    }

    private func number(_ path: WritableKeyPath<AlertSettings, Int>) -> Binding<Double> {
        Binding {
            Double(draft.rules[keyPath: path])
        } set: { new in
            var rules = draft.rules
            rules[keyPath: path] = Int(new.rounded())
            draft.change(to: rules, by: nil)
        }
    }

    private var isStandard: Bool {
        let (rules, standard) = (draft.rules, AlertSettings())
        return rules.notificationActions == standard.notificationActions
            && (model.alerts.settingsFromThem || rules.persistence == standard.persistence)
    }

    private func reset() {
        var rules = draft.rules
        rules.notificationActions = NotificationActionSettings()
        if !model.alerts.settingsFromThem { rules.persistence = PersistenceSettings() }
        draft.change(to: rules, by: nil)
    }
}
