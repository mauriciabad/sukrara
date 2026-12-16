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
enum MetricSlot: Int, CaseIterable, Identifiable {
    case main, second, third

    var id: Int { rawValue }

    var title: String {
        switch self {
        case .main: L10n.t("Main metric")
        case .second: L10n.t("Second metric")
        case .third: L10n.t("Third metric")
        }
    }

    var footer: String {
        switch self {
        case .main:
            L10n.t(
                "The main metric sits at the right end, at full strength. In the sensor's last hours its countdown ring goes around it."
            )
        case .second, .third:
            L10n.t("Shows to the left of the main metric, when there's room. A small widget shows fewer.")
        }
    }

    /// What choosing active insulin on another metric's sheet says while this one has it.
    var swap: String {
        switch self {
        case .main: L10n.t("It's the main metric now: choosing it here swaps the two")
        case .second: L10n.t("It's the second metric now: choosing it here swaps the two")
        case .third: L10n.t("It's the third metric now: choosing it here swaps the two")
        }
    }

    /// The main metric is never dimmed: it's the one at full strength.
    var dims: Bool { self != .main }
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

extension RingSpec {
    /// This metric showing `kind`: a period that kind can't have becomes its default (a GMI needs a week at least).
    func showing(_ kind: SlotKind) -> RingSpec {
        if kind == .iob { return .insulin }
        var r = self
        r.kind = kind
        let format = GraphConfig.windowSpec(kind)
        if !format.valid(r.window) { r.window = format.default }
        return r
    }
}

/// Metrics (once "Rings"): what stands beside the glucose on every card. The main, second and third metric with their
/// Details…, the last treatment (a switch with Details…, the Alerts pane's pattern, System Settings › Sharing's), then the
/// time-in-range rings' look. Outside Custom: a read-only summary.
struct MetricsPane: View {
    @Bindable var model: SettingsModel
    @State private var editing: MetricSlot?
    @State private var editingLast = false
    @State private var confirmingReset = false

    private var g: GraphConfig { model.graph }

    var body: some View {
        Form {
            SettingsFromSection(model: model, rows: summary)
            if model.editable {
                Section {
                    ForEach(MetricSlot.allCases) { metricRow($0) }
                }
                Section {
                    ToggleDetailsRow(
                        title: L10n.t("Last treatment"),
                        summary: L10n.t("For a while after you log insulin or carbs"),
                        isOn: graphValue(\.lastOn),
                        detailsLabel: L10n.t("Last treatment details")
                    ) { editingLast = true }
                }
                Section {
                    HStack {
                        Picker(L10n.t("Number in the ring"), selection: graphValue(\.ringRange)) {
                            Text(Self.tirName(.inRange, g, unit: model.unit)).tag(TirRange.inRange)
                            Text(Self.tirName(.tight, g, unit: model.unit)).tag(TirRange.tight)
                        }
                        // the ranges it counts are set in Readings
                        Button(L10n.t("Ranges…")) { model.pane = .readings }
                            .help(L10n.t("The ranges a ring counts are in the Readings pane"))
                    }
                    Toggle(isOn: graphValue(\.ringMarks)) {
                        Text(L10n.t("Rewards"))
                        Text(
                            L10n.t(
                                "Laurel from \(Self.percent(90)), flowers from \(Self.percent(95)), crown at \(Self.percent(100))"
                            ))
                    }
                } header: {
                    Text(L10n.t("Time-in-range rings"))
                }
                Section {
                    RingOrderList(order: g.ringOrder) { o in model.updateGraph { $0.ringOrder = o } }
                    HStack {
                        Spacer()
                        Button(L10n.t("Reset Order")) { model.resetRingOrder() }.greyed(
                            .unless(model.ringOrderChanged, L10n.t("Nothing to reset")))
                    }
                } header: {
                    Text(L10n.t("Colour order"))
                } footer: {
                    Text(
                        L10n.t(
                            "The ring's colours clockwise from 12 o'clock. Drag a range to move it, or Control-click it for Move Up and Move Down."
                        )
                    )
                    .formFooter()
                }
                Section {
                    HStack {
                        Spacer()
                        Button(L10n.t("Reset Metrics…"), role: .destructive) { confirmingReset = true }
                            .greyed(.unless(model.metricsChanged, L10n.t("Nothing to reset")))
                    }
                } footer: {
                    Text(
                        L10n.t(
                            "A metric shows once there's data for a quarter of its period. The menu bar and the widgets show them; a small widget shows fewer."
                        )
                    )
                    .formFooter()
                }
            }
        }
        .formStyle(.grouped)
        .sheet(item: $editing) { slot in
            MetricDetails(model: model, slot: slot) { editing = nil }
        }
        .sheet(isPresented: $editingLast) {
            LastTreatmentDetails(model: model) { editingLast = false }
        }
        .confirmationDialog(L10n.t("Reset the metrics?"), isPresented: $confirmingReset) {
            Button(L10n.t("Reset"), role: .destructive) { model.resetMetrics() }
            Button(L10n.t("Cancel"), role: .cancel) {}
        } message: {
            Text(
                L10n.t(
                    "The metrics, the last treatment and the time-in-range rings go back to their defaults. Your ranges stay."
                ))
        }
    }

