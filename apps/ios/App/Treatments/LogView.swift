// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// *Log*: every treatment, by day.
struct LogView: View {
    @Environment(AppModel.self) private var model
    @State private var job: TreatmentJob?
    @Namespace private var plus

    var body: some View {
        let days = PumpLogRow.days(PumpLogRow.rows(model.treatments, model.pump))
        EveryMinute { now in
            List {
                ForEach(days, id: \.id) { day in
                    Section {
                        ForEach(day.rows) { row in
                            if case .entry(let entry) = row {
                                LogRow(entry: entry, now: now, showsAge: false, edit: { job = .edit(entry) })
                            } else {
                                PumpAddedRow(row: row)
                            }
                        }
                    } header: {
                        Text(verbatim: Words.day(day.id, now: now))
                    }
                }
            }
        }
        // in sight wherever the list is, and for as long as the page is open
        .undoBar(model.change, seconds: nil)
        .overlay {
            if days.isEmpty, model.isLogOnItsWay {
                ContentUnavailableView(
                    "What was logged may not all have arrived yet", systemImage: "list.bullet")
            } else if days.isEmpty {
                ContentUnavailableView(
                    "Nothing Logged", systemImage: "list.bullet",
                    description: Text("Insulin, carbs and notes you add show here."))
            }
        }
        .scrollEdgeEffectStyle(.soft, for: .bottom)
        .navigationTitle("Log")
        .navigationBarTitleDisplayMode(.large)
        .toolbar {
            ToolbarSpacer(.flexible, placement: .bottomBar)
            ToolbarItem(placement: .bottomBar) {
                AddTreatmentButton(why: Greyed(model.logLock)) { job = .add(focus: nil) }
            }
        }
        .sheet(item: $job) { TreatmentSheet(job: $0) }
    }
}
