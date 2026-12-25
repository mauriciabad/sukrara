// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The calendar behind the day's name on home's graph: a day that is tapped is seen at once.
struct DayPicker: View {
    @State var day: Date
    /// The first and the last day with something to see.
    let from: Date
    let to: Date
    let choose: (Date) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                DatePicker("Day", selection: $day, in: min(from, to)...to, displayedComponents: .date)
                    .datePickerStyle(.graphical)
                    .labelsHidden()
                    .padding(.horizontal)
            }
            .scrollBounceBehavior(.basedOnSize)
            .navigationTitle("Choose a Day")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
            }
        }
        .presentationDetents([.medium, .large])
        .takesFiles()
        .onChange(of: day) {
            choose($1)
            dismiss()
        }
    }
}
