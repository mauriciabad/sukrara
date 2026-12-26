// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Why a metric isn't on the card (docs/44 Appendix G §4, the owner's Q3; Android `MetricNeed`): its readings cover
/// `have` of the last `window`, and the renderer draws a metric from `need` on (its 25 %: `SlotNumbers.need`).
/// Settings › Metrics says it in the metric's summary; the card stays the renderer's and says nothing.
struct MetricNeed: Equatable {
    var have: TimeInterval
    var window: TimeInterval
    var need: TimeInterval

    /// *Needs more readings: 12 h of the last 7 days, 42 h needed*.
    var text: String {
        L10n.t(
            "Needs more readings: \(Self.duration(have)) of the last \(Self.period(window)), \(Self.duration(need)) needed"
        )
    }

    /// A coverage as the person reads it: whole hours up to three days (*12 h*, *42 h*), then days (*8 days*).
    static func duration(_ seconds: TimeInterval) -> String {
        let hours = Int((seconds / 3600).rounded())
        return hours < 72 ? Durations.text(hours * 60) : days(seconds)
    }

    /// The metric's window: hours under a day (*12 h*), else days (*7 days*).
    static func period(_ seconds: TimeInterval) -> String {
        seconds < 86_400 ? Durations.text(Int((seconds / 60).rounded())) : days(seconds)
    }

    private static func days(_ seconds: TimeInterval) -> String {
        let n = Int((seconds / 86_400).rounded())
        return n == 1 ? L10n.t("1 day") : L10n.t("\(n) days")
    }
}

/// The metrics, each with options of its own (docs/39): always three (Android's `MetricSlot`).
enum MetricSlot: Int, CaseIterable, Identifiable, Sendable {
    case main, second, third

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .main: L10n.t("Main Metric")
        case .second: L10n.t("Second Metric")
        case .third: L10n.t("Third Metric")
        }
    }

    /// What choosing active insulin on another metric's page says while this one has it.
    var swap: String {
        switch self {
        case .main: L10n.t("It's the main metric now: choosing it here swaps the two")
        case .second: L10n.t("It's the second metric now: choosing it here swaps the two")
        case .third: L10n.t("It's the third metric now: choosing it here swaps the two")
        }
    }

    /// The main metric is never dimmed: it's the one at full strength.
    var dims: Bool { self != .main }

    /// Why a period can't be another metric's: this one, of its kind, shows it.
    var taken: String {
        switch self {
        case .main: L10n.t("Your main metric shows this already")
        case .second: L10n.t("Your second metric shows this already")
        case .third: L10n.t("Your third metric shows this already")
        }
    }
}

extension GraphConfig {
    /// These metrics (by the pump while not chosen) with the one at `slot` replaced by `r`. Active insulin is one of them
    /// once: choosing it where another has it swaps the two (Android `withMetric`).
    mutating func setMetric(_ slot: MetricSlot, _ r: RingSpec, sendsIob: Bool) {
        var all = metrics(sendsIob: sendsIob)
        if r.kind == .iob, let had = all.firstIndex(where: { $0.kind == .iob }) { all[had] = all[slot.rawValue] }
        all[slot.rawValue] = r
        slots = all
    }
}

/// The three metrics in use, by rank.
extension [RingSpec] {
    /// The metric at `slot` showing `kind`. A period the kind can't have becomes its default (a GMI needs a week at least),
    /// and one another metric shows already the first of the usual ones that is free: a metric is never there twice.
    func showing(_ kind: SlotKind, at slot: MetricSlot) -> RingSpec {
        if kind == .iob { return .insulin }
        var r = self[slot.rawValue]
        let format = GraphConfig.windowSpec(kind)
        let usual = GraphConfig.defaultSlots.map(\.window).filter(format.valid)
        let windows = (format.valid(r.window) ? [r.window] : []) + [format.default] + usual + format.presets
        r.kind = kind
        r.window = windows.first { w in shows(kind, w, but: slot) == nil } ?? format.default
        return r
    }

    /// The metric other than `slot` that shows `kind` over `window`.
    func shows(_ kind: SlotKind, _ window: TimeInterval, but slot: MetricSlot) -> MetricSlot? {
        MetricSlot.allCases.first { $0 != slot && self[$0.rawValue].kind == kind && self[$0.rawValue].window == window }
    }
}

/// The words the metrics share.
enum MetricWords {
    /// "Time in range · 1 d"; active insulin is always now: its name alone.
    static func summary(_ r: RingSpec) -> String {
        guard r.kind != .iob else { return name(.iob) }
        return "\(name(r.kind)) · \(period(r))"
    }

    /// "7 days".
    static func period(_ r: RingSpec) -> String { MetricNeed.period(r.window) }

    static func name(_ k: SlotKind) -> String {
        switch k {
        case .iob: L10n.t("Active insulin")
        case .tir: L10n.t("Time in range")
        case .gmi: L10n.t("GMI")
        case .average: L10n.t("Average glucose")
        case .cv: L10n.t("Variability")
        }
    }

    /// One line on what a kind is, with its goal (the gauge's tick).
    static func detail(_ k: SlotKind, unit: GlucoseUnit) -> String {
        switch k {
        case .iob: L10n.t("Insulin still working, as your pump counts it")
        case .tir: L10n.t("A ring of the time in each range")
        case .gmi: L10n.t("The A1c your average points to · goal: under \(Percent.text(7))")
        // the consensus goal the gauge's tick marks (`Goal.average`, 154 mg/dL)
        case .average: L10n.t("The mean of your readings · goal: under \(unit.format(154)) \(unit.symbol)")
        case .cv: L10n.t("How much your glucose swings · goal: \(Percent.text(36)) or less")
        }
    }

    /// *Metrics Shown*'s choices: none to all three.
    static let choices = Array(0...MetricSlot.allCases.count)

    /// One of them by its number, with what it leaves.
    static func shown(_ n: Int) -> (title: String, detail: String) {
        switch n {
        case 0: (L10n.t("None"), L10n.t("Only your glucose"))
        case 1: (L10n.t("Only 1"), L10n.t("The main one"))
        case 2: (L10n.t("Up to 2"), L10n.t("The main and the second"))
        default: (L10n.t("Up to 3"), L10n.t("All of them"))
        }
    }

    /// *Metrics Shown*'s row: "Up to 3, as many as fit".
    static func shownRow(_ g: GraphConfig) -> String {
        let name = shown(g.metricsShown).title
        return switch g.metricsShown {
        case ..<1: shown(0).detail
        case 1: name
        default: g.metricsSmaller ? L10n.t("\(name), smaller when they don't fit") : L10n.t("\(name), as many as fit")
        }
    }

    /// *Metrics Order*'s row.
    static func orderRow(_ g: GraphConfig) -> String {
        switch (g.mainLeft, g.temporaryBefore) {
        case (false, false): L10n.t("Main on the right, temporary ones after it")
        case (false, true): L10n.t("Main on the right, temporary ones before it")
        case (true, false): L10n.t("Main on the left, temporary ones after it")
        case (true, true): L10n.t("Main on the left, temporary ones before it")
        }
    }
}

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
