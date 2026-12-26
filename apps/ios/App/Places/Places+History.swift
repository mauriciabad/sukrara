// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

// Its places on the screens, each a function or list of `Places` written here: rows of Settings, what the search finds, cards of home, steps of
// the first start, pages for `-page`. Example: `static func settings(_ model: AppModel) -> [SettingsRow] { [SettingsRow("history", …)] }`.

/// History and past alerts: on the screens.
enum HistoryPlaces: Places {
    static var finds: [SettingsPage: [LocalizedStringResource]] {
        [.alerts: [.history("Last 24 Hours")], .sensor: [.history("Add Sensor End to Calendar")]]
    }

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            [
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
