// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// Settings › Sensor › Sensor End: when this iPhone reminds of the end of the sensor it reads, how often of one that has ended, and
/// when the card counts its last hours.
struct SensorEndView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    /// What was picked, until it is kept.
    @State private var draft: SensorEndSettings?
    @State private var problem: Problem?
    @State private var editing: Edited?
    /// Just deleted: offered back for some seconds.
    @State private var deleted: SensorEndSettings.Reminder?

    private struct Edited: Identifiable {
        /// nil = a new one.
        var before: SensorEndSettings.Reminder?
        var id: String { before.map { "\($0)" } ?? "new" }
    }

    var body: some View {
        let quiet = Greyed.unless(
            model.phone.notifications != .denied, "Needs notifications allowed for Sukrara",
            fix: .init(label: "Open Settings") {
                if let url = URL(string: UIApplication.openNotificationSettingsURLString) { openURL(url) }
            })
        let isFull = Greyed.unless(
            now.reminders.count < SensorEndSettings.most, "\(SensorEndSettings.most) reminders at most")
        List {
            Section {
                LabeledContent {
                    Text(verbatim: ends)
                } label: {
                    Text(.history("This Sensor"))
                }
            }
            Section {
                if now.reminders.isEmpty { Text("No reminders").foregroundStyle(.secondary) }
                ForEach(now.reminders, id: \.self) { reminder in
                    Button {
                        editing = Edited(before: reminder)
                    } label: {
                        LabeledContent {
                            if reminder.hours == nil {
                                Text(verbatim: Self.time(reminder.minute))
                            } else if case .comes(let at) = SensorEndPlan.fate(
                                of: reminder, model.sensor, now: model.now)
                            {
                                Text(verbatim: Self.moment(at))
                            }
                        } label: {
                            Text(Self.day(reminder)).foregroundStyle(Color.primary)
                        }
                    }
                    .greyedWhole(quiet)
                }
                .onDelete { gone in if let i = gone.first { delete(now.reminders[i]) } }
                Button("Add Reminder", systemImage: "plus") { editing = Edited() }.greyedWhole(quiet ?? isFull)
            } header: {
                Text("Reminders")
            } footer: {
                Text("Reminders that would come after the end are skipped.")
            }
            Section {
                Toggle(
                    isOn: Binding {
                        now.evening
                    } set: { on in
                        set { $0.evening = on }
                    }
                ) {
                    Text("Remind the Evening Before")
                    Text("For an end during the night, at \(Self.time(evening))")
                }
                .greyed(quiet)
                NavigationLink {
                    YourNight(model: model)
                } label: {
                    LabeledContent {
                        let night = model.alerts.rules.night
                        Text(verbatim: "\(Self.time(night.from)) – \(Self.time(night.to))")
                    } label: {
                        Text(.history("Your Night"))
                    }
                }
            } header: {
                Text("Night")
            } footer: {
                Text(.history("The hours of Night Alerts, also while those are off."))
            }
            CountdownSection()
            Section {
                Picker(
                    "Remind Again",
                    selection: Binding {
                        now.endedRepeatHours
                    } set: { h in
                        set { $0.endedRepeatHours = h }
                    }
                ) {
                    ForEach(repeats, id: \.self) { hours in
                        if hours == 0 {
                            Text("Never").tag(0)
                        } else {
                            Text("Every \(Durations.text(hours * 60))").tag(hours)
                        }
                    }
                }
                .greyed(quiet)
            } header: {
                Text("After the End")
            } footer: {
                Text("“Sensor ended” comes back until you start a new one, never in your night.")
            }
            SensorCalendarSection()
        }
        .navigationTitle("Sensor End")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $editing) { edited in
            ReminderEditor(before: edited.before, others: now.reminders.filter { $0 != edited.before }) { new in
                if let new {
                    set { $0.set(now.reminders.filter { $0 != edited.before } + [new]) }
                } else if let before = edited.before {
                    delete(before)
                }
            }
        }
        .safeAreaBar(edge: .bottom) {
            if let deleted {
                UndoneBar(text: Text(.history("Reminder Deleted"))) {
                    set { $0.set(now.reminders + [deleted]) }
                    withAnimation { self.deleted = nil }
                }
            }
        }
        .task(id: deleted) {
            try? await Task.sleep(for: .seconds(8))
            if !Task.isCancelled { withAnimation { deleted = nil } }
        }
        .problemAlert($problem)
    }

    private var now: SensorEndSettings { draft ?? model.sensorEnd }

    private func set(_ change: (inout SensorEndSettings) -> Void) {
        var new = now
        change(&new)
        guard new != now else { return }
        draft = new
        Task {
            problem = await model.set(sensorEnd: new)
            // a newer pick waits for its own answer
            if draft == new { draft = nil }
        }
    }

    /// Two hours before the night begins (`SensorEndPlan`).
    private var evening: Int { (model.alerts.rules.night.from + 1440 - 120) % 1440 }

    /// 0 = never, and every number of hours it can be.
    private var repeats: [Int] { [0] + Array(1...Int(SettingsSpec.endedRepeatHours.max)) }

    /// When the sensor that is on ends, or why nobody can say.
    private var ends: String {
        guard model.followed.whose == .yours, let sensor = model.sensor, sensor.end.isFinite else {
            return String(localized: .history("No sensor yet"))
        }
        let at = Date(timeIntervalSince1970: sensor.endedAt ?? sensor.end)
        return sensor.endedAt == nil && at > model.now
            ? String(localized: .history("Ends \(Self.moment(at))"))
            : String(localized: .history("Ended \(Self.moment(at))"))
    }

    private func delete(_ reminder: SensorEndSettings.Reminder) {
        set { $0.set(now.reminders.filter { $0 != reminder }) }
        withAnimation { deleted = reminder }
    }

    /// "Wed 30 Dec, 14:30".
    static func moment(_ at: Date) -> String {
        at.formatted(.dateTime.weekday().day().month()) + ", " + Clock.time(at)
    }

    static func day(_ reminder: SensorEndSettings.Reminder) -> LocalizedStringKey {
        if let hours = reminder.hours { return "\(hours) hours before the end" }
        return reminder.days == 0 ? "On the end day" : "\(reminder.days) days before"
    }

    static func time(_ minute: Int) -> String {
        Clock.minuteOfDay(minute)
    }
}