    /// A metric: what it shows and its period ("Time in range · 7 d"), and Details….
    private func metricRow(_ slot: MetricSlot) -> some View {
        LabeledContent {
            Button(L10n.t("Details…")) { editing = slot }
                .controlSize(.small)
                .accessibilityLabel(L10n.t("\(slot.title) details"))
        } label: {
            Text(slot.title)
            Text(summary(spec(slot)))
        }
    }

    private func spec(_ slot: MetricSlot) -> RingSpec { g.metrics(sendsIob: model.sendsIob)[slot.rawValue] }

    /// What a metric shows and its period, and why the card doesn't draw it while its readings are too few.
    private func summary(_ r: RingSpec) -> String {
        guard r.kind != .iob, let n = model.need(r.window) else { return Self.metricSummary(r) }
        return "\(Self.metricSummary(r))\n\(MetricNeed(have: n.have, window: r.window, need: n.need).text)"
    }

    private func graphValue<V>(_ path: WritableKeyPath<GraphConfig, V>) -> Binding<V> {
        Binding(get: { g[keyPath: path] }, set: { v in model.updateGraph { $0[keyPath: path] = v } })
    }

    /// Outside Custom: what's in use, in words.
    private var summary: [(String, String)] {
        // the pane's order: the three metrics, the last treatment, the rings' look
        let slots: [(String, String)] = MetricSlot.allCases.map { ($0.title, summary(spec($0))) }
        return slots + [
            (L10n.t("Last treatment"), g.lastOn ? L10n.t("On") : L10n.t("Off")),
            (L10n.t("Number in the ring"), Self.tirName(g.ringRange, g, unit: model.unit)),
            (L10n.t("Rewards"), g.ringMarks ? L10n.t("On") : L10n.t("Off")),
            (L10n.t("Colour order"), g.ringOrder.map(RingOrderList.name).joined(separator: ", ")),
        ]
    }

    /// "Time in range · 1 d"; active insulin is always now: its name alone.
    static func metricSummary(_ r: RingSpec) -> String {
        guard r.kind != .iob else { return kindName(.iob) }
        return "\(kindName(r.kind)) · \(NumberSettingRow.word(GraphConfig.windowSpec(r.kind), r.window))"
    }

    static func kindName(_ k: SlotKind) -> String {
        switch k {
        case .iob: L10n.t("Active insulin")
        case .tir: L10n.t("Time in range")
        case .gmi: L10n.t("GMI")
        case .average: L10n.t("Average glucose")
        case .cv: L10n.t("Variability")
        }
    }

    /// One line on what a kind is, with its goal (the gauge's tick).
    static func kindSummary(_ k: SlotKind, unit: GlucoseUnit) -> String {
        switch k {
        case .iob: L10n.t("Insulin still working, as your pump counts it")
        case .tir: L10n.t("A ring of the time in each range")
        case .gmi: L10n.t("Estimated A1c · goal under \(percent(7))")
        // the consensus goal the gauge's tick marks (`Goal.average`, 154 mg/dL)
        case .average: L10n.t("Goal under \(unit.format(154)) \(unit.symbol)")
        case .cv: L10n.t("CV: how much glucose swings · goal \(percent(36)) or less")
        }
    }

    /// "90 %": a percentage as the settings write it (a literal % in a catalog key would be read as a format).
    static func percent(_ n: Int) -> String { "\(n)\u{00A0}%" }

    /// "In range (70–179 mg/dL)": what a time-in-range ring's number counts, with the values.
    static func tirName(_ r: TirRange, _ g: GraphConfig, unit: GlucoseUnit) -> String {
        let top = r == .tight ? g.bands.tight : g.bands.high - 1
        let span = "\(unit.format(g.bands.low))–\(unit.format(top)) \(unit.symbol)"
        return r == .tight ? L10n.t("Very good (\(span))") : L10n.t("In range (\(span))")
    }
}

/// The sheet behind a metric's Details…: what it shows (one click each, the chosen one's line under them; active insulin
/// needs a pump that sends it, and swaps with the metric that has it); its period (the kind's own choices: a GMI from a
/// week; active insulin is always now); Dimmed (not the main one).
struct MetricDetails: View {
    @Bindable var model: SettingsModel
    let slot: MetricSlot
    let done: () -> Void

