// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Graph (Android's Graph page, the same rows in the same order): the preview, the ranges in use with the way to Readings
/// and the time shown; what stands under the graph, the treatments last; the time left beside it; the column and its crown; the
/// lines across it. A part opens its page, where the widgets can have their own (docs/38). What needs a pump is greyed
/// without one, and everything mirrored while the settings come from the wearer.
struct GraphPane: View {
    @Bindable var model: SettingsModel

    var body: some View {
        PagedPane(model: model) {
            Form {
                PreviewSection { SettingsPreview(model: model, example: .card(pump: model.sendsIob)) }
                SettingsFromSection(model: model)
                GraphBasicsSection(model: model)
                UnderGraphSection(model: model)
                TimeLeftSection(model: model)
                BesideGraphSection(model: model)
                GraphLinesSection(model: model)
                ResetSection(
                    L10n.t("Reset Graph Settings…"),
                    why: model.mirrored ?? .unless(model.graphChanged, L10n.t("Nothing to reset"))
                ) { model.confirmingResetAll = true }
            }
            .formStyle(.grouped)
        }
        .confirmationDialog(L10n.t("Reset the graph settings?"), isPresented: $model.confirmingResetAll) {
            Button(L10n.t("Reset"), role: .destructive) { model.resetGraph() }
            Button(L10n.t("Cancel"), role: .cancel) {}
        } message: {
            Text(
                L10n.t(
                    "What shows under and beside the graph, its lines, time shown and treatments go back to their defaults. Your ranges and metrics stay."
                ))
        }
    }
}

/// The last thing in a pane: its reset, asked first.
struct ResetSection: View {
    let label: String
    let why: Greyed?
    let reset: () -> Void

    init(_ label: String, why: Greyed?, reset: @escaping () -> Void) {
        self.label = label
        self.why = why
        self.reset = reset
    }

    var body: some View {
        Section {
        } footer: {
            HStack {
                Spacer()
                Button(label, role: .destructive, action: reset).greyedText(why)  // red stays red under .disabled
            }
        }
    }
}

extension SettingsModel {
    /// A mirrored value of the card's settings, as a control's binding.
    func graphValue<V>(_ path: WritableKeyPath<GraphConfig, V>) -> Binding<V> {
        Binding(get: { self.graph[keyPath: path] }, set: { v in self.updateGraph { $0[keyPath: path] = v } })
    }

    func numberValue(_ n: MacSettings.Number) -> Binding<Double> {
        Binding(get: { self.number(n) }, set: { self.setNumber($0, n) })
    }
}

private struct GraphBasicsSection: View {
    let model: SettingsModel

    var body: some View {
        let hours = model.graph.hours
        let own = model.placeHours(.widget)
        Section {
            // the ranges live in Readings (they colour more than the graph); here, the one in use and the way there
            PageRow(
                L10n.t("Ranges"),
                L10n.t("\(ReadingsPane.targetText(model.graph.bands, unit: model.unit)) · in Readings")
            ) { model.pane = .readings }
            PageRow(
                SettingsPage.timeShown.title,
                [
                    L10n.t("The last \(Self.word(hours))"),
                    PlaceSummary.line(menuBar: hours, widgets: own > 0 ? Int(own) : nil, word: Self.word),
                ].compactMap { $0 }.joined(separator: " · "),
                spokenValue: NumberSettingRow.spoken(SettingsSpec.graphHours, Double(hours))
            ) { model.open(.timeShown) }
        } header: {
            GroupHeader(L10n.t("Glucose graph"))
        }
    }

    private static func word(_ h: Int) -> String { NumberSettingRow.word(SettingsSpec.graphHours, Double(h)) }
}

/// A part of the graph in the pane: what it is, whether it shows (and on the widgets, where they differ), its page.
private struct PartRow: View {
    let model: SettingsModel
    let part: GraphPart
    var needs: Greyed? = nil
    var says = true

    var body: some View {
        let on = model.shows(part)
        PageRow(
            title: part.rowTitle,
            detail: [
                part.detail,
                PlaceSummary.line(menuBar: on, widgets: model.widgetsShow(part), word: ReadOnlyValue.onOff),
            ]
            .compactMap { $0 }.joined(separator: " · "),
            value: ReadOnlyValue.onOff(on), greyed: needs, says: says
        ) {
            model.open(.part(part))
        } picture: {
            part.picture(model.graph)
        }
    }
}

private struct UnderGraphSection: View {
    let model: SettingsModel