/// Night Alerts, whose hours are the night here too.
private struct YourNight: View {
    @State private var draft: AlertsDraft

    init(model: AppModel) { draft = AlertsDraft(model) }

    var body: some View { NightAlertsView(draft: draft).alertsPages(draft).changesAlerts(draft) }
}

/// *Countdown Starts* (`sensor.countdownHours`): from when on the card's sensor mark is a ring that runs out.
private struct CountdownSection: View {
    @Environment(AppModel.self) private var model
    @State private var draft: LookDraft?

    var body: some View {
        let theirs = Greyed.unless(!model.alerts.mirroring, "Comes from their phone")
        Section {
            if let draft {
                @Bindable var draft = draft
                Picker(selection: $draft.look.config.countdownHours) {
                    ForEach(1...Int(SettingsSpec.countdownHours.max), id: \.self) { hours in
                        Text("\(hours) hours before the end").tag(hours)
                    }
                } label: {
                    Text(.history("Countdown Starts"))
                }
                .greyed(theirs)
            }
        } header: {
            Text(.history("Beside the Graph"))
        } footer: {
            if let theirs {
                Text(theirs.reason)
            } else {
                Text(.history("The sensor's days left turn into a ring that runs out, wherever they show."))
            }
        }
        .onAppear { if draft == nil { draft = LookDraft(model) } }
        .problemAlert(Binding(get: { draft?.problem }, set: { draft?.problem = $0 }))
    }
}

/// One reminder: a day and its time, or so many hours before the end, and when that is for the sensor that is on.
private struct ReminderEditor: View {
    let before: SensorEndSettings.Reminder?
    let others: [SensorEndSettings.Reminder]
    /// nil = it goes.
    let keep: (SensorEndSettings.Reminder?) -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var isByHours: Bool
    @State private var days: Int
    @State private var time: Date
    @State private var hours: Int
    /// Pressed ✓ with one that is there already.
    @State private var refusals = 0

    init(
        before: SensorEndSettings.Reminder?, others: [SensorEndSettings.Reminder],
        keep: @escaping (SensorEndSettings.Reminder?) -> Void
    ) {
        (self.before, self.others, self.keep) = (before, others, keep)
        let minute = before.flatMap { $0.hours == nil ? $0.minute : nil } ?? SensorEndSettings.Reminder.nine
        isByHours = before?.hours != nil
        days = before?.days ?? Int(SettingsSpec.reminderDays.default)
        hours = before?.hours ?? Int(SettingsSpec.reminderHours.default)
        time = Calendar.current.date(bySettingHour: minute / 60, minute: minute % 60, second: 0, of: .now) ?? .now
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("When", selection: $isByHours) {
                        Text("Days Before").tag(false)
                        Text("Hours Before").tag(true)
                    }
                    .pickerStyle(.segmented)
                    if isByHours {
                        Picker("Hours Before", selection: $hours) {
                            ForEach(1...Int(SettingsSpec.reminderHours.max), id: \.self) { hours in
                                Text("\(hours) hours before the end").tag(hours)
                            }
                        }
                        .pickerStyle(.wheel)
                    } else {
                        Stepper(value: $days, in: 0...Int(SettingsSpec.reminderDays.max)) {
                            Text(SensorEndView.day(.init(days: days)))
                        }
                        DatePicker("Time", selection: $time, displayedComponents: .hourAndMinute)
                    }
                } footer: {
                    if isTwice {
                        Text(.history("You have this reminder already.")).foregroundStyle(.low)
                    } else {
                        switch SensorEndPlan.fate(of: reminder, model.sensor, now: model.now) {
                        case .comes(let at): Text(.history("Next: \(SensorEndView.moment(at))"))
                        case .passed: Text(.history("Past for this sensor: it comes from the next one on."))
                        case nil: EmptyView()
                        }
                    }
                }
                if before != nil {
                    Section {
                        Button("Delete Reminder", role: .destructive) {
                            keep(nil)
                            dismiss()
                        }
                    }
                }
            }
            .navigationTitle("Reminder")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    // never dimmed: the line under it says what is wrong
                    Button(role: .confirm) {
                        if isTwice { return refusals += 1 }
                        keep(reminder)
                        dismiss()
                    }
                    .tint(.prominent)
                }
            }
        }
        .sensoryFeedback(.error, trigger: refusals)
        .sensoryFeedback(.selection, trigger: isByHours)
        .presentationDetents([.medium, .large])
        .takesFiles()
    }

    private var isTwice: Bool { others.contains(reminder) }

    private var reminder: SensorEndSettings.Reminder {
        if isByHours { return .init(hours: hours) }
        let at = Calendar.current.dateComponents([.hour, .minute], from: time)
        return .init(days: days, minute: (at.hour ?? 0) * 60 + (at.minute ?? 0))
    }
}
