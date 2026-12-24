// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// A day of the log.
struct LogDay: Identifiable, Equatable {
    /// Its start.
    let id: Date
    var entries: [Treatment]

    /// `treatments` (newest first) by day, newest first.
    static func days(_ treatments: [Treatment], calendar: Calendar = .current) -> [LogDay] {
        var days: [LogDay] = []
        for entry in treatments {
            let day = calendar.startOfDay(for: Date(timeIntervalSince1970: TimeInterval(entry.t)))
            if days.last?.id == day {
                days[days.count - 1].entries.append(entry)
            } else {
                days.append(LogDay(id: day, entries: [entry]))
            }
        }
        return days
    }
}

/// *Log*: every treatment, by day.
struct LogView: View {
    @Environment(AppModel.self) private var model
    @State private var job: TreatmentJob?
    @Namespace private var plus

    var body: some View {
        let now = model.now
        let days = LogDay.days(model.treatments)
        List {
            if model.change != nil {
                Section { UndoLine() }
            }
            ForEach(days) { day in
                Section {
                    ForEach(day.entries) { entry in
                        LogRow(entry: entry, now: now, showsAge: false, edit: { job = .edit(entry) })
                    }
                } header: {
                    Text(verbatim: Words.day(day.id, now: now))
                }
            }
        }
        .overlay {
            if days.isEmpty {
                ContentUnavailableView(
                    "Nothing Logged", systemImage: "list.bullet",
                    description: Text("Insulin, carbs and notes you add show here."))
            }
        }
        .scrollEdgeEffectStyle(.soft, for: .bottom)
        .navigationTitle("Log")
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            if model.canLog {
                ToolbarSpacer(.flexible, placement: .bottomBar)
                ToolbarItem(placement: .bottomBar) {
                    Button("Add Treatment", systemImage: "plus") { job = .add(focus: nil) }
                        .buttonStyle(.glassProminent)
                        .tint(.prominent)
                }
            }
        }
        .sheet(item: $job) { TreatmentEditor(job: $0) }
    }
}
