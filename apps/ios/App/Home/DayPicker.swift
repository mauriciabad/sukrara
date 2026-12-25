// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// The calendar behind the day's name on home's graph: a day that is tapped is seen at once, also the one that is marked.
///
/// The picker of several days, though only one is taken: the picker of one says nothing when its own day is tapped, and
/// takes another by itself when only the month is turned.
struct DayPicker: View {
    /// The first and the last day with something to see.
    private let days: Range<Date>
    private let choose: (Date) -> Void
    @State private var marked: Set<DateComponents>
    @Environment(\.dismiss) private var dismiss
    @Environment(\.calendar) private var calendar

    init(day: Date, from: Date, to: Date, choose: @escaping (Date) -> Void) {
        let calendar = Calendar.current
        let last = calendar.dateInterval(of: .day, for: to)?.end ?? to
        days = min(from, to)..<last
        marked = [calendar.dateComponents([.calendar, .era, .year, .month, .day], from: day)]
        self.choose = choose
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                MultiDatePicker("Day", selection: $marked, in: days).labelsHidden().padding(.horizontal)
            }
            .scrollBounceBehavior(.basedOnSize)
            .navigationTitle("Choose a Day")
            .toolbarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button(role: .cancel) { dismiss() } }
            }
        }
        .presentationDetents([.medium, .large])
        .onChange(of: marked) { old, new in
            guard let day = old.symmetricDifference(new).first.flatMap(calendar.date(from:)) else { return }
            choose(day)
            dismiss()
        }
    }
}
