// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Insulin Pump (#315; Android's the same): which pump she wears (`PumpHeader`), what she looks after (the
/// infusion set, the reservoir, the battery, each opening its own page) and her names for its modes. Without a pump, or
/// while its data doesn't come, the top says so with the way on, and the rest is greyed below it. How the pump looks on the
/// card is in Metrics and Graph, its active insulin in the menu bar in General.
struct PumpPane: View {
    @Bindable var model: SettingsModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        PagedPane(model: model) { pane }
    }

    private var pane: some View {
        let source = model.pumpState().source
        let needs = model.pumpNeeds
        return Form {
            SettingsFromSection(model: model)
            if source == nil {
                Section { Toggle(L10n.t("I use an insulin pump"), isOn: $model.pumpUser) }
            }
            Section {
                PumpHeader(model: model)
                parts(needs)
            }
            // until #315 step 6 asks which pump: the account of a pump that doesn't come with the glucose
            if source == nil || source?.id == EasyViewPumpMap.info.id { EasyViewSection(model: model.easyView) }
            Section {
                PageRow(
                    title: SettingsPage.modeNames.title, detail: ModeNamesPage.summary(model), greyed: needs,
                    says: false
                ) {
                    model.open(.modeNames)
                } picture: {
                    PaneIconPicture(icon: .label)
                }
            }
        }
        .formStyle(.grouped)
        .animation(reduceMotion ? nil : .snappy, value: model.pumpUser)
    }

    /// The set, the reservoir and the battery, each with what is left, else what the row is.
    @ViewBuilder private func parts(_ needs: Greyed?) -> some View {
        let parts = fresh ? model.pumpCard()?.parts ?? [] : []
        // the set also counts while the pump's data doesn't come
        PageRow(
            title: L10n.t("Infusion Set"),
            detail: (model.hasPump ? model.sets?.summary : nil) ?? L10n.t("Its days and your sets"),
            greyed: model.hasPump ? nil : needs, says: false
        ) {
            model.pane = .infusionSet
        } picture: {
            RowPicture.timeLeft(.site)
        }
        partRow(
            .insulin, L10n.t("Reservoir"), PumpPaneText.left(parts.first { $0.kind == .insulin }),
            L10n.t("How much insulin is left"), .reservoir, needs)
        partRow(
            .battery, L10n.t("Pump Battery"), PumpPaneText.left(parts.first { $0.kind == .battery }),
            L10n.t("How much charge is left"), .battery, needs)
    }

    private var fresh: Bool { model.pumpState().link(Int64(Date().timeIntervalSince1970)) == .fresh }

    private func partRow(
        _ kind: PartKind, _ title: String, _ left: String?, _ what: String, _ page: GraphPart, _ needs: Greyed?
    ) -> some View {
        // a pump that never sends it; one that does and didn't now keeps what the row is
        let sent = model.pumpState().source.map { PumpNamedMode.parts($0.id).contains(kind) } ?? true
        return PageRow(
            title: title, detail: left ?? what,
            greyed: needs ?? .unless(sent, L10n.t("Your pump doesn't send this")), says: needs == nil
        ) {
            model.open(.part(page))
        } picture: {
            RowPicture.timeLeft(kind)
        }
    }
}
