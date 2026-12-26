// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SukraraCore
import SukraraGraph
import SwiftUI
import UIKit
import WidgetKit

extension WidgetSnapshot {
    /// What the widgets and the Live Activity get now; nil = no readings yet.
    fileprivate init?(_ model: AppModel, _ look: LookFacts, at now: Date) {
        guard !model.readings.isEmpty else { return nil }
        self.init(
            writtenAt: now.timeIntervalSince1970, data: model.card(at: now), config: look.config, unit: look.unit,
            name: model.glucose.whose == .theirs ? model.glucose.name : nil)
        self = light()
    }
}

/// Settings › Live Activity: as it stands on the Lock Screen now, what it shows, how it comes back, and how it is turned off,
/// which only iOS can.
struct LiveActivityView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @Environment(\.scenePhase) private var phase
    @State private var isOn = ActivityAuthorizationInfo().areActivitiesEnabled
    @State private var away: Date?
    @State private var draft: LookDraft?

    var body: some View {
        EveryMinute { now in
            List {
                if let shown = picture(at: now) {
                    Section {
                        ActivityCardView(shown: shown, alertsGoOn: false)
                            .environment(\.colorScheme, .dark)
                            .foregroundStyle(.white)
                            .background(
                                Color(cgColor: GlucoseCard.widgetBackground(dark: true)), in: .rect(cornerRadius: 24)
                            )
                            .listRowInsets(EdgeInsets())
                            .listRowBackground(Color.clear)
                    }
                }
                if let draft { ActivityChoices(look: Bindable(draft).look) }
                Section {
                    LabeledContent("Live Activity") { Text(isOn ? "On" : "Off") }
                    Button("Open Settings") {
                        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
                    }
                } footer: {
                    Text("Turn it on or off under Live Activities. Alerts ring with or without it.")
                }
                if isOn, let away {
                    Section {
                        Text(
                            "It was swiped away. It comes back by itself after \(Clock.time(away)), when you open Sukrara."
                        )
                        Button("Show It Again") {
                            Task {
                                await OutsideTheApp.shared.bringActivityBack()
                                self.away = await OutsideTheApp.shared.activityStaysAway()
                            }
                        }
                    }
                }
                Section {
                    Text("Your glucose stays on the Lock Screen and in the Dynamic Island.")
                    Text(
                        "It starts when you open Sukrara. iPhone ends it after 8 hours: open Sukrara again to have it back."
                    )
                    Text("Swiped away, it stays away for 8 hours, or until you show it again here.")
                }
                Section {
                    Text(
                        "While iPhone charges on its side, it fills the screen: your glucose beside your bed.",
                        tableName: "Widgets")
                } header: {
                    Text("StandBy", tableName: "Widgets")
                }
                Section {
                    Text(
                        "In the car it's on CarPlay's Dashboard, with every reading: the glucose, its arrow, its time and the graph.",
                        tableName: "Widgets")
                } header: {
                    Text(verbatim: "CarPlay")
                } footer: {
                    Text(
                        "Everyone in the car sees it. To hide it there, turn off Live Activities in Settings on the car's screen.",
                        tableName: "Widgets")
                }
                WatchPlaceSection()
            }
        }
        .navigationTitle("Live Activity")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if draft == nil { draft = LookDraft(model) } }
        .problemAlert(
            Binding {
                draft?.problem
            } set: {
                draft?.problem = $0
            }
        )
        .task(id: phase) {
            isOn = ActivityAuthorizationInfo().areActivitiesEnabled
            away = await OutsideTheApp.shared.activityStaysAway()
        }
    }

    /// Packed as the real one is, so that it shows what fits.
    private func picture(at now: Date) -> ActivityLook? {
        let look = draft?.look ?? model.look
        guard let snapshot = WidgetSnapshot(model, look, at: now), let picture = ActivityPicture(snapshot.data),
            let card = ActivityCard.packed(snapshot, look.place)
        else { return nil }
        return ActivityLook(
            GlucoseActivity.ContentState(card: card, at: picture.at), isOld: picture.stale.map { $0 <= now } ?? false)
    }
}

/// What it shows otherwise than the app: this iPhone's own, also with the settings of who is followed.
private struct ActivityChoices: View {
    @Binding var look: LookFacts

    var body: some View {
        let place = $look.place
        Section {
            Picker(selection: place.hours) {
                same(Durations.text(ActivityCard.hours(look.config, PlaceOverrides()) * 60)).tag(Int?.none)
                ForEach(Set(ActivityCard.hours + [look.place.hours].compactMap(\.self)).sorted(), id: \.self) {
                    Text(verbatim: Durations.text($0 * 60)).tag(Int?.some($0))
                }
            } label: {
                Text("Time Shown", tableName: "Widgets")
            }
            Picker(selection: place.slots) {
                same(count(look.config.metricsShown)).tag(Int?.none)
                ForEach(0...3, id: \.self) { n in  // settings-ok: an enum's four values
                    Text(verbatim: count(n)).tag(Int?.some(n))
                }
            } label: {
                Text("Metrics Shown", tableName: "Widgets")
            }
            Picker(selection: place.sensor) {
                same(word(look.config.sensorTime)).tag(Bool?.none)
                Text(verbatim: word(true)).tag(Bool?.some(true))
                Text(verbatim: word(false)).tag(Bool?.some(false))
            } label: {
                Text("Sensor Time Left", tableName: "Widgets")
            }
        } header: {
            Text("What It Shows", tableName: "Widgets")
        } footer: {
            if look.place.hours == nil, look.config.hours > ActivityCard.mostHours {
                Text(
                    "The app shows \(Durations.text(look.config.hours * 60)). A Live Activity has room for \(Durations.text(ActivityCard.mostHours * 60)) at most.",
                    tableName: "Widgets")
            }
        }
    }

