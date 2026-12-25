// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// Changes the alerts' settings: shows what was picked at once, and goes back when it couldn't be kept. With `isKept` off
/// (the first start) nothing is saved until the page asks for it.
@Observable
final class AlertsDraft {
    private var draft: AlertSettings?
    private let model: AppModel
    private let isKept: Bool
    var problem: Problem?

    init(_ model: AppModel, isKept: Bool = true) {
        self.model = model
        self.isKept = isKept
    }

    var rules: AlertSettings {
        get { draft ?? model.alerts.rules }
        set {
            draft = newValue
            guard isKept else { return }
            Task {
                problem = await model.set(alerts: newValue)
                // a newer pick waits for its own answer
                if draft == newValue { draft = nil }
            }
        }
    }
}

/// Settings › Alerts.
struct AlertsView: View {
    @Environment(AppModel.self) private var model

    var body: some View { AlertsList(model: model) }
}

private struct AlertsList: View {
    let model: AppModel
    @State private var draft: AlertsDraft

    init(model: AppModel) {
        self.model = model
        draft = AlertsDraft(model)
    }

    var body: some View {
        List {
            Section {
                Toggle("Alerts", isOn: $draft.rules.on)
            }
            // only another Sukrara sends its settings: somebody's account has none
            if model.source.isLinked {
                Section {
                    Picker("Settings From", selection: $draft.rules.source) {
                        Text(verbatim: Words.sentence(model.followed)).tag(AlertSource.wearer)
                        Text("This iPhone").tag(AlertSource.own)
                    }
                } footer: {
                    Text("Which levels and repeats this iPhone alerts with. Sounds are always its own.")
                }
            }
            AlertRows(title: "Levels", kinds: [.extremelyHigh, .veryHigh, .high, .low, .veryLow], rules: draft.rules)
            AlertRows(title: "Trend", kinds: [.risingFast, .fallingFast], rules: draft.rules)
            AlertRows(title: "Connection", kinds: [.noData], rules: draft.rules)
        }
        .navigationTitle("Alerts")
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(for: AlertKind.self) { AlertView(kind: $0, draft: draft) }
        .problemAlert($draft.problem)
    }
}

/// The alerts of one sort, each with its level, or *Off*.
struct AlertRows: View {
    let title: LocalizedStringKey
    let kinds: [AlertKind]
    let rules: AlertSettings
    @Environment(AppModel.self) private var model

    var body: some View {
        Section(title) {
            ForEach(kinds, id: \.self) { kind in
                NavigationLink(value: kind) { AlertLevelLabel(kind: kind, rules: rules, unit: model.look.unit) }
            }
        }
    }
}

/// "Low · Below 70", for Settings › Alerts and the first start's levels.
struct AlertLevelLabel: View {
    let kind: AlertKind
    let rules: AlertSettings
    let unit: GlucoseUnit

    var body: some View {
        LabeledContent {
            if rules[kind].on {
                Text(verbatim: Words.level(kind, rules[kind].threshold, unit))
            } else {
                Text("Off")
            }
        } label: {
            Label {
                Text(verbatim: Words.alert(kind))
            } icon: {
                IconTile(mark: kind.mark, colour: kind.tile)
            }
        }
    }
}

extension AlertKind {
    fileprivate var tile: Color {
        switch self {
        case .extremelyHigh: .tileMagenta
        case .veryHigh, .risingFast: .tileRust
        case .high: .tileOrange
        case .low, .fallingFast: .tileRed
        case .veryLow: .tileDarkRed
        case .noData: .tileGrey
        }
    }
}

