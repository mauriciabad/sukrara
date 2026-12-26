// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

extension SettingsModel {
    /// The three metrics in use, by rank.
    var metrics: [RingSpec] { graph.metrics(sendsIob: sendsIob) }

    func setMetric(_ slot: MetricSlot, _ r: RingSpec) {
        let sends = sendsIob
        updateGraph { $0.setMetric(slot, r, sendsIob: sends) }
    }
}

/// Metrics (Android's Metrics page, the same rows in the same order): what stands beside the glucose on every card. The
/// preview; the main, second and third metric; the temporary ones, the pump's status and the last treatment; how many show
/// and in which order. Each row has its picture, by the renderer, and opens its page.
struct MetricsPane: View {
    let model: SettingsModel
    @State private var confirmingReset = false

    var body: some View {
        PagedPane(model: model) {
            Form {
                PreviewSection { SettingsPreview(model: model, example: .card(pump: model.sendsIob)) }
                SettingsFromSection(model: model)
                YourMetricsSection(model: model)
                TemporaryMetricsSection(model: model)
                AllMetricsSection(model: model)
                ResetSection(
                    L10n.t("Reset Metrics…"),
                    why: model.mirrored ?? .unless(model.metricsChanged, L10n.t("Nothing to reset"))
                ) { confirmingReset = true }
            }
            .formStyle(.grouped)
        }
        .confirmationDialog(L10n.t("Reset the metrics?"), isPresented: $confirmingReset) {
            Button(L10n.t("Reset"), role: .destructive) { model.resetMetrics() }
            Button(L10n.t("Cancel"), role: .cancel) {}
        } message: {
            Text(
                L10n.t(
                    "The metrics, which ones show and in which order, the last treatment and the time in range ring go back to their defaults. Your ranges stay."
                ))
        }
    }
}

/// A metric, a status or the last treatment as the card draws it, in its row.
struct MetricPicture: View {
    let model: SettingsModel
    let picture: ExampleCard.Picture

    var body: some View {
        ExamplePicture(
            picture: picture, config: model.graph, unit: model.unit, quiet: model.exampleQuiet, width: 36)
    }
}

private struct YourMetricsSection: View {
    let model: SettingsModel

    var body: some View {
        Section {
            ForEach(MetricSlot.allCases) { slot in
                let r = model.metrics[slot.rawValue]
                PageRow(title: slot.title, detail: summary(r)) {
                    model.open(.metric(slot))
                } picture: {
                    MetricPicture(model: model, picture: .metric(r, rank: slot.rawValue))
                }
            }
        } header: {
            GroupHeader(L10n.t("Your metrics"))
        }
    }

    /// What a metric shows and its period, and why the card doesn't draw it while its readings are too few.
    private func summary(_ r: RingSpec) -> String {
        guard r.kind != .iob, let n = model.need(r.window) else { return MetricWords.summary(r) }
        return "\(MetricWords.summary(r))\n\(MetricNeed(have: n.have, window: r.window, need: n.need).text)"
    }
}

private struct TemporaryMetricsSection: View {
    let model: SettingsModel

    var body: some View {
        Section {
            PageRow(
                title: SettingsPage.pumpStatus.title, detail: L10n.t("Insulin suspended or stopped, and modes"),
                greyed: model.pumpNeeds
            ) {
                model.open(.pumpStatus)
            } picture: {
                MetricPicture(model: model, picture: .status(.paused))
            }
            PageRow(
                title: SettingsPage.lastTreatment.title,
                detail: model.sendsIob
                    ? L10n.t("For a while after you log carbs") : L10n.t("For a while after you log insulin or carbs"),
                value: ReadOnlyValue.onOff(model.graph.lastOn)
            ) {
                model.open(.lastTreatment)
            } picture: {
                MetricPicture(model: model, picture: .lastLogged(pump: model.sendsIob))
            }
        } header: {
            GroupHeader(L10n.t("Temporary metrics"))
        }
    }
}

private struct AllMetricsSection: View {
    let model: SettingsModel

    var body: some View {
        Section {
            PageRow(SettingsPage.metricsShown.title, MetricWords.shownRow(model.graph)) { model.open(.metricsShown) }
            PageRow(SettingsPage.metricsOrder.title, MetricWords.orderRow(model.graph)) { model.open(.metricsOrder) }
        } header: {
            GroupHeader(L10n.t("All metrics"))
        }
    }
}