    private func same(_ now: String) -> Text { Text("Same as the App (\(now))", tableName: "Widgets") }
    private func count(_ n: Int) -> String { n == 0 ? String(localized: "None", table: "Widgets") : "\(n)" }
    private func word(_ on: Bool) -> String {
        on ? String(localized: "On", table: "Widgets") : String(localized: "Off", table: "Widgets")
    }
}

/// Settings › Widgets: each one as it looks with this person's glucose. No app can add its own, so the page says how, for every
/// place that takes one.
struct WidgetsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        EveryMinute { now in
            List {
                let snapshot = WidgetSnapshot(model, model.look, at: now)
                if let snapshot {
                    Section {
                        HomeWidgets(snapshot: snapshot, now: now)
                            .listRowInsets(EdgeInsets())
                            .listRowBackground(Color.clear)
                    }
                }
                Section {
                    NumberedRow(number: 1, text: "Touch and hold an empty place on it")
                    NumberedRow(number: 2, text: "Tap Edit, then Add Widget")
                    NumberedRow(number: 3, text: "Look for Sukrara and choose a size")
                } header: {
                    Text("Home Screen")
                } footer: {
                    Text(
                        "To choose what a widget shows, touch and hold it, then tap Edit Widget.", tableName: "Widgets")
                }
                if let snapshot {
                    Section {
                        LockWidgets(snapshot: snapshot, now: now)
                            .listRowInsets(EdgeInsets())
                            .listRowBackground(Color.clear)
                    }
                }
                Section {
                    NumberedRow(number: 1, text: "Touch and hold it, then tap Customize")
                    NumberedRow(number: 2, text: "Tap the place under the time")
                    NumberedRow(number: 3, text: "Choose Sukrara")
                } header: {
                    Text("Lock Screen")
                } footer: {
                    Text("iPhone lets a widget change only now and then. An old value is crossed out, with its time.")
                }
                Section {
                    NumberedRow(number: 1, text: "Lay iPhone on its side while it charges", table: "Widgets")
                    NumberedRow(number: 2, text: "Swipe to the two widgets, then touch and hold one", table: "Widgets")
                    NumberedRow(number: 3, text: "Tap + and choose Sukrara", table: "Widgets")
                } header: {
                    Text("StandBy", tableName: "Widgets")
                }
                Section {
                    NumberedRow(
                        number: 1, text: "In iPhone's Settings, tap General, CarPlay, then your car", table: "Widgets")
                    NumberedRow(number: 2, text: "Tap Widgets, then Add Widgets", table: "Widgets")
                    NumberedRow(number: 3, text: "Choose Sukrara", table: "Widgets")
                } header: {
                    Text(verbatim: "CarPlay")
                } footer: {
                    Text(
                        "There and in StandBy the small widgets have less on them, to be read at a glance. Everyone in the car sees them. The Live Activity is in the car by itself, and newer.",
                        tableName: "Widgets")
                }
            }
        }
        .navigationTitle("Widgets")
        .navigationBarTitleDisplayMode(.inline)
    }
}

extension GlucoseWidget {
    /// Its name where iOS lists the widgets.
    var name: LocalizedStringKey {
        switch self {
        case .both: "Glucose and graph"
        case .value: "Glucose only"
        case .graph: "Graph only"
        }
    }
}

/// The three widgets, small.
private struct HomeWidgets: View {
    let snapshot: WidgetSnapshot
    let now: Date
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale

    var body: some View {
        ScrollView(.horizontal) {
            HStack(alignment: .top, spacing: 14) {
                ForEach(GlucoseWidget.allCases, id: \.self) { widget in
                    VStack(spacing: 6) {
                        WidgetPicture(
                            widget: widget, snapshot: snapshot, date: now,
                            place: WidgetPlace(isDark: scheme == .dark, scale: scale)
                        )
                        .frame(width: 126, height: 126)
                        .padding(16)
                        .background(
                            Color(cgColor: GlucoseCard.widgetBackground(dark: scheme == .dark)),
                            in: .rect(cornerRadius: 26))
                        Text(widget.name, tableName: "Widgets").font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }
        .scrollIndicators(.hidden)
        .scrollClipDisabled()
    }
}

/// The Lock Screen's widgets: over the clock a line, under it the round one and the wide ones.
private struct LockWidgets: View {
    let snapshot: WidgetSnapshot
    let now: Date
    @Environment(\.displayScale) private var scale

    var body: some View {
        VStack(spacing: 14) {
            LineText(line: snapshot.line(at: now)).font(.headline)
            HStack(spacing: 16) {
                picture(.value, .accessoryCircular)
                    .frame(width: 66, height: 66)
                    .background(.white.opacity(0.18), in: .circle)
                picture(.both, .accessoryRectangular).frame(width: 146, height: 58)
            }
        }
        .foregroundStyle(.white)
        .frame(maxWidth: .infinity)
        .padding(.vertical, 18)
        .background(
            LinearGradient(colors: [.indigo, .teal], startPoint: .top, endPoint: .bottom), in: .rect(cornerRadius: 24)
        )
        .environment(\.colorScheme, .dark)
    }

    private func picture(_ widget: GlucoseWidget, _ family: WidgetFamily) -> some View {
        WidgetPicture(
            widget: widget, snapshot: snapshot, date: now,
            place: WidgetPlace(family: family, isOneInk: true, isDark: true, scale: scale))
    }
}
