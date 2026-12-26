// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI
import UIKit

/// The calendar behind the day's name on home's graph: a day that is tapped is seen at once, also the one that is marked.
struct DayPicker: View {
    let day: Date
    /// The first and the last day with something to see.
    let from: Date
    let to: Date
    let choose: (Date) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                DayCalendar(day: day, from: min(from, to), to: to) {
                    choose($0)
                    dismiss()
                }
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
    }
}

/// iOS's own calendar, and not `DatePicker`, which has it inside: that one says nothing when its marked day is tapped, and
/// takes another by itself when only the month is turned. `MultiDatePicker` opens at this month, wherever its day is.
private struct DayCalendar: UIViewRepresentable {
    let day: Date
    let from: Date
    let to: Date
    let choose: (Date) -> Void

    func makeCoordinator() -> Hand { Hand(day, choose) }

    func makeUIView(context: Context) -> UICalendarView {
        let view = UICalendarView()
        view.calendar = .current
        view.availableDateRange = DateInterval(start: from, end: to)
        let marked = Calendar.current.dateComponents([.era, .year, .month, .day], from: min(max(day, from), to))
        let selection = UICalendarSelectionSingleDate(delegate: context.coordinator)
        selection.setSelected(marked, animated: false)
        view.selectionBehavior = selection
        view.visibleDateComponents = marked
        return view
    }

    func updateUIView(_ view: UICalendarView, context: Context) {}

    final class Hand: NSObject, UICalendarSelectionSingleDateDelegate {
        private let marked: Date
        private let choose: (Date) -> Void

        init(_ marked: Date, _ choose: @escaping (Date) -> Void) { (self.marked, self.choose) = (marked, choose) }

        /// nil = the marked one, which can be let go of: only so its tap is told.
        func dateSelection(_ selection: UICalendarSelectionSingleDate, canSelectDate date: DateComponents?) -> Bool {
            true
        }

        func dateSelection(_ selection: UICalendarSelectionSingleDate, didSelectDate date: DateComponents?) {
            choose(date.flatMap(Calendar.current.date(from:)) ?? marked)
        }
    }
}
