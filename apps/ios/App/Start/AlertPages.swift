// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// *Should a low ring in silent mode too?* Nothing is chosen for the person: a silent low is never an accident.
struct SilentLowPage: View {
    let whose: Whose
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var rings: Bool?
    @State private var veryLow = true
    @State private var noReadings = true
    @State private var problem: Problem?

    var body: some View {
        let rules = model.alerts.rules
        let unit = model.look.unit
        StartPage(
            title: Text("Should a low ring in silent mode too?"),
            line: Text(
                "A low is below \(Words.localNumber(AlertLimits.threshold(.low).text(rules[.low].threshold, unit))). At night, one that stays silent can be missed."
            )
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
                Toggle(isOn: $veryLow) {
                    Text(verbatim: Words.alert(.veryLow))
                    Text(verbatim: Words.level(.veryLow, rules[.veryLow].threshold, unit))
                }
                Toggle(isOn: $noReadings) {
                    Text(verbatim: Words.alert(.noData))
                    Text("When they stop for \(Durations.text(Int(rules[.noData].threshold)))")
                }
            } header: {
                Text("Also Ring in Silent Mode")
            } footer: {
                Text("Change it any time in Settings › Alerts.")
            }
        } buttons: {
            Button(action: next) { MainLabel(title: "Continue") }
                .mainButton()
                .greyed(.unless(rings != nil, "Choose what a low does"))
        }
        .problemAlert($problem)
    }

    private func next() {
        guard let rings else { return }
        var rules = model.alerts.rules
        rules[.low].alarm = rings
        rules[.veryLow].alarm = veryLow
        rules[.noData].alarm = noReadings
        Task {
            problem = await model.set(alerts: rules)
            if problem == nil { path.append(.permissions(whose)) }
        }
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
    let whose: Whose
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @State private var isAsking = false

    var body: some View {
        StartPage(
            title: Text("Let alerts reach you"),
            line: whose == .yours
                ? Text("iPhone asks you about all three. With one of them off, an alert can be missed.")
                : Text("iPhone asks you about both. With one of them off, an alert can be missed.")
        ) {
            Section {
                PermissionRow(permission: .notifications, state: .notAsked)
                PermissionRow(permission: .alarms, state: .notAsked)
                if whose == .yours { PermissionRow(permission: .bluetooth, state: .notAsked) }
            }
        } buttons: {
            Button(action: ask) { MainLabel(title: "Continue", isWorking: isAsking) }.mainButton()
        }
    }

    private func ask() {
        guard !isAsking else { return }
        isAsking = true
        Task {
            await model.askToAlert(bluetooth: whose == .yours)
            isAsking = false
            if model.phone.canAlert(bluetooth: whose == .yours) {
                if let next = await model.goOn(from: whose) { path.append(next) }
            } else {
                path.append(.permissionsOff(whose))
            }
        }
    }
}

extension PhoneFacts {
    /// Nothing the alerts need was refused.
    nonisolated func canAlert(bluetooth needsBluetooth: Bool) -> Bool {
        notifications != .denied && alarms != .denied && (!needsBluetooth || bluetooth != .denied)
    }
}

extension AppModel {
    /// After the permissions: the sensor; nil = home, for a follower is done.
    fileprivate func goOn(from whose: Whose) async -> StartStep? {
        let next = StartStep.afterPermissions(whose)
        if next == nil { await finishSetUp() }
        return next
    }
}

/// After *Don't Allow*: iOS asks only once, so the way is its Settings.
struct PermissionsOffPage: View {
    let whose: Whose
    @Binding var path: [StartStep]
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        let phone = model.phone
        StartPage(
            title: Text(phone.notifications == .denied ? "Notifications are off" : "Something is off"),
            line: phone.notifications == .denied && phone.alarms == .allowed
                ? Text(
                    "Only what rings like an alarm can reach you now. iPhone asks just once: turn them on in Settings.")
                : Text("An alert can be missed like this. iPhone asks just once: turn it on in Settings.")
        ) {
            Section {
                PermissionRow(permission: .notifications, state: phone.notifications)
                PermissionRow(permission: .alarms, state: phone.alarms)
                if whose == .yours { PermissionRow(permission: .bluetooth, state: phone.bluetooth) }
            } footer: {
                Text("Sukrara sees it by itself when you come back.")
            }
        } buttons: {
            if phone.canAlert(bluetooth: whose == .yours) {
                Button(action: next) { MainLabel(title: "Continue") }.mainButton()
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
                Button("Continue Without Them", action: next).quietButton()
            }
        }
    }

    private func next() {
        Task { if let next = await model.goOn(from: whose) { path.append(next) } }
    }
}
