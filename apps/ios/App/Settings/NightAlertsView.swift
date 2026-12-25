// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// Settings › Alerts › Night Alerts, read in the evening: from when to when, what rings then and how, and what keeps quiet
/// by itself. With them off the night is as the day, and the page says so.
struct NightAlertsView: View {
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model

    var body: some View {
        let night = draft.rules.night
        let theirs = Greyed.unless(
            !model.alerts.settingsFromThem,
            model.followed.whose == .yours ? "Comes from your other phone" : "Comes from their phone")
        let allOff = Greyed.unless(draft.rules.on, "Needs Alerts on")
        List {
            Section {
                Toggle(
                    isOn: Binding {
                        night.on
                    } set: {
                        var rules = draft.rules
                        rules.turnNight(on: $0)
                        draft.change(to: rules, by: .night)
                    }
                ) {
                    Text("Night Alerts")
                    if let until = model.alerts.nightUntil { Text("On now · until \(Clock.time(until))") }
                }
                .asksFirst(draft, at: .night)
                .greyed(allOff ?? theirs)
                let greyed = allOff ?? theirs ?? .bySwitch(night.on)
                TimeRow(title: "Starts", at: \.from, control: .nightStart, draft: draft, greyed: greyed)
                TimeRow(title: "Ends", at: \.to, control: .nightEnd, draft: draft, greyed: greyed)
            } footer: {
                if let why = allOff ?? theirs {
                    Text(why.reason)
                } else if night.on, night.isNever {
                    Text("They end when they start, so they never apply. Change one of the two.").foregroundStyle(.low)
                } else {
                    Text("Levels, repeats and alarms of their own for the hours you sleep.")
                }
            }
            Section {
                ForEach(AlertKind.asListed, id: \.self) { kind in
                    NavigationLink(value: night.applies ? AlertsPage.atNight(kind) : .byDay(kind)) {
                        NightRowLabel(
                            kind: kind, rules: draft.rules, unit: model.look.unit, alarmsAllowed: alarmsAllowed)
                    }
                    .greyed(allOff)
                }
            } header: {
                Text("What Rings at Night")
            } footer: {
                VStack(alignment: .leading, spacing: 6) {
                    if alarmsMissing {
                        Text("Alarms aren't allowed for Sukrara, so none of these rings like one.").foregroundStyle(
                            .low)
                    }
                    if !night.applies { Text("The same as by day, while Night Alerts are off.") }
                    Text(
                        "An alarm rings in silent mode and Focus too, until you stop it. A notification sounds once, and silent mode or a Focus like Sleep keeps it quiet."
                    )
                }
            }
            AutomaticMuteRows(title: "What Stays Quiet", rules: draft.rules, footer: "The same by day and at night.")
            // the one night there is (Android's page says it too): this iPhone's own hours, on or off
            if model.source.readsSensor {
                Section {
                    NavigationLink("Sensor End") { SensorEndView() }
                } footer: {
                    Text(
                        "Its reminders go by the same hours, also while Night Alerts are off: “Sensor ended” waits until they are over."
                    )
                }
            }
        }
        .navigationTitle("Night Alerts")
        .navigationBarTitleDisplayMode(.inline)
        .changesAlerts(draft)
    }

    /// An alert should ring like an alarm at night, and iOS lets none.
    private var alarmsMissing: Bool {
        model.phone.isKnown && !alarmsAllowed
            && AlertKind.allCases.contains { draft.rules.reach($0, atNight: true, alarmsAllowed: true) == .alarm }
    }

    /// Never asked for, iOS lets none ring either.
    private var alarmsAllowed: Bool { model.phone.alarms == .allowed }
}

/// When the night begins or ends. iOS draws a picker that is off as one that is on: greyed, its time is only read.
///
/// The time is chosen when the wheel is closed, and what it makes quieter is asked then. So the wheel has a popover of its own:
/// `DatePicker`'s compact one doesn't tell when it is closed, and what is tapped to close it answers too.
private struct TimeRow: View {
    let title: LocalizedStringKey
    let at: WritableKeyPath<NightSettings, Int>
    let control: AlertControl
    let draft: AlertsDraft
    let greyed: Greyed?
    @State private var isOpen = false

