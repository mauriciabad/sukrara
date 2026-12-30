// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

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
                Toggle("Alerts", isOn: draft.rules(by: .alerts).on).asksFirst(draft, at: .alerts)
            }
            // only another Sukrara sends its settings: somebody's account has none
            if model.source.isLinked {
                Section {
                    Picker("Settings From", selection: draft.rules(by: .source).source) {
                        Text(verbatim: Words.sentence(model.followed)).tag(AlertSource.wearer)
                        Text("This iPhone").tag(AlertSource.own)
                    }
                    .asksFirst(draft, at: .source)
                } footer: {
                    Text("Which levels and repeats this iPhone alerts with. Sounds are always its own.")
                }
            }
            AlertRows(title: "Levels", kinds: [.extremelyHigh, .veryHigh, .high, .low, .veryLow], rules: draft.rules)
            AlertRows(title: "Trend", kinds: [.risingFast, .fallingFast], rules: draft.rules)
            AlertRows(title: "Connection", kinds: [.noData], rules: draft.rules)
            SensorEndedSection(draft: draft)
            Section("Night") {
                NavigationLink(value: AlertsPage.night) {
                    LabeledContent {
                        Text(verbatim: Words.night(draft.rules.night, until: model.alerts.nightUntil))
                    } label: {
                        Label {
                            Text("Night Alerts")
                        } icon: {
                            IconTile(mark: .symbol("moon.fill"), colour: .tileNavy)
                        }
                    }
                }
            }
            NoAnswerRows(draft: draft)
            AutomaticMuteRows(title: "Automatic Mute", rules: draft.rules)
            PumpWearerRows()
            TheirPumpRow()
            Section("Sounds") {
                NavigationLink(value: AlertsPage.sound(nil)) {
                    LabeledContent("Sound Pack") { Text(verbatim: Words.sound(draft.rules.sounds.pack)) }
                }
                Toggle("Different Sound Each Time", isOn: $draft.rules.sounds.shuffle)
            }
            Section {
                NavigationLink {
                    FineTuningView(draft: draft)
                } label: {
                    TitleAndLine(
                        .settings("Fine-Tuning"), .settings("Waits near an alert level, and an alert's buttons"))
                }
            }
            PastAlertsRow()
        }
        .navigationTitle("Alerts")
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(for: AlertKind.self) { AlertView(kind: $0, draft: draft) }
        .alertsPages(draft)
        .changesAlerts(draft)
    }
}

/// The pages behind Settings › Alerts, beside each alert's own.
enum AlertsPage: Hashable {
    case night
    case atNight(AlertKind)
    case byDay(AlertKind)
    case mute(AutomaticMute)
    /// nil = the pack of every alert without a sound of its own.
    case sound(AlertKind?)
    case noAnswer
}

extension View {
    /// Where the rows of Settings › Alerts and of the night's page lead.
    func alertsPages(_ draft: AlertsDraft) -> some View {
        navigationDestination(for: AlertsPage.self) { page in
            switch page {
            case .night: NightAlertsView(draft: draft)
            case .atNight(let kind): AlertView(kind: kind, isNight: true, draft: draft)
            case .byDay(let kind): AlertView(kind: kind, draft: draft)
            case .mute(let mute): AutomaticMuteView(mute: mute, draft: draft)
            case .sound(let kind): SoundView(kind: kind, draft: draft)
            case .noAnswer: NoAnswerView(draft: draft)
            }
        }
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
    var tile: Color {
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
            if model.source.mustBeAsked {
                LateNote()
                LooksSection()
            } else if model.source.readsSensor {
                KeepOpenNote()
            }
            EarlyVersionSection(readsSensor: model.source.readsSensor)
            WatchSection()
            TryAlertSection(kind: .veryLow, isAlarm: true, rules: model.alerts.rules)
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
            Beside {
                IconTile(mark: .symbol(mark), colour: colour)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    Text(isFine ? fine : off).font(.subheadline).foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .alignmentGuide(.listRowSeparatorLeading) { $0[.leading] }
            }
            Image(systemName: isFine ? "checkmark" : "exclamationmark.triangle.fill")
                .foregroundStyle(isFine ? .good : .caution).accessibilityHidden(true)
        }
        .accessibilityElement(children: .combine)
    }
}