    var body: some View {
        let needs = model.pumpNeeds
        Section {
            // only these two are about a pump: each says so
            PartRow(model: model, part: .iob, needs: needs)
            PartRow(model: model, part: .line, needs: needs)
            PageRow(SettingsPage.treatments.title, L10n.t("Their mark, amount and time")) { model.open(.treatments) }
        } header: {
            GroupHeader(L10n.t("Under the graph"))
        }
    }
}

private struct TimeLeftSection: View {
    let model: SettingsModel

    var body: some View {
        Section {
            PartRow(model: model, part: .sensor)
            PartRow(model: model, part: .set, needs: model.pumpNeeds)
            PartRow(model: model, part: .reservoir, needs: model.pumpNeeds)
            PartRow(model: model, part: .battery, needs: model.pumpNeeds)
        } header: {
            GroupHeader(L10n.t("Time left"))
        }
    }
}

private struct BesideGraphSection: View {
    let model: SettingsModel

    var body: some View {
        Section {
            SwitchRow(
                L10n.t("Time in range"), L10n.t("A column with each range's share"), isOn: model.graphValue(\.side),
                greyed: model.mirrored, says: false)
            SwitchRow(
                L10n.t("Crown at \(Percent.text(100))"), L10n.t("On the column, when all of it is in range"),
                isOn: model.graphValue(\.columnCrown), greyed: model.mirrored ?? .bySwitch(model.graph.side),
                says: false)
        } header: {
            GroupHeader(L10n.t("Beside the graph"))
        }
    }
}

/// "90%" / "90 %": a percentage as the language writes it (a literal % in a catalog key would be read as a format).
enum Percent {
    static func text(_ n: Int) -> String { L10n.locale.identifier.hasPrefix("es") ? "\(n)\u{00A0}%" : "\(n)%" }
}

private struct GraphLinesSection: View {
    let model: SettingsModel

    var body: some View {
        let lines = model.graph.lines, max = SettingsSpec.line.maxItems
        Section {
            ForEach(lines, id: \.self) { l in
                LabeledContent(glucose(l)) {
                    Button(role: .destructive) {
                        withAnimation(.snappy) { model.removeLine(l) }
                    } label: {
                        Image(systemName: "minus.circle")
                    }
                    .buttonStyle(.borderless)
                    .help(L10n.t("Remove this line"))
                    .accessibilityLabel(L10n.t("Remove the line at \(glucose(l))"))
                    .greyed(model.mirrored)
                }
            }
            AddLineRow(
                existing: lines,
                greyed: model.mirrored ?? .unless(lines.count < max, L10n.t("Remove a line to add another"))
            ) { v in withAnimation(.snappy) { model.addLine(v) } }
            NumberSettingRow(
                label: L10n.t("Vertical lines"), detail: L10n.t("Further apart when they don't fit"),
                format: MacSettings.gridHours.format, value: model.numberValue(MacSettings.gridHours),
                readOnly: !model.editable, source: model.mirrorSource)
        } header: {
            GroupHeader(L10n.t("Lines across the graph"))
        }
    }

    /// "100 mg/dL" / "5.5 mmol/L": a glucose level in the person's unit.
    private func glucose(_ mgdl: Int) -> String {
        "\(model.unit.format(mgdl)) \(model.unit.symbol)"  // card-ok: a setting's level (a line), not a reading
    }
}

/// *Line*: the one number input with the line format, and Add.
private struct AddLineRow: View {
    /// The lines already there: adding one of them again does nothing, so Add is dimmed.
    let existing: [Int]
    let greyed: Greyed?
    let add: (Double) -> Void
    @State private var value = SettingsSpec.line.default

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            NumberSettingRow(
                label: L10n.t("Line"),
                detail: L10n.t("Dashed, at the glucose you choose · up to \(String(SettingsSpec.line.maxItems))"),
                format: SettingsSpec.line, value: $value, greyed: greyed)
            Button(L10n.t("Add")) { add(value) }
                .greyed(greyed ?? .unless(!existing.contains(Int(value)), L10n.t("That line is already there")))
        }
    }
}

/// Where the pane's settings come from outside Custom (everything mirrored below it is greyed), with the ways to change
/// that.
struct SettingsFromSection: View {
    @Bindable var model: SettingsModel

    var body: some View {
        if !model.editable {
            Section {
                LabeledContent(L10n.t("Settings from"), value: SettingsFromPicker.name(model.settingsFrom, model))
            } footer: {
                HStack(alignment: .firstTextBaseline) {
                    Text(model.inUse + " " + L10n.t("To change these on this Mac, choose This Mac's own."))
                        .formFooter()
                    Spacer()
                    Button(L10n.t("Use my own settings")) { model.useOwn() }
                    Button(L10n.t("Change…")) { model.pane = .general }
                }
            }
        }
    }
}