    var body: some View {
        let time = Words.time(ofDay: draft.rules.night[keyPath: at])
        Group {
            if let greyed {
                LabeledContent(title) { Text(verbatim: time) }.greyed(greyed)
            } else {
                row(time)
            }
        }
        .onChange(of: isOpen) { if !isOpen { draft.closeWheel() } }
        // greyed while it was open, it is gone
        .onChange(of: greyed == nil) { isOpen = false }
        // somebody turns it and puts the iPhone away: iOS may end the app before it is closed. A row of a list isn't drawn anew in
        // the background, so `scenePhase` says nothing here
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didEnterBackgroundNotification)) { _ in
            draft.closeWheel()
        }
    }

    private func row(_ time: String) -> some View {
        LabeledContent(title) {
            Button {
                isOpen = true
            } label: {
                Text(verbatim: time).foregroundStyle(isOpen ? AnyShapeStyle(.tint) : AnyShapeStyle(.primary))
            }
            .buttonStyle(.bordered)
            .buttonBorderShape(.capsule)
            .monospacedDigit()
            // under the time, which goes along with the wheel
            .popover(isPresented: $isOpen, arrowEdge: .top) {
                DatePicker(
                    title, selection: draft.turned(by: control).night[dynamicMember: at].timeOfDay,
                    displayedComponents: .hourAndMinute
                )
                .datePickerStyle(.wheel)
                .labelsHidden()
                .padding(.horizontal)
                .presentationCompactAdaptation(.popover)
            }
        }
        .asksFirst(draft, at: control, isHere: !isOpen)
    }
}

/// "Low · Below 70 mg/dL · every 5 min", and at the right how it comes: *Alarm*, *Notification*, *Off*.
private struct NightRowLabel: View {
    let kind: AlertKind
    let rules: AlertSettings
    let unit: GlucoseUnit
    let alarmsAllowed: Bool

    var body: some View {
        Label {
            NightLines(name: Words.alert(kind), kind: kind, rules: rules, unit: unit, alarmsAllowed: alarmsAllowed)
        } icon: {
            IconTile(mark: kind.mark, colour: kind.tile)
        }
    }
}

/// What one alert does at night: from which level and how often, and at the right how it comes.
struct NightLines: View {
    let name: String
    let kind: AlertKind
    let rules: AlertSettings
    let unit: GlucoseUnit
    let alarmsAllowed: Bool

    var body: some View {
        let rule = rules.night.applies ? rules.night[kind] : rules[kind]
        let reach = rules.reach(kind, atNight: true, alarmsAllowed: alarmsAllowed)
        VStack(alignment: .leading, spacing: 2) {
            // beside the name alone: beside both lines it fits in some rows and not in others
            LabeledContent {
                Text(verbatim: Words.reach(reach))
            } label: {
                Text(verbatim: name)
            }
            if reach != .off {
                Text(
                    verbatim: "\(Words.level(kind, rule.threshold, unit)) · \(Words.repeats(short: rule.repeatMin))"
                )
                .font(.subheadline).foregroundStyle(.secondary)
            }
        }
    }
}

extension AlertKind {
    /// As Settings › Alerts lists them: the levels from the top down, the trend, the readings.
    static let asListed: [AlertKind] = [
        .extremelyHigh, .veryHigh, .high, .low, .veryLow, .risingFast, .fallingFast, .noData,
    ]
}

extension Binding<Int> {
    /// Minutes after midnight, as iOS's time picker wants them.
    var timeOfDay: Binding<Date> {
        Binding<Date> {
            // a day without a change of the clock, where every minute exists
            let day = DateComponents(year: 2026, month: 1, day: 15, hour: wrappedValue / 60, minute: wrappedValue % 60)
            return Calendar.current.date(from: day) ?? .now
        } set: { time in
            let at = Calendar.current.dateComponents([.hour, .minute], from: time)
            wrappedValue = (at.hour ?? 0) * 60 + (at.minute ?? 0)
        }
    }
}
