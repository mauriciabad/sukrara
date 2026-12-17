// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Insulin Pump › Mode Names (#315; Android `ModeNamesPage`): what she calls the modes of her pump, one field
/// per kind the pump has; below, greyed, the modes of the other pumps Sukrara reads, each saying which pump has it. Without
/// a pump, one list, all greyed.
struct ModeNamesPage: View {
    @Bindable var model: SettingsModel

    var body: some View {
        let source = model.pumpState().source
        let needs = model.pumpNeeds
        let modes = source.map { PumpNamedMode.of($0, model: model.pumpModel) } ?? []
        SettingPage(model: model, page: .modeNames) {
            EmptyView()
        } sections: {
            ChoosePumpSection(model: model)
            if needs == nil {
                Section {
                    ForEach(Self.kinds(modes), id: \.self) { kind in own(kind, modes) }
                } footer: {
                    Text(
                        L10n.t("Empty, it keeps the pump's name.") + " "
                            + L10n.t("Sukrara shows your name instead of the pump's.") + " " + Self.loop
                    )
                    .formFooter()
                }
            }
            // a pump whose modes aren't known may have any of them: nothing is "another pump's"
            if needs != nil || !modes.isEmpty {
                Section {
                    ForEach(PumpNamedMode.allCases.filter { !modes.contains($0) }, id: \.self) { other($0) }
                } header: {
                    if needs == nil {
                        GroupHeader(L10n.t("On Other Pumps"), greyed: Greyed(reason: notHere(source)))
                    }
                } footer: {
                    if needs != nil { Text(Self.loop).formFooter() }
                }
            }
        }
    }

    /// With Loop and Trio there is nothing to name here.
    private static var loop: String {
        L10n.t("With Loop and Trio you already see the names you gave your presets there.")
    }

    private static func kinds(_ modes: [PumpNamedMode]) -> [OverrideKind] {
        modes.isEmpty ? PumpNamedMode.kinds : PumpNamedMode.kinds.filter { k in modes.contains { $0.kind == k } }
    }

    /// A kind as the pump calls its modes ("Activity, Hypo"); not known, what the kind does.
    private static func title(_ kind: OverrideKind, _ modes: [PumpNamedMode]) -> String {
        let own = modes.filter { $0.kind == kind }.map(PumpPaneText.mode)
        if !own.isEmpty { return own.joined(separator: ", ") }
        return switch kind {
        case .more: L10n.t("Mode with more insulin")
        case .sleep: L10n.t("Sleep mode")
        default: L10n.t("Mode with less insulin")
        }
    }

    private static func means(_ kind: OverrideKind) -> String {
        switch kind {
        case .more: L10n.t("A lower glucose goal for a while, as before a meal")
        case .sleep: L10n.t("For the night")
        default: L10n.t("A higher glucose goal for a while, as for exercise")
        }
    }

    /// The row *Mode Names*: "Temp Target shows as Gym", else what can be named.
    static func summary(_ model: SettingsModel) -> String {
        let any = L10n.t("Your own names for Exercise, Activity, Sleep")
        guard let source = model.pumpState().source else { return any }
        let modes = PumpNamedMode.of(source, model: model.pumpModel), names = model.graph.pump.modeNames
        if let kind = kinds(modes).first(where: { names[$0] != nil }), let name = names[kind] {
            return L10n.t("\(title(kind, modes)) shows as \(name)")
        }
        return modes.isEmpty
            ? any : L10n.t("Your own name for \(modes.map(PumpPaneText.mode).joined(separator: ", "))")
    }

    private func own(_ kind: OverrideKind, _ modes: [PumpNamedMode]) -> some View {
        let title = Self.title(kind, modes)
        let detail =
            modes.count == 1 && model.pumpWhose == nil
            ? L10n.t("The only mode of your \(PumpPaneText.name(model.pumpModel, whose: nil))") : Self.means(kind)
        return LabeledContent {
            if model.editable {
                ModeNameField(label: title, stored: model.graph.pump.modeNames[kind] ?? "") { v in
                    model.updatePump { $0.modeNames[kind] = v }
                }
                .frame(width: 180)
            } else {
                ReadOnlyValue(
                    value: model.graph.pump.modeNames[kind] ?? L10n.t("As on your pump"), source: model.mirrorSource)
            }
        } label: {
            RowLabel(title: title, detail: detail) {
                picture(kind, modes.first { $0.kind == kind }, names: model.graph.pump.modeNames)
            }
        }
    }

    private func other(_ mode: PumpNamedMode) -> some View {
        RowLabel(title: PumpPaneText.mode(mode), detail: Self.whose(mode), dimmed: true) {
            picture(mode.kind, mode, names: [:])
        }
        .accessibilityElement(children: .combine)
        .accessibilityHint(L10n.t("not available"))
    }

    /// The mode beside the glucose as it shows there: her name once she gave one, else the pump's.
    private func picture(_ kind: OverrideKind, _ mode: PumpNamedMode?, names: [OverrideKind: String]) -> some View {
        var config = model.graph
        config.pump.modeNames = names
        return ExamplePicture(
            picture: .status(kind, name: mode.map(PumpPaneText.mode)), config: config, unit: model.unit, width: 36)
    }

    private static func whose(_ mode: PumpNamedMode) -> String {
        switch mode {
        case .tempTarget: L10n.t("On the MiniMed 780G")
        case .activity: L10n.t("On Omnipod 5 and AAPS")
        case .exercise, .sleep: L10n.t("On Tandem pumps")
        case .hypo, .eatingSoon: L10n.t("On AAPS")
        }
    }

    /// "Your MiniMed 780G doesn't have these"; AAPS's modes are its own, whatever pump it drives.
    private func notHere(_ source: PumpSourceInfo?) -> String {
        let name = model.pumpModel.flatMap { SetCatalog.pumps[$0] }
        guard let name, model.pumpWhose == nil, source.map(PumpNamedMode.reads(aaps:)) != true else {
            return L10n.t("Your pump doesn't have these")
        }
        return L10n.t("Your \(name) doesn't have these")
    }
}

/// Her name for a mode, saved as it is typed; one without a letter isn't kept and says why (`PumpLook.isModeName`).
private struct ModeNameField: View {
    let label: String
    let stored: String
    let save: (String) -> Void
    @State private var typed = ""

    private static func refused(_ text: String) -> Bool {
        !text.allSatisfy(\.isWhitespace) && !PumpLook.isModeName(text)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            TextInput(
                label: label,
                text: Binding(
                    get: { typed },
                    set: { v in
                        // a slot is narrow: her names stay short
                        let name = String(v.prefix(16))
                        typed = name
                        if !Self.refused(name) { save(name) }
                    })
            )
            .multilineTextAlignment(.leading)
            if Self.refused(typed) {
                Text(L10n.t("Use at least one letter"))
                    .font(.callout)
                    .foregroundStyle(.red)
            }
        }
        .onAppear { typed = stored }
        .onChange(of: stored) { _, v in
            if v != typed.trimmingCharacters(in: .whitespaces), !Self.refused(typed) { typed = v }
        }
    }
}
