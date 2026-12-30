// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Sensor, of a sensor that an account, a site or an app reads: when it started, how long it lasts and when it ends. What
/// its source doesn't say, the person can.
struct SensorLifeSection: View {
    @Environment(AppModel.self) private var model
    @State private var isPicking = false
    @State private var problem: Problem?

    var body: some View {
        let source = model.source
        let choices = model.doors.settings.sensor
        Section {
            LabeledContent {
                day(model.sensor?.start)
            } label: {
                Text("Started")
                if model.sensor != nil, choices.life(source, at: model.now)?.from == .manual {
                    Text(.settings("Set by you"))
                }
            }
            if SensorChoices.takesStart(source) {
                Button(choices.manualStart == nil ? .settings("Set Start") : .settings("Change Start")) {
                    isPicking = true
                }
            }
            if let kind = source.kind, let minutes = choices.wear(kind), let spec = kind.shared?.wear?.format {
                NavigationLink {
                    LengthPage(kind: kind, spec: spec, problem: $problem)
                } label: {
                    LabeledContent {
                        Text(Self.days(minutes))
                    } label: {
                        Text(.settings("Lasts"))
                    }
                }
            }
            LabeledContent(isOver ? "Ended" : "Ends") { day(model.sensor.map { $0.endedAt ?? $0.end }) }
        } footer: {
            if let kind = source.kind { Text(Self.saysNot(kind)) }
        }
        .sheet(isPresented: $isPicking) { StartPicker(source: source, choices: choices, problem: $problem) }
        .problemAlert($problem)
    }

    /// Its readings go on after the end that was counted: it is running, whatever the length says.
    private var isOver: Bool {
        guard let sensor = model.sensor else { return false }
        if sensor.endedAt != nil { return true }
        return sensor.end <= model.now.timeIntervalSince1970 && model.why.state == .sensorEnded
    }

    private func day(_ t: TimeInterval?) -> Text {
        t.map { Text(Date(timeIntervalSince1970: $0), format: .dateTime.weekday().day().month().hour().minute()) }
            ?? Text(.settings("Not known"))
    }

    static func days(_ minutes: Double) -> LocalizedStringResource { .settings("\(Int(minutes / 1440)) days") }

    private static func saysNot(_ kind: SourceKind) -> LocalizedStringResource {
        switch kind.shared?.life {
        case .full, nil: .settings("As their phone says.")
        case .none?: .settings("\(Words.name(kind)) doesn't say when a sensor started or how long it lasts.")
        case .start?: .settings("\(Words.name(kind)) says when it started, not how long it lasts.")
        case .maybeStart?: .settings("\(Words.name(kind)) says at most when it started, not how long it lasts.")
        case .maybeEnd?: .settings("\(Words.name(kind)) says at most when it ends.")
        }
    }
}

/// How long a sensor of this source lasts: the lengths there are, or any other where the source may have any sensor.
private struct LengthPage: View {
    let kind: SourceKind
    let spec: NumberSpec
    @Binding var problem: Problem?
    @Environment(AppModel.self) private var model

    var body: some View {
        let door = model.doors.settings
        List {
            NumberSection(
                title: "\(String(localized: .settings("Lasts")))", spec: spec,
                unitName: String(localized: .settings("days")),
                shown: { String(localized: SensorLifeSection.days($0)) },
                level: Binding {
                    door.sensor.wear(kind) ?? spec.default
                } set: { minutes in
                    Task {
                        problem = Problem.settings(await door.set(sensor: { $0.set(wear: minutes, for: kind) }))
                    }
                }, greyed: nil)
            Section {
            } footer: {
                Text(
                    .settings(
                        "It is written on the sensor's box. The time left, its reminders and “Sensor ended” go by it."))
            }
        }
        .navigationTitle(Text(.settings("Lasts")))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// When the sensor started: not later than now, and not so long ago that it would be over.
private struct StartPicker: View {
    let source: SourceFacts
    @Binding var problem: Problem?
    private let minutes: Double
    private let hasOne: Bool
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var start: Date

    init(source: SourceFacts, choices: SensorChoices, problem: Binding<Problem?>) {
        self.source = source
        _problem = problem
        minutes = source.kind.flatMap(choices.wear) ?? 0
        hasOne = choices.manualStart != nil
        // most often it was just put on
        _start = State(
            initialValue: choices.manualStart.map { Date(timeIntervalSince1970: TimeInterval($0)) } ?? .now)
    }

    var body: some View {
        let now = model.now
        let earliest = Date(
            timeIntervalSince1970: SensorLives.earliestStart(wearMin: minutes, now: now.timeIntervalSince1970))
        NavigationStack {
            Form {
                Section {
                    DatePicker(
                        "Started", selection: $start, in: earliest...max(earliest, now),
                        displayedComponents: [.date, .hourAndMinute])
                } footer: {
                    Text(
                        .settings(
                            "It ends \(start.addingTimeInterval(minutes * 60).formatted(.dateTime.weekday(.wide).day().month().hour().minute()))."
                        ))
                }
                if hasOne {
                    Section { Button(.settings("Remove Start"), role: .destructive) { keep(nil) } }
                }
            }
            .navigationTitle(Text(.settings("Sensor Start")))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) { keep(min(start, now)) }.tint(.prominent)
                }
            }
        }
        .presentationDetents([.medium, .large])
        .takesFiles()
    }

    private func keep(_ start: Date?) {
        dismiss()
        let door = model.doors.settings
        Task { problem = Problem.settings(await door.set(sensor: { $0.set(start: start) })) }
    }
}

/// *Treatments Both Ways*, of a Nightscout site.
struct BothWaysRow: View {
    let isOn: Bool
    @Binding var problem: Problem?
    @Environment(AppModel.self) private var model
    /// Shown at once, while it is being kept.
    @State private var picked: Bool?

    var body: some View {
        Toggle(
            isOn: Binding {
                picked ?? isOn
            } set: { new in
                picked = new
                Task {
                    problem = await model.set(nightscoutTreatments: new)
                    picked = nil
                }
            }
        ) {
            Text(.settings("Treatments Both Ways"))
            Text(
                picked ?? isOn
                    ? .settings("The site's show here, and what you log goes there")
                    : .settings("What you log stays on this iPhone, and the site's no longer come"))
        }
    }
}

extension AppModel {
    func set(nightscoutTreatments isOn: Bool) async -> Problem? {
        problem(.settings, await logic.accounts.set(nightscoutTreatments: isOn))
    }
}

extension Problem {
    /// What a setting couldn't be kept for; nil = it was.
    static func settings(_ answer: Answer) -> Problem? {
        if case .failure(let why) = answer { Problem(doing: .settings, why: why) } else { nil }
    }
}
