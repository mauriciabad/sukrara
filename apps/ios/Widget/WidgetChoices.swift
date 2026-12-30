// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppIntents
import SukraraGraph
import WidgetKit

/// What a person chose for one widget with *Edit Widget* (Android's *Widget settings*, schema `widget.overrides`): iOS keeps it
/// with the widget and forgets it with it. Each says *Same as the App* until it is changed. A widget's page has only what its size
/// has room for.
nonisolated protocol WidgetChoices: WidgetConfigurationIntent {
    var place: PlaceOverrides { get }
    var ground: GroundChoice { get }
}

struct GlucoseAndGraphChoices: WidgetConfigurationIntent, WidgetChoices {
    static let title: LocalizedStringResource = "Glucose and graph"
    static let description = IntentDescription("Your glucose, its trend, time in range and the last hours.")

    @Parameter(title: "Time Shown", default: .same) var hours: HoursChoice
    @Parameter(title: "Metrics", default: .same) var metrics: MetricsChoice
    @Parameter(title: "Number in the Rings", default: .same) var rings: RingsChoice
    @Parameter(title: "Time in Range Beside the Graph", default: .same) var side: SwitchChoice
    @Parameter(title: "Sensor Time Left", default: .same) var sensor: SwitchChoice
    @Parameter(title: "Appearance", default: .automatic) var ground: GroundChoice

    static var parameterSummary: some ParameterSummary {
        When(widgetFamily: .equalTo, .accessoryRectangular) {
            Summary {
                \.$hours
            }
        } otherwise: {
            Summary {
                \.$hours
                \.$metrics
                \.$rings
                \.$side
                \.$sensor
                \.$ground
            }
        }
    }

    var place: PlaceOverrides {
        PlaceOverrides(
            hours: hours.hours, slots: metrics.count, ringRange: rings.range, side: side.isOn, sensor: sensor.isOn)
    }
}

struct GlucoseOnlyChoices: WidgetConfigurationIntent, WidgetChoices {
    static let title: LocalizedStringResource = "Glucose only"
    static let description = IntentDescription("Your glucose, its trend and time in range.")

    @Parameter(title: "Metrics", default: .same) var metrics: MetricsChoice
    @Parameter(title: "Number in the Rings", default: .same) var rings: RingsChoice
    @Parameter(title: "Appearance", default: .automatic) var ground: GroundChoice

    static var parameterSummary: some ParameterSummary {
        When(widgetFamily: .oneOf, [.accessoryCircular, .accessoryInline]) {
            Summary()
        } otherwise: {
            When(widgetFamily: .equalTo, .accessoryRectangular) {
                Summary {
                    \.$metrics
                    \.$rings
                }
            } otherwise: {
                Summary {
                    \.$metrics
                    \.$rings
                    \.$ground
                }
            }
        }
    }

    var place: PlaceOverrides { PlaceOverrides(slots: metrics.count, ringRange: rings.range) }
}

struct GraphOnlyChoices: WidgetConfigurationIntent, WidgetChoices {
    static let title: LocalizedStringResource = "Graph only"
    static let description = IntentDescription("The last hours, without your glucose value.")

    @Parameter(title: "Time Shown", default: .same) var hours: HoursChoice
    @Parameter(title: "Time in Range Beside the Graph", default: .same) var side: SwitchChoice
    @Parameter(title: "Sensor Time Left", default: .same) var sensor: SwitchChoice
    @Parameter(title: "Appearance", default: .automatic) var ground: GroundChoice

    static var parameterSummary: some ParameterSummary {
        When(widgetFamily: .equalTo, .accessoryRectangular) {
            Summary {
                \.$hours
                \.$side
            }
        } otherwise: {
            Summary {
                \.$hours
                \.$side
                \.$sensor
                \.$ground
            }
        }
    }

    var place: PlaceOverrides { PlaceOverrides(hours: hours.hours, side: side.isOn, sensor: sensor.isOn) }
}

/// *Time Shown*: the schema's presets (`placeHours`).
nonisolated enum HoursChoice: String, AppEnum {
    case same, three, six, twelve, day

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Time Shown"
    static let caseDisplayRepresentations: [HoursChoice: DisplayRepresentation] = [
        .same: "Same as the App", .three: "3 h", .six: "6 h", .twelve: "12 h", .day: "24 h",
    ]

    var hours: Int? {
        switch self {
        case .same: nil
        case .three: 3
        case .six: 6
        case .twelve: 12
        case .day: 24
        }
    }
}

/// *Metrics*: how many beside the glucose at most.
nonisolated enum MetricsChoice: String, AppEnum {
    case same, zero, one, two, three

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Metrics"
    static let caseDisplayRepresentations: [MetricsChoice: DisplayRepresentation] = [
        .same: "Same as the App", .zero: "None", .one: "Only 1", .two: "Up to 2", .three: "Up to 3",
    ]

    var count: Int? {
        switch self {
        case .same: nil
        case .zero: 0
        case .one: 1
        case .two: 2
        case .three: 3
        }
    }
}

/// *Number in the Rings*: the share in range, or in the narrower very good range.
nonisolated enum RingsChoice: String, AppEnum {
    case same, inRange, tight

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Number in the Rings"
    static let caseDisplayRepresentations: [RingsChoice: DisplayRepresentation] = [
        .same: "Same as the App", .inRange: "In range", .tight: "Very good",
    ]

    var range: TirRange? {
        switch self {
        case .same: nil
        case .inRange: .inRange
        case .tight: .tight
        }
    }
}

nonisolated enum SwitchChoice: String, AppEnum {
    case same, on, off

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Shown"
    static let caseDisplayRepresentations: [SwitchChoice: DisplayRepresentation] = [
        .same: "Same as the App", .on: "On", .off: "Off",
    ]

    var isOn: Bool? { self == .same ? nil : self == .on }
}

/// *Appearance*, where the widget has its own ground: on a tinted or clear Home Screen iOS's colours count.
nonisolated enum GroundChoice: String, AppEnum {
    case automatic, sukrara, light, dark

    static let typeDisplayRepresentation: TypeDisplayRepresentation = "Appearance"
    static let caseDisplayRepresentations: [GroundChoice: DisplayRepresentation] = [
        .automatic: "iOS", .sukrara: "Sukrara", .light: "Sukrara Light", .dark: "Sukrara Dark",
    ]

    var isDark: Bool? {
        switch self {
        case .automatic, .sukrara: nil
        case .light: false
        case .dark: true
        }
    }
}
