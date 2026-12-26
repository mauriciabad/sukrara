// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// Its places on the screens, each a function or list of `Places` written here: rows of Settings, what the search finds, cards of home, steps of
// the first start, pages for `-page`. Example: `static func settings(_ model: AppModel) -> [SettingsRow] { [SettingsRow("history", …)] }`.

/// History and past alerts: on the screens.
enum HistoryPlaces: Places {
    static var finds: [SettingsPage: [LocalizedStringResource]] {
        [
            .files: [.history("Reset All Settings")],
            .alerts: [.history("Last 24 Hours"), .history("Sensor Ended")],
            .sensor: [
                .history("Add Sensor End to Calendar"), .history("Countdown Starts"), .history("Your Night"),
                .history("Sensor end reminders"),
            ],
        ]
    }

    /// Under the log, as on Android and in the Mac's panel: for the doctor's visit nobody looks in Settings.
    static func home(_ model: AppModel, now: Date) -> [HomeCard] {
        guard model.glucose.history != nil, !model.readings.isEmpty, let desk = model.fileDesk else { return [] }
        return [
            HomeCard("report", .afterLog) {
                NavigationLink {
                    ReportView(desk: desk)
                } label: {
                    Label {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Glucose Report")
                            Text("1 to 90 days, to share or print").font(.subheadline).foregroundStyle(.secondary)
                        }
                    } icon: {
                        Image(systemName: "doc.text").foregroundStyle(.tint)
                    }
                }
            }
        ]
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            [
                "careLinkFile": AnyView(NavigationStack { CareLinkFileView() }),
                "tidepoolImport": AnyView(NavigationStack { TidepoolImportView() }),
                "tandemImport": AnyView(NavigationStack { TandemImportView() }),
                "pastAlerts": AnyView(
                    NavigationStack { if let past = model.doors.history.pastAlerts { PastAlertsView(past: past) } }),
                // with the switch on, as after iOS's yes
                "calendarOn": AnyView(
                    NavigationStack { SensorEndView() }
                        .task { _ = await model.doors.history.sensorCalendar?.turn(on: true) }),
            ]
        }
    #endif
}
