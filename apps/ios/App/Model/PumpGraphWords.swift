// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph

/// What the pages of the pump on the graph call their choices, and what the settings file's list says of them.
enum PumpGraphWords {
    static func name(_ shape: PumpShapeKind) -> String { shape == .drop ? L10n.t("Drop") : L10n.t("Cookie") }

    /// What the reservoir's (`.insulin`) or the battery's time left says.
    static func name(_ format: BadgeFormat, of part: PartKind) -> String {
        switch (format, part == .insulin) {
        case (.both, true): L10n.t("Insulin and time left")
        case (.both, false): L10n.t("Charge and time left")
        case (.timeFirst, true): L10n.t("Time left and insulin")
        case (.timeFirst, false): L10n.t("Time left and charge")
        case (.units, true): L10n.t("Insulin")
        case (.units, false): L10n.t("Charge")
        case (.time, _): L10n.t("Time left")
        }
    }

    static func units(_ amount: Double) -> String { PumpAmount.units(amount, locale: L10n.numbers) }

    /// An insulin rate to the cent: "1.14u/h".
    static func rate(_ perHour: Double) -> String {
        decimal(perHour, 2) + "u/h"
    }

    static func times(_ factor: Double) -> String {
        decimal(factor, 1) + " ×"
    }

    /// With the separator the card writes: `formatted` forgets the number format chosen in iOS's Settings.
    private static func decimal(_ number: Double, _ places: Int) -> String {
        number.formatted(
            .number.precision(.fractionLength(0...places)).grouping(.never).locale(Locale(identifier: "en_US_POSIX"))
        )
        .replacing(".", with: L10n.numbers.decimalSeparator ?? ".")
    }

    /// Days, never "168 h".
    static func days(_ count: Double) -> String {
        let count = Int(count.rounded())
        return String(localized: count == 1 ? .look("1 day") : .look("\(count) days"))
    }

    /// A number of the shape's scale or of its rate (`LookPump`) as its page shows it.
    static func number(_ id: String, _ config: GraphConfig) -> String {
        let pump = config.pump
        return switch id {
        case "pump.rateWindow": Durations.text(pump.windowMin)
        case "pump.colourTimes": times(pump.scale.colourTimes)
        case "pump.colourDays": days(Double(pump.scale.colourDays))
        case "pump.colourExtra": units(pump.scale.colourExtra)
        case "pump.tipTimes": times(pump.scale.tipTimes)
        case "pump.tipDays": days(Double(pump.scale.tipDays))
        case "pump.tipExtra": rate(pump.scale.tipExtra)
        default: ""
        }
    }

    /// "On", or what the reservoir's or battery's time left says; "Off".
    static func row(_ config: GraphConfig) -> String {
        let parts: [(Bool, String)] = [
            (config.iobGraph, L10n.t("Active Insulin Graph")), (config.pumpLine, L10n.t("Pump Status Line")),
            (config.setTime, L10n.t("Infusion Set")), (config.reservoir, L10n.t("Reservoir")),
            (config.battery, L10n.t("Pump Battery")),
        ]
        let on = parts.filter(\.0).map(\.1)
        if on.isEmpty { return String(localized: .look("Nothing of it")) }
        return on.count == parts.count
            ? String(localized: .look("Active insulin, status line, set, reservoir and battery"))
            : on.formatted(.list(type: .and).locale(L10n.numbers))
    }
}
