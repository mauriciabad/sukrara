// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// Settings › Sensor › Sensor End: when this iPhone reminds of the end of the sensor it reads, and how often of one that
/// has ended.
struct SensorEndView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    /// What was picked, until it is kept.
    @State private var draft: SensorEndSettings?
    @State private var problem: Problem?
    @State private var editing: Edited?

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
                if now.reminders.isEmpty { Text("No reminders").foregroundStyle(.secondary) }
                ForEach(now.reminders, id: \.self) { reminder in
                    Button {
                        editing = Edited(before: reminder)
                    } label: {
                        LabeledContent {
                            if reminder.hours == nil { Text(verbatim: Self.time(reminder.minute)) }
                        } label: {
                            Text(Self.day(reminder)).foregroundStyle(Color.primary)
                        }
                    }
                    .greyed(quiet)
                }
                .onDelete { gone in
                    set { $0.set(now.reminders.enumerated().filter { !gone.contains($0.offset) }.map(\.element)) }
                }
                Button("Add Reminder", systemImage: "plus") { editing = Edited() }.greyed(quiet ?? isFull)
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
            } header: {
                Text("Night")
            }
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
            ReminderEditor(before: edited.before) { new in
                set { $0.set(now.reminders.filter { $0 != edited.before } + [new].compactMap(\.self)) }
            }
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

    /// The presets, and the one in force when it is another.
    private var repeats: [Int] {
        let presets = SettingsSpec.endedRepeatHours.presets.map { Int($0) }
        return presets.contains(now.endedRepeatHours) ? presets : (presets + [now.endedRepeatHours]).sorted()
    }

    static func day(_ reminder: SensorEndSettings.Reminder) -> LocalizedStringKey {
        if let hours = reminder.hours { return "\(hours) hours before the end" }
        return reminder.days == 0 ? "On the end day" : "\(reminder.days) days before"
    }

    static func time(_ minute: Int) -> String {
        Clock.minuteOfDay(minute)
    }
}

/// One reminder: a day and its time, or so many hours before the end.
private struct ReminderEditor: View {
    let before: SensorEndSettings.Reminder?
    /// nil = it goes.
    let keep: (SensorEndSettings.Reminder?) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var isByHours: Bool
    @State private var days: Int
    @State private var time: Date
    @State private var hours: Int

    init(before: SensorEndSettings.Reminder?, keep: @escaping (SensorEndSettings.Reminder?) -> Void) {
        self.before = before
        self.keep = keep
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
                        Stepper(value: $hours, in: 1...Int(SettingsSpec.reminderHours.max)) {
                            Text("\(hours) hours before the end")
                        }
                    } else {
                        Stepper(value: $days, in: 0...Int(SettingsSpec.reminderDays.max)) {
                            Text(SensorEndView.day(.init(days: days)))
                        }
                        DatePicker("Time", selection: $time, displayedComponents: .hourAndMinute)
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
                    Button(role: .confirm) {
                        keep(reminder)
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .takesFiles()
    }

    private var reminder: SensorEndSettings.Reminder {
        if isByHours { return .init(hours: hours) }
        let at = Calendar.current.dateComponents([.hour, .minute], from: time)
        return .init(days: days, minute: (at.hour ?? 0) * 60 + (at.minute ?? 0))
    }
}
