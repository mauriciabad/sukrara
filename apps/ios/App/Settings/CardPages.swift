// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SwiftUI

/// Changes how the values are shown: what was picked shows at once, and goes back when it couldn't be kept.
@Observable
final class LookDraft {
    private var draft: LookFacts?
    private let model: AppModel
    var problem: Problem?

    init(_ model: AppModel) { self.model = model }

    var look: LookFacts {
        get { draft ?? model.look }
        set {
            draft = newValue
            Task {
                problem = await model.set(look: newValue)
                // a newer pick waits for its own answer
                if draft == newValue { draft = nil }
            }
        }
    }
}

/// Settings › Readings: the unit, and where each range of the card begins.
struct ReadingsView: View {
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        LookPage(title: Text("Readings")) { draft, theirs in
            Section { UnitRow(problem: $problem) }
                .problemAlert($problem)
            Section { TrendArrowRow(look: draft.look.wrappedValue) }
            Section {
                ForEach(Edge.allCases, id: \.self) { edge in
                    let bands = draft.look.config.bands
                    Picker(selection: bands[dynamicMember: edge.path]) {
                        ForEach(edge.choices(bands.wrappedValue, model.look.unit), id: \.self) { choice in
                            Text(verbatim: Words.levelValue(edge.kind, Double(choice), model.look.unit)).tag(choice)
                        }
                    } label: {
                        Text(edge.name)
                    }
                    .greyed(theirs)
                }
            } header: {
                Text("Ranges")
            } footer: {
                if let theirs { Text(theirs.reason) } else { Text("For the colours. Alerts have their own levels.") }
            }
        }
    }

    /// Where a range begins (`Bands`).
    private enum Edge: CaseIterable {
        case extremelyHigh, veryHigh, high, tight, low, veryLow

        var name: LocalizedStringKey {
            switch self {
            case .extremelyHigh: "Extremely High From"
            case .veryHigh: "Very High From"
            case .high: "High From"
            case .tight: "Very Good Up To"
            case .low: "Low Below"
            case .veryLow: "Very Low Up To"
            }
        }

        var path: WritableKeyPath<Bands, Int> {
            switch self {
            case .extremelyHigh: \.extremelyHigh
            case .veryHigh: \.veryHigh
            case .high: \.high
            case .tight: \.tight
            case .low: \.low
            case .veryLow: \.veryLow
            }
        }

        /// Only for how a level is written.
        var kind: AlertKind { self == .low || self == .veryLow ? .low : .high }

        private var spec: NumberSpec {
            switch self {
            case .extremelyHigh: SettingsSpec.bandExtremelyHigh
            case .veryHigh: SettingsSpec.bandVeryHigh
            case .high: SettingsSpec.bandHigh
            case .tight: SettingsSpec.bandTight
            case .low: SettingsSpec.bandLow
            case .veryLow: SettingsSpec.bandVeryLow
            }
        }

        /// The unit's round numbers and the one in force, without those that would put the ranges in another order.
        func choices(_ bands: Bands, _ unit: GlucoseUnit) -> [Int] {
            let now = bands[keyPath: path]
            let round = spec.inUnit(unit).presets.map { Int(spec.stored($0, unit).rounded()) }
            return Set(round + [now]).filter { choice in
                var new = bands
                new[keyPath: path] = choice
                let edges = [new.veryLow, new.low, new.tight, new.high, new.veryHigh, new.extremelyHigh]
                return choice == now || zip(edges, edges.dropFirst()).allSatisfy { $0 < $1 }
            }.sorted()
        }
    }
}

/// Settings › Graph.
struct GraphView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(title: Text("Graph")) { draft, theirs in
            let config = draft.look.config
            Section {
                Picker("Time Shown", selection: config.hours) {
                    ForEach(hours(SettingsSpec.graphHours, config.wrappedValue.hours), id: \.self) { hours in
                        Text(verbatim: Durations.text(hours * 60)).tag(hours)
                    }
                }
                .greyed(theirs)
                Picker("Vertical Lines", selection: config.gridHours) {
                    ForEach(hours(SettingsSpec.gridHours, config.wrappedValue.gridHours), id: \.self) { hours in
                        if hours == 0 {
                            Text("Off").tag(0)
                        } else {
                            Text("Every \(Durations.text(hours * 60))").tag(hours)
                        }
                    }
                }
                .greyed(theirs)
            } footer: {
                if let theirs { Text(theirs.reason) }
            }
            Section {
                Toggle("Time in Range Beside the Graph", isOn: config.side).greyed(theirs)
                Toggle(isOn: config.columnCrown) {
                    Text(verbatim: L10n.t("Crown at \(Percent.text(100))"))
                    Text(verbatim: L10n.t("Beside the graph, when all its readings are in range"))
                }
                .greyed(theirs ?? .bySwitch(config.wrappedValue.side))
                Toggle("Sensor Time Left", isOn: config.sensorTime)
            }
            Section {
                PageRow(
                    title: String(localized: .look("Pump on the Graph")), line: PumpGraphWords.row(config.wrappedValue),
                    greyed: model.setNeeds
                ) {
                    PumpGraphPage()
                } picture: {
                }
            }
            GraphMore()
            Section { NavigationLink(destination: GuidePage()) { Text(verbatim: GuideText.title) } }
        }
    }

    private func hours(_ spec: NumberSpec, _ now: Int) -> [Int] { Set(spec.presets.map { Int($0) } + [now]).sorted() }
}
