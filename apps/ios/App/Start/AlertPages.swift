// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// *Should a low ring in silent mode too?* Nothing is chosen for the person: a silent low is never an accident.
struct SilentLowPage: View {
    let goOn: () -> Void
    @Environment(AppModel.self) private var model

    var body: some View { SilentLow(model: model, goOn: goOn) }
}

private struct SilentLow: View {
    let model: AppModel
    let goOn: () -> Void
    @State private var rings: Bool?
    /// Very low and no readings ring like an alarm until the person says no.
    @State private var draft: AlertsDraft
    @State private var work = PageWork()
    @State private var problem: Problem?

    init(model: AppModel, goOn: @escaping () -> Void) {
        self.model = model
        self.goOn = goOn
        var rules = model.alerts.rules
        rules[.veryLow].alarm = true
        rules[.noData].alarm = true
        draft = AlertsDraft(model, from: rules)
    }

    var body: some View {
        let rules = model.alerts.rules
        let unit = model.look.unit
        let (veryLow, noReadings) = (
            AlertControl.alarm(.veryLow, atNight: false), AlertControl.alarm(.noData, atNight: false)
        )
        StartPage(
            title: Text("Should a low ring in silent mode too?"),
            line: Text(
                "A low is below \(Words.levelValue(.low, rules[.low].threshold, unit)). At night, one that stays silent can be missed."
            ),
            isLineSafety: true
        ) {
            Section {
                AnswerRow(
                    title: "Ring Like an Alarm", line: "In silent mode and Focus too, until you stop it",
                    isPicked: rings == true
                ) { rings = true }
                AnswerRow(title: "Stay Silent", line: "It only shows on the screen", isPicked: rings == false) {
                    rings = false
                }
            }
            .sensoryFeedback(.selection, trigger: rings)
            Section {
                let high = AlertControl.alarm(.high, atNight: false)
                Toggle(isOn: draft.rules(by: high)[.high].alarm) {
                    Text(verbatim: Words.alert(.high))
                    Text(verbatim: Words.level(.high, rules[.high].threshold, unit))
                }
                .asksFirst(draft, at: high)
                Toggle(isOn: draft.rules(by: veryLow)[.veryLow].alarm) {
                    Text(verbatim: Words.alert(.veryLow))
                    Text(verbatim: Words.level(.veryLow, rules[.veryLow].threshold, unit))
                }
                .asksFirst(draft, at: veryLow)
                Toggle(isOn: draft.rules(by: noReadings)[.noData].alarm) {
                    Text(verbatim: Words.alert(.noData))
                    let time = Durations.text(Int(rules[.noData].threshold))
                    if model.source.mustBeAsked {
                        Text("When they stop for \(time) with Sukrara open")
                    } else {
                        Text("When they stop for \(time)")
                    }
                }
                .asksFirst(draft, at: noReadings)
            } header: {
                Text("Also Ring in Silent Mode")
            } footer: {
                Text("Change it any time in Settings › Alerts.")
            }
            Section { UnitRow(problem: $problem) }
        } buttons: {
            Button(action: next) { MainLabel(title: "Continue", isWorking: work.isRunning) }
                .mainButton()
                .greyed(.unless(rings != nil, "Choose what a low does"))
        }
        .problemAlert($problem)
        .ends(work)
    }

    private func next() {
        guard let rings else { return }
        let rules = draft.answered(low: rings)
        work.run {
            await model.set(alerts: rules)
        } then: {
            problem = $0
            if $0 == nil { goOn() }
        }
    }
}

/// *Unit*, where levels are read before Settings was ever opened.
struct UnitRow: View {
    @Binding var problem: Problem?
    @Environment(AppModel.self) private var model

    var body: some View {
        Picker("Unit", selection: unit) {
            ForEach(GlucoseUnit.allCases, id: \.self) { Text(verbatim: $0.symbol).tag($0) }
        }
    }

    private var unit: Binding<GlucoseUnit> {
        Binding(
            get: { model.look.unit },
            set: { new in
                var look = model.look
                look.unit = new
                Task { problem = await model.set(look: look) }
            })
    }
}

