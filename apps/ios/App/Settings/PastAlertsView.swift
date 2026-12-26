// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SwiftUI

/// Settings › Alerts › Last 24 Hours: the row, with how many there were.
struct PastAlertsRow: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if let past = model.pastAlerts {
            Section {
                NavigationLink {
                    PastAlertsView(past: past)
                } label: {
                    LabeledContent {
                        Text(verbatim: PastAlertWords.summary(past.lately(at: model.now)))
                    } label: {
                        Label {
                            Text("Last 24 Hours", tableName: "History")
                        } icon: {
                            IconTile(mark: .symbol("clock.arrow.circlepath"), colour: .tileGrey)
                        }
                    }
                }
            }
        }
    }
}

/// What alerted on this iPhone in the last day and what was done about it, by day, the newest first. Only to read: what is
/// muted now has its way out on home.
struct PastAlertsView: View {
    let past: PastAlerts
    @Environment(AppModel.self) private var model

    var body: some View {
        // a line leaves after a day without anything new coming
        TimelineView(.everyMinute) { now in
            let days = Dictionary(grouping: past.lately(at: now.date)) { Calendar.current.startOfDay(for: $0.at) }
            List {
                ForEach(days.keys.sorted(by: >), id: \.self) { day in
                    Section {
                        ForEach(Array((days[day] ?? []).enumerated()), id: \.offset) { PastAlertLine(note: $1) }
                    } header: {
                        Text(verbatim: Words.day(day, now: now.date))
                    }
                }
            }
            .overlay {
                if days.isEmpty {
                    ContentUnavailableView {
                        Label {
                            Text("No Alerts", tableName: "History")
                        } icon: {
                            Image(systemName: "bell")
                        }
                    } description: {
                        Text("Nothing alerted on this iPhone in the last 24 hours.", tableName: "History")
                    }
                }
            }
        }
        .navigationTitle(Text("Last 24 Hours", tableName: "History"))
        .navigationBarTitleDisplayMode(.inline)
    }
}

private struct PastAlertLine: View {
    let note: AlertNote
    @Environment(AppModel.self) private var model

    var body: some View {
        LabeledContent {
            Text(verbatim: Clock.time(note.at)).monospacedDigit()
        } label: {
            Label {
                Text(verbatim: PastAlertWords.line(note, model.look.unit, model.followed))
            } icon: {
                switch note.what {
                case .fired, .escalated:
                    if let kind = note.kind { IconTile(mark: kind.mark, colour: kind.tile) }
                case .muted, .allMuted: Image(systemName: "bell.slash").foregroundStyle(.secondary)
                case .unmuted, .allUnmuted, .allBack, .remindAsUsual:
                    Image(systemName: "bell").foregroundStyle(.secondary)
                case .remindLess: Image(systemName: "bell.badge.slash").foregroundStyle(.secondary)
                case .cleared, .back, .answered: Image(systemName: "checkmark").foregroundStyle(.secondary)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}
