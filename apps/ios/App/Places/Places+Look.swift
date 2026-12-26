// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// What the card shows: on the screens. Its pages are inside Readings, Metrics and Sensor, where the search finds them.
enum LookPlaces: Places {
    static let finds: [SettingsPage: [LocalizedStringResource]] = [
        .readings: [.look("Trend Arrow")],
        .metrics: [
            "Metrics Shown", .look("Metrics Order"), .look("Pump Status"), "Last Treatment",
            .look("Time in Range Ring"),
            .look("Reset Metrics…"),
        ],
        .graph: [
            .look("Pump on the Graph"), .look("Active Insulin Graph"), .look("Pump Status Line"),
            .look("Set Time Left"), .look("Reservoir"), .look("Pump Battery"), .look("Active Insulin Shape"),
        ],
        .sensor: [.look("Choose Sensor")],
    ]

    #if DEBUG
        static func pictures(_ model: AppModel) -> [String: AnyView] {
            [
                "pumpGraph": AnyView(NavigationStack { PumpGraphPage() }),
                "statusLine": AnyView(NavigationStack { StatusLinePage() }),
                "insulinShape": AnyView(NavigationStack { InsulinShapePage() }),
            ]
        }
    #endif
}
