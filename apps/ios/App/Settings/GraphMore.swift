// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The rows of Settings › Graph that have a page of their own.
struct GraphMore: View {
    var body: some View {
        Section {
            NavigationLink {
                GraphLinesView()
            } label: {
                Text(.settings("Lines Across the Graph"))
                Text(.settings("At the values you choose"))
            }
            NavigationLink {
                GraphTreatmentsView()
            } label: {
                Text(.settings("Treatments"))
                Text(.settings("Their mark, amount and time"))
            }
        }
    }
}

/// Settings › Graph › Treatments: what each kind shows on the graph.
struct GraphTreatmentsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(title: Text(.settings("Treatments")), example: .card(pump: model.sendsIob, .marks)) { draft, theirs in
            let marks = draft.look.config.marks
            ForEach(MarkShow.kindIds, id: \.self) { kind in
                Section {
                    ForEach(MarkShow.partsOf(kind), id: \.self) { part in
                        Toggle(
                            isOn: Binding {
                                marks.wrappedValue.shows(kind, part)
                            } set: {
                                marks.wrappedValue = marks.wrappedValue.setting(kind, part, $0)
                            }
                        ) {
                            Text(Self.name(part: part))
                            if part == "line" { Text(.settings("Until its automatic mute ends")) }
                        }
                        .greyed(theirs)
                    }
                } header: {
                    Text(Self.name(kind: kind))
                } footer: {
                    if kind == MarkShow.kindIds.first, let theirs { Text(theirs.reason) }
                    if kind == MarkShow.kindIds.last {
                        Text(.settings("For every graph, the widgets' too. Treatments close together share one label."))
                    }
                }
            }
            Section {
                Button(.settings("Reset Treatments")) { withAnimation { marks.wrappedValue = .defaults } }
                    .greyed(theirs ?? .unless(marks.wrappedValue != .defaults, .settings("Nothing to reset")))
            }
        }
    }

    private static func name(kind: String) -> LocalizedStringResource {
        switch kind {
        case "rapid": .settings("Rapid Insulin")
        case "long": .settings("Long-Acting Insulin")
        case "carbs": .settings("Carbs")
        default: .settings("Notes")
        }
    }

    private static func name(part: String) -> LocalizedStringResource {
        switch part {
        case "point": .settings("Mark")
        case "line": .settings("Mute Line")
        case "amount": .settings("Amount")
        default: .settings("How Long Ago")
        }
    }
}

/// Settings › Graph › Lines Across the Graph: dashed lines at values of one's own.
struct GraphLinesView: View {
    @State private var adds = false
    @State private var typed = ""
    /// What was typed is no number a line can be at.
    @State private var refused: LocalizedStringResource?
    @Environment(AppModel.self) private var model

    private static let most = SettingsSpec.line.maxItems

    var body: some View {
        let unit = model.look.unit
        let range = LocalizedStringResource.settings(
            "From \(text(SettingsSpec.line.min)) to \(text(SettingsSpec.line.max)) \(unit.symbol)")
        LookPage(title: Text(.settings("Lines Across the Graph"))) { draft, theirs in
            let lines = draft.look.config.lines
            Section {
                ForEach(lines.wrappedValue.sorted(by: >), id: \.self) { line in
                    let value = "\(text(Double(line))) \(unit.symbol)"
                    LabeledContent {
                        Button(.settings("Remove the line at \(value)"), systemImage: "minus.circle.fill") {
                            withAnimation { lines.wrappedValue.removeAll { $0 == line } }
                        }
                        .labelStyle(.iconOnly).foregroundStyle(.low).buttonStyle(.borderless)
                    } label: {
                        Text(verbatim: value)
                    }
                    .greyed(theirs)
                }
                Button(.settings("Line"), systemImage: "plus") {
                    typed = ""
                    adds = true
                }
                .accessibilityLabel(Text(.settings("Add Line")))
                .greyed(
                    theirs
                        ?? .unless(
                            lines.wrappedValue.count < Self.most, .settings("Remove a line to add another")))
            } footer: {
                Text(
                    theirs?.reason
                        ?? .settings(
                            "Dashed, up to \(Self.most). They are only to look at: alerts have their own levels."))
            }
            .alert(Text(.settings("New Line")), isPresented: $adds) {
                TextField(text(SettingsSpec.line.default), text: $typed)
                    .keyboardType(unit == .mgdl ? .numberPad : .decimalPad)
                Button(.settings("Cancel"), role: .cancel) {}
                Button(.settings("Add")) {
                    guard let line = Self.line(typed, unit) else { return refused = range }
                    guard !lines.wrappedValue.contains(line) else {
                        return refused = .settings("That line is already there")
                    }
                    withAnimation { lines.wrappedValue.append(line) }
                }
            } message: {
                Text(range)
            }
            .alert(
                Text(.settings("No Line Added")),
                isPresented: Binding(get: { refused != nil }, set: { if !$0 { refused = nil } }), presenting: refused
            ) { _ in
                Button(.settings("OK")) {}
            } message: {
                Text($0)
            }
        }
    }

    /// A line's place as it is written, no reading.
    private func text(_ mgdl: Double) -> String { TypedLevel.text(SettingsSpec.line, model.look.unit, mgdl) }

    /// nil = no number, or none that a line can be at.
    private static func line(_ typed: String, _ unit: GlucoseUnit) -> Int? {
        let format = SettingsSpec.line
        return format.inUnit(unit).parse(typed).map { Int(format.stored($0, unit).rounded()) }
    }
}
