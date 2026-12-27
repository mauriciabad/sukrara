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
    @State private var isOn = OutsideTheApp.shared.areActivitiesAllowed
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
                    LabeledContent("Live Activity") { Text(isOn ? .widgets("On") : .widgets("Off")) }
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
                        .widgets("While iPhone charges on its side, it fills the screen: your glucose beside your bed.")
                    )
                } header: {
                    Text(.widgets("StandBy"))
                }
                Section {
                    Text(
                        .widgets(
                            "In the car it's on CarPlay's Dashboard, with every reading: the glucose, its arrow, its time and the graph."
                        ))
                } header: {
                    Text(verbatim: "CarPlay")
                } footer: {
                    Text(
                        .widgets(
                            "Everyone in the car sees it. To hide it there, turn off Live Activities in Settings on the car's screen."
                        ))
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
            away = await OutsideTheApp.shared.activityStaysAway()
            isOn = OutsideTheApp.shared.areActivitiesAllowed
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
    @Environment(AppModel.self) private var model

    var body: some View {
        let place = $look.place
        Section {
            Picker(selection: place.hours) {
                same(Durations.text(ActivityCard.hours(look.config, PlaceOverrides()) * 60)).tag(Int?.none)
                ForEach(Set(ActivityCard.hours + [look.place.hours].compactMap(\.self)).sorted(), id: \.self) {
                    Text(verbatim: Durations.text($0 * 60)).tag(Int?.some($0))
                }
            } label: {
                Text(.widgets("Time Shown"))
            } currentValueLabel: {
                Text(verbatim: Durations.text(ActivityCard.hours(look.config, look.place) * 60))
            }
            Picker(selection: place.slots) {
                same(count(look.config.metricsShown)).tag(Int?.none)
                ForEach(0...3, id: \.self) { n in  // settings-ok: an enum's four values
                    Text(verbatim: count(n)).tag(Int?.some(n))
                }
            } label: {
                Text(.widgets("Metrics Shown"))
            } currentValueLabel: {
                Text(verbatim: count(look.place.slots ?? look.config.metricsShown))
            }
            Picker(selection: place.sensor) {
                same(word(look.config.sensorTime)).tag(Bool?.none)
                Text(verbatim: word(true)).tag(Bool?.some(true))
                Text(verbatim: word(false)).tag(Bool?.some(false))
            } label: {
                Text(.widgets("Sensor Time Left"))
            } currentValueLabel: {
                Text(verbatim: word(look.place.sensor ?? look.config.sensorTime))
            }
            part(.look("Set Time Left"), place.set, look.config.setTime).greyed(model.setNeeds)
            part(.look("Reservoir"), place.reservoir, look.config.reservoir).greyed(model.pumpNeeds)
            part(.look("Pump Battery"), place.battery, look.config.battery).greyed(model.pumpNeeds)
        } header: {
            Text(.widgets("What It Shows"))
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                if look.place.hours == nil, look.config.hours > ActivityCard.mostHours {
                    Text(
                        .widgets(
                            "The app shows \(Durations.text(look.config.hours * 60)). A Live Activity has room for \(Durations.text(ActivityCard.mostHours * 60)) at most."
                        ))
                }
                if let why = model.pumpNeeds {
                    Text(why.reason)
                } else if isCrowded {
                    Text(.look("Its bottom left has no room for all of these: what needs you soonest stays."))
                }
            }
        }
    }

    /// More times left than its graph has rows for: two, the sensor's first (`PumpDent`).
    private var isCrowded: Bool {
        let (app, here) = (look.config, look.place)
        let shown = [
            here.sensor ?? app.sensorTime, here.set ?? app.setTime, here.reservoir ?? app.reservoir,
            here.battery ?? app.battery,
        ]
        return shown.count { $0 } > 2
    }

    /// One of the pump's times left beside the graph: the app's, or on or off here.
    private func part(_ name: LocalizedStringResource, _ own: Binding<Bool?>, _ app: Bool) -> some View {
        Picker(selection: own) {
            same(word(app)).tag(Bool?.none)
            Text(verbatim: word(true)).tag(Bool?.some(true))
            Text(verbatim: word(false)).tag(Bool?.some(false))
        } label: {
            Text(name)
        } currentValueLabel: {
            Text(verbatim: word(own.wrappedValue ?? app))
        }
    }

    private func same(_ now: String) -> Text { Text(.widgets("Same as the App (\(now))")) }
    private func count(_ n: Int) -> String { n == 0 ? String(localized: .widgets("None")) : "\(n)" }
    private func word(_ on: Bool) -> String {
        on ? String(localized: .widgets("On")) : String(localized: .widgets("Off"))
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
                    } header: {
                        Text("Home Screen")
                    }
                }
                Section {
                    NumberedRow(number: 1, text: "Touch and hold an empty place on it")
                    NumberedRow(number: 2, text: "Tap Edit, then Add Widget")
                    NumberedRow(number: 3, text: "Look for Sukrara and choose a size")
                } header: {
                    if snapshot == nil { Text("Home Screen") }
                } footer: {
                    Text(.widgets("To choose what a widget shows, touch and hold it, then tap Edit Widget."))
                }
                if let snapshot {
                    Section {
                        WidgetBackgrounds(snapshot: snapshot, now: now)
                            .listRowInsets(EdgeInsets())
                            .listRowBackground(Color.clear)
                    } header: {
                        Text("Appearance")
                    } footer: {
                        Text(
                            "In Edit Widget, choose iOS or Sukrara under Appearance. When the Home Screen is tinted or clear, iOS chooses the colours."
                        )
                    }
                    Section {
                        LockWidgets(snapshot: snapshot, now: now)
                            .listRowInsets(EdgeInsets())
                            .listRowBackground(Color.clear)
                    } header: {
                        Text("Lock Screen")
                    }
                }
                Section {
                    NumberedRow(number: 1, text: "Touch and hold it, then tap Customize")
                    NumberedRow(number: 2, text: "Tap the place under the time")
                    NumberedRow(number: 3, text: "Choose Sukrara")
                } header: {
                    if snapshot == nil { Text("Lock Screen") }
                } footer: {
                    Text("iPhone lets a widget change only now and then. An old value is crossed out, with its time.")
                }
                Section {
                    NumberedRow(number: 1, text: .widgets("Lay iPhone on its side while it charges"))
                    NumberedRow(number: 2, text: .widgets("Swipe to the two widgets, then touch and hold one"))
                    NumberedRow(number: 3, text: .widgets("Tap + and choose Sukrara"))
                } header: {
                    Text(.widgets("StandBy"))
                }
                Section {
                    NumberedRow(number: 1, text: .widgets("In iPhone's Settings, tap General, CarPlay, then your car"))
                    NumberedRow(number: 2, text: .widgets("Tap Widgets, then Add Widgets"))
                    NumberedRow(number: 3, text: .widgets("Choose Sukrara"))
                } header: {
                    Text(verbatim: "CarPlay")
                } footer: {
                    Text(
                        .widgets(
                            "There and in StandBy the small widgets have less on them, to be read at a glance. Everyone in the car sees them. The Live Activity is in the car by itself, and newer."
                        ))
                }
            }
        }
        .navigationTitle("Widgets")
        .navigationBarTitleDisplayMode(.inline)
    }
}