    var body: some View {
        let sendsIob = model.sendsIob
        let all = model.graph.metrics(sendsIob: sendsIob)
        let r = all[slot.rawValue]
        let insulin = r.kind == .iob
        // why active insulin can't be chosen, or which metric it would swap with
        let insulinLine =
            !sendsIob
            ? L10n.t("Needs an insulin pump")
            : MetricSlot.allCases.first { $0 != slot && all[$0.rawValue].kind == .iob }?.swap
        VStack(spacing: 0) {
            Form {
                Section {
                    // the chosen kind's line (what it is, its goal) under the choices, in the same row
                    VStack(alignment: .leading, spacing: 6) {
                        Picker(
                            L10n.t("Shows"),
                            selection: Binding(get: { r.kind }, set: { k in update { $0 = $0.showing(k) } })
                        ) {
                            ForEach(SlotKind.allCases, id: \.self) { k in
                                let disabled = k == .iob && !sendsIob
                                VStack(alignment: .leading) {
                                    Text(MetricsPane.kindName(k))
                                    if k == .iob, let insulinLine {
                                        Text(insulinLine).font(.callout).foregroundStyle(.secondary)
                                    }
                                }
                                .tag(k)
                                .selectionDisabled(disabled)
                            }
                        }
                        .pickerStyle(.radioGroup)
                        Text(MetricsPane.kindSummary(r.kind, unit: model.unit))
                            .font(.callout).foregroundStyle(.secondary)
                            .contentTransition(.opacity)
                            .animation(.snappy, value: r.kind)
                    }
                    if insulin {
                        LabeledContent(L10n.t("Period"), value: L10n.t("Active insulin is always now"))
                            .foregroundStyle(.secondary)
                    } else {
                        NumberSettingRow(
                            label: L10n.t("Period"), format: GraphConfig.windowSpec(r.kind),
                            value: Binding(get: { r.window }, set: { v in update { $0.window = v } })
                        )
                    }
                    if slot.dims {
                        Toggle(isOn: Binding(get: { r.faded }, set: { v in update { $0.faded = v } })) {
                            Text(L10n.t("Dimmed"))
                            Text(L10n.t("Lighter than the main metric"))
                        }
                        .greyed(.unless(!insulin, L10n.t("Active insulin is always now")))
                    }
                } footer: {
                    Text(slot.footer).formFooter()
                }
            }
            .formStyle(.grouped)
            DialogButtons(L10n.t("Done"), cancel: nil, confirm: done)
                .padding([.horizontal, .bottom], 20)
        }
        .frame(width: 480, height: 440)
    }

    private func update(_ change: (inout RingSpec) -> Void) {
        let sendsIob = model.sendsIob
        model.updateGraph {
            var x = $0.metrics(sendsIob: sendsIob)[slot.rawValue]
            change(&x)
            $0.setMetric(slot, x, sendsIob: sendsIob)
        }
    }
}

/// The sheet behind the last treatment's Details…: its switch, how long each kind shows (greyed while it's off), what it
/// shows.
struct LastTreatmentDetails: View {
    @Bindable var model: SettingsModel
    let done: () -> Void

    var body: some View {
        let g = model.graph
        VStack(spacing: 0) {
            Form {
                Section {
                    Toggle(
                        L10n.t("Show the last treatment"),
                        isOn: Binding(get: { g.lastOn }, set: { v in model.updateGraph { $0.lastOn = v } }))
                    Group {
                        hours(L10n.t("Rapid insulin"), SettingsSpec.rapidHours, \.rapid)
                        hours(L10n.t("Carbs"), SettingsSpec.carbsHours, \.carbs)
                    }
                    .greyed(.bySwitch(g.lastOn))
                } footer: {
                    Text(
                        L10n.t(
                            "The time since your last rapid insulin or carbs, the amount, and a ring for the time its alerts stay quiet. A small amount of carbs shows for less time; long-acting insulin and notes don't show."
                        )
                    )
                    .formFooter()
                }
            }
            .formStyle(.grouped)
            DialogButtons(L10n.t("Done"), cancel: nil, confirm: done)
                .padding([.horizontal, .bottom], 20)
        }
        .frame(width: 480, height: 300)
    }

    /// How long a kind shows after its time.
    private func hours(_ label: String, _ format: NumberSpec, _ path: WritableKeyPath<LastShown, TimeInterval>)
        -> some View
    {
        NumberSettingRow(
            label: label, format: format,
            value: Binding(
                get: { model.graph.lastShown[keyPath: path] / 3600 },
                set: { v in model.updateGraph { $0.lastShown[keyPath: path] = v * 3600 } }))
    }
}