/// One of a few answers, with a checkmark.
private struct AnswerRow: View {
    let title: LocalizedStringKey
    let line: LocalizedStringKey
    let isPicked: Bool
    let pick: () -> Void

    var body: some View {
        Button(action: pick) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundStyle(.primary)
                    Text(line).font(.subheadline).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "checkmark")
                    .fontWeight(.semibold)
                    .foregroundStyle(.tint)
                    .opacity(isPicked ? 1 : 0)
                    .accessibilityHidden(true)
            }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isPicked ? .isSelected : [])
    }
}

/// *Let alerts reach you*: what iOS will ask, before it does. One button (Apple: never *Allow* or *Later* of our own).
struct PermissionsPage: View {
    let refused: () -> Void
    let goOn: () -> Void
    @Environment(AppModel.self) private var model
    @State private var work = PageWork()

    var body: some View {
        let readsSensor = model.source.readsSensor
        StartPage(
            title: Text("Let alerts reach you"),
            line: readsSensor
                ? Text("iPhone asks you about all three. With one of them off, an alert can be missed.")
                : Text("iPhone asks you about both. With one of them off, an alert can be missed.")
        ) {
            Section {
                PermissionRow(permission: .notifications, state: .notAsked)
                PermissionRow(permission: .alarms, state: .notAsked)
                if readsSensor { PermissionRow(permission: .bluetooth, state: .notAsked) }
            }
            // whoever reads a sensor finds theirs on the scan page
            if !readsSensor { EarlyVersionSection(readsSensor: false) }
        } buttons: {
            Button(action: ask) { MainLabel(title: "Continue", isWorking: work.isRunning) }.mainButton()
        }
        .ends(work)
    }

    private func ask() {
        let readsSensor = model.source.readsSensor
        work.run {
            await model.askToAlert(bluetooth: readsSensor)
        } then: {
            if model.phone.canAlert(readsSensor: readsSensor) { goOn() } else { refused() }
        }
    }
}

/// After *Don't Allow*: iOS asks only once, so the way is its Settings.
struct PermissionsOffPage: View {
    let goOn: () -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        let phone = model.phone
        let readsSensor = model.source.readsSensor
        let isFine = phone.canAlert(readsSensor: readsSensor)
        StartPage(
            title: isFine
                ? Text("Alerts can reach you now") : Text(verbatim: Words.off(phone, readsSensor: readsSensor)),
            line: isFine ? nil : Text(line(phone, readsSensor))
        ) {
            Section {
                PermissionRow(permission: .notifications, state: phone.notifications)
                PermissionRow(permission: .alarms, state: phone.alarms)
                if readsSensor { PermissionRow(permission: .bluetooth, state: phone.bluetooth) }
            } footer: {
                if !isFine { Text("Sukrara sees it by itself when you come back.") }
            }
        } buttons: {
            if isFine {
                Button(action: goOn) { MainLabel(title: "Continue") }.mainButton()
            } else {
                Button {
                    let page =
                        phone.notifications == .denied
                        ? UIApplication.openNotificationSettingsURLString : UIApplication.openSettingsURLString
                    if let url = URL(string: page) { openURL(url) }
                } label: {
                    MainLabel(title: "Open Settings")
                }
                .mainButton()
                Button("Continue Anyway", action: goOn).quietButton()
            }
        }
    }

    private func line(_ phone: PhoneFacts, _ readsSensor: Bool) -> LocalizedStringKey {
        switch (
            phone.notifications == .denied, phone.alarms == .denied, readsSensor && phone.bluetooth == .denied
        ) {
        case (true, false, false):
            "Only what rings like an alarm can reach you now. iPhone asks just once: turn them on in Settings."
        case (false, true, false): "Nothing rings in silent mode now. iPhone asks just once: turn them on in Settings."
        case (false, false, true):
            "Without it there are no readings from the sensor. iPhone asks just once: turn it on in Settings."
        default: "An alert can be missed like this. iPhone asks just once: turn them on in Settings."
        }
    }
}
