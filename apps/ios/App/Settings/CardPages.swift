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

/// A page about the card: the person's own on top, as it is drawn on home, then its settings. The settings are the
/// wearer's while theirs apply, except the unit.
private struct CardPage<Rows: View>: View {
    let title: LocalizedStringKey
    @ViewBuilder let rows: (Bindable<LookDraft>, Greyed?) -> Rows
    @Environment(AppModel.self) private var model
    @State private var draft: LookDraft?

    var body: some View {
        EveryMinute { now in
            List {
                if !model.readings.isEmpty {
                    Section {
                        CardView(data: model.card(at: now), look: (draft?.look ?? model.look), actions: []) { _ in nil }
                            .allowsHitTesting(false)
                            .listRowInsets(EdgeInsets(top: 12, leading: 8, bottom: 8, trailing: 8))
                            .listRowBackground(Color.page)
                    }
                }
                if let draft {
                    rows(Bindable(draft), .unless(!model.alerts.mirroring, "Comes from their phone"))
                }
            }
        }
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { if draft == nil { draft = LookDraft(model) } }
        .problemAlert(
            Binding {
                draft?.problem
            } set: {
                draft?.problem = $0
            })
    }
}

/// Settings › Readings: the unit, and where each range of the card begins.
struct ReadingsView: View {
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        CardPage(title: "Readings") { draft, theirs in
            Section { UnitRow(problem: $problem) }
                .problemAlert($problem)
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
    var body: some View {
        CardPage(title: "Graph") { draft, theirs in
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
                Toggle("Sensor Time Left", isOn: config.sensorTime).greyed(theirs)
            }
        }
    }

    private func hours(_ spec: NumberSpec, _ now: Int) -> [Int] { Set(spec.presets.map { Int($0) } + [now]).sorted() }
}

/// Settings › Metrics: what stands beside the glucose.
struct MetricsView: View {
    var body: some View {
        CardPage(title: "Metrics") { draft, theirs in
            let config = draft.look.config
            Section {
                Picker("Metrics Shown", selection: config.metricsShown) {
                    ForEach(0...3, id: \.self) { count in  // settings-ok: an enum's four values
                        if count == 0 { Text("None").tag(0) } else { Text(verbatim: "\(count)").tag(count) }
                    }
                }
                .greyed(theirs)
                Toggle(isOn: config.lastOn) {
                    Text("Last Treatment")
                    Text("Its time and amount, for a while after it")
                }
                .greyed(theirs)
                Toggle(isOn: config.ringMarks) {
                    Text("Rewards")
                    Text("A laurel, flowers or a crown for time in range")
                }
                .greyed(theirs)
            } footer: {
                if let theirs { Text(theirs.reason) } else { Text("As many as fit beside the glucose.") }
            }
        }
    }
}