/// Settings › Alert Reliability: what iOS lets through.
struct ReliabilityView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        List {
            Section {
                PermissionRow(permission: .notifications, state: model.phone.notifications)
                PermissionRow(permission: .alarms, state: model.phone.alarms)
                if model.source.readsSensor { PermissionRow(permission: .bluetooth, state: model.phone.bluetooth) }
            } footer: {
                Text("Sukrara sees it by itself when you come back.")
            }
            if model.phone.isUnasked {
                Section {
                    Button("Let Alerts Reach You") {
                        Task { await model.askToAlert(bluetooth: model.source.readsSensor) }
                    }
                } footer: {
                    Text("iPhone still has to ask you whether they may.")
                }
            }
            if model.phone.notifications == .allowed {
                Section("In your iPhone's Settings") {
                    ReliabilityRow(
                        mark: "speaker.wave.2.fill", colour: .tileRed, title: "Sounds", isFine: model.phone.sounds,
                        fine: "On: notifications sound", off: "Off: only what rings like an alarm sounds")
                    ReliabilityRow(
                        mark: "rectangle.topthird.inset.filled", colour: .tileRed, title: "Banners",
                        isFine: model.phone.banners, fine: "On: alerts show over what you do",
                        off: "Off: alerts wait in Notification Center")
                    ReliabilityRow(
                        mark: "moon.fill", colour: .tileOrange, title: "Time Sensitive Notifications",
                        isFine: model.phone.throughFocus, fine: "On: a Focus lets through what rings like an alarm",
                        off: "Off: a Focus holds back the notification of what rings like an alarm")
                    if model.source.kind != nil, !model.source.readsSensor {
                        // a sensor wakes Sukrara by itself; an account can't
                        ReliabilityRow(
                            mark: "arrow.clockwise", colour: .tileGrey, title: "Background App Refresh",
                            isFine: model.phone.refreshes && !model.phone.lowPower,
                            fine: "On: Sukrara looks for readings when iPhone lets it",
                            off: model.phone.lowPower
                                ? "Low Power Mode is on: readings come only with Sukrara open"
                                : "Off: readings come only with Sukrara open")
                    }
                }
            }
            if model.source.mustBeAsked { LateNote() } else if model.source.readsSensor { KeepOpenNote() }
            TryAlarmSection()
            Section {
                Button("Open Settings") {
                    // notifications have a page of their own; everything else is one page up
                    let page =
                        model.phone.notifications == .denied
                        ? UIApplication.openNotificationSettingsURLString : UIApplication.openSettingsURLString
                    if let url = URL(string: page) { openURL(url) }
                }
            }
        }
        .navigationTitle("Alert Reliability")
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// An alarm of nothing, to hear it as it would come at night. Until it rings it can be taken back.
private struct TryAlarmSection: View {
    @Environment(AppModel.self) private var model
    @State private var due: Date?

    var body: some View {
        Section {
            if let due {
                LabeledContent("Rings In") { Text(timerInterval: Date.now...max(due, .now)).monospacedDigit() }
                Button("Cancel") {
                    self.due = nil
                    model.stopTryingAlarm()
                }
            } else {
                Button("Try an Alarm in 10 Seconds") {
                    due = .now.addingTimeInterval(10)
                    Task { await model.tryAlarm() }
                }
            }
        } footer: {
            if model.phone.alarms == .allowed {
                Text("Turn on silent mode, lock your iPhone and wait: it rings until you stop it.")
            } else {
                Text("Without alarms allowed it comes as a notification, which silent mode keeps quiet.")
            }
        }
        .task(id: due) {
            guard let due else { return }
            try? await Task.sleep(for: .seconds(max(0, due.timeIntervalSinceNow)))
            if !Task.isCancelled { self.due = nil }
        }
    }
}

/// One of iOS's switches, on or off, and what it means for the alerts.
private struct ReliabilityRow: View {
    let mark: String
    let colour: Color
    let title: LocalizedStringKey
    let isFine: Bool
    let fine: LocalizedStringKey
    let off: LocalizedStringKey

    var body: some View {
        HStack(spacing: 14) {
            IconTile(mark: .symbol(mark), colour: colour)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                Text(isFine ? fine : off).font(.subheadline).foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
            Image(systemName: isFine ? "checkmark" : "exclamationmark.triangle.fill")
                .foregroundStyle(isFine ? .good : .caution).accessibilityHidden(true)
        }
        .accessibilityElement(children: .combine)
    }
}