extension GlucoseWidget {
    /// Its name where iOS lists the widgets.
    var name: LocalizedStringResource {
        switch self {
        case .both: .widgets("Glucose and graph")
        case .value: .widgets("Glucose only")
        case .graph: .widgets("Graph only")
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
                        .frame(width: 142, height: 142)
                        .padding(8)
                        .background(Color(uiColor: .systemBackground))
                        .clipShape(.rect(cornerRadius: 26))
                        Text(widget.name).font(.caption).foregroundStyle(.secondary)
                    }
                }
            }
        }
        .scrollIndicators(.hidden)
        .scrollClipDisabled()
    }
}

/// Preview the same live card on each available background, without a second settings store.
private struct WidgetBackgrounds: View {
    let snapshot: WidgetSnapshot
    let now: Date
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale

    var body: some View {
        ScrollView(.horizontal) {
            HStack(alignment: .top, spacing: 14) {
                tile("iOS", dark: scheme == .dark, system: true)
                tile("Sukrara", dark: scheme == .dark)
                tile("Sukrara Light", dark: false)
                tile("Sukrara Dark", dark: true)
            }
        }
        .scrollIndicators(.hidden)
    }

    private func tile(_ title: LocalizedStringKey, dark: Bool, system: Bool = false) -> some View {
        VStack(spacing: 6) {
            WidgetPicture(widget: .both, snapshot: snapshot, date: now, place: WidgetPlace(isDark: dark, scale: scale))
                .frame(width: 142, height: 142)
                .padding(8)
                .background(
                    system
                        ? Color(uiColor: .systemBackground) : Color(cgColor: GlucoseCard.widgetBackground(dark: dark))
                )
                .clipShape(.rect(cornerRadius: 26))
            Text(title).font(.caption).foregroundStyle(.secondary)
        }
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
