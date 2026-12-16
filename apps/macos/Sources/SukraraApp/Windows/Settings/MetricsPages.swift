// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// A metric's page (Metrics › Main Metric, …): *What it shows*, one click each, with its picture and what it is (active
/// insulin needs a pump that sends it; where another metric has it, choosing it swaps the two); *Only this metric*: its
/// period (the kind's own choices: a GMI from a week; never one another metric of its kind has; active insulin is always
/// now) and dimmed (never the main one); *How it looks*: the door to the looks all metrics share.
struct MetricPage: View {
    let model: SettingsModel
    let slot: MetricSlot

    var body: some View {
        SettingPage(model: model, page: .metric(slot)) {
            SettingsPreview(model: model, example: .card(pump: model.sendsIob), config: shown)
        } sections: {
            if let note { PreviewNote(note) }
            KindSection(model: model, slot: slot)
            OnlyThisSection(model: model, slot: slot)
            LooksSection(model: model, slot: slot)
        }
    }

    /// Enough metrics to see this one, the third smaller than the panel would.
    private var shown: GraphConfig {
        var c = model.graph
        c.metricsShown = max(c.metricsShown, slot.rawValue + 1)
        if slot == .third { c.metricsSmaller = true }
        return c
    }

    /// Where it shows, when the panel doesn't show it.
    private var note: String? {
        let n = model.graph.metricsShown
        if slot.rawValue >= n {
            return L10n.t("It doesn't show in the panel now. Metrics Shown: \(MetricWords.shown(n).title)")
        }
        let fits = ExampleCard.fits(model.graph, pump: model.sendsIob, surface: .settingsExample)
        guard slot == .third, fits < MetricSlot.allCases.count, !model.graph.metricsSmaller else { return nil }
        return L10n.t("The panel fits \(String(fits)). The third shows where there is room, as on a wide widget.")
    }
}

private struct KindSection: View {
    let model: SettingsModel
    let slot: MetricSlot

    var body: some View {
        let all = model.metrics
        let now = all[slot.rawValue]
        let needs = model.insulinNeeds
        let swap = MetricSlot.allCases.first { $0 != slot && all[$0.rawValue].kind == .iob }?.swap
        Section {
            PictureChoice(
                label: L10n.t("What it shows"),
                options: SlotKind.allCases.map { k in
                    let insulin = k == .iob
                    return PictureOption(
                        value: k, title: MetricWords.name(k),
                        detail: insulin && needs == nil && swap != nil ? swap : MetricWords.detail(k, unit: model.unit),
                        greyed: insulin ? needs : nil)
                },
                selection: Binding(get: { now.kind }, set: { model.setMetric(slot, all.showing($0, at: slot)) }),
                greyed: model.mirrored, before: true
            ) { k in
                MetricPicture(model: model, picture: .metric(k == now.kind ? now : all.showing(k, at: slot)))
            }
        } header: {
            GroupHeader(L10n.t("What it shows"))
        }
    }
}

private struct OnlyThisSection: View {
    let model: SettingsModel
    let slot: MetricSlot

    var body: some View {
        let all = model.metrics
        let now = all[slot.rawValue]
        let insulin = now.kind == .iob
        Section {
            if insulin {
                let why = Greyed(reason: L10n.t("Active insulin is always now"))
                LabeledContent {
                    Text(verbatim: "–").foregroundStyle(.tertiary)
                } label: {
                    RowLabel(
                        L10n.t("Period"), L10n.t("The days it counts, up to now"), reason: why.reason, dimmed: true)
                }
                .greyed(why)
            } else {
                NumberSettingRow(
                    label: L10n.t("Period"), detail: L10n.t("The days it counts, up to now"),
                    format: GraphConfig.windowSpec(now.kind),
                    value: Binding(
                        get: { now.window },
                        set: { w in
                            var r = now
                            r.window = w
                            model.setMetric(slot, r)
                        }),
                    readOnly: !model.editable,
                    refuse: { all.shows(now.kind, $0, but: slot)?.taken }, source: model.mirrorSource)
            }
            let noDim =
                Greyed.unless(slot.dims, L10n.t("The main metric is never dimmed"))
                ?? .unless(!insulin, L10n.t("Active insulin is never dimmed"))
            SwitchRow(
                L10n.t("Dimmed"), L10n.t("Lighter than the main metric"),
                isOn: Binding(
                    get: { now.faded && noDim == nil },
                    set: { on in
                        var r = now
                        r.faded = on
                        model.setMetric(slot, r)
                    }),
                greyed: noDim ?? model.mirrored, says: noDim != nil)
        } header: {
            GroupHeader(L10n.t("Only this metric"))
        }
    }
}

/// *How it looks*, after what the metric shows: the page its looks are on. The report's numbers have none to set.
private struct LooksSection: View {
    let model: SettingsModel
    let slot: MetricSlot

    var body: some View {
        let kind = model.metrics[slot.rawValue].kind
        if kind == .iob || kind == .tir {
            Section {
                if kind == .iob {
                    PageRow(SettingsPage.insulinShape.title, InsulinShapePage.summary(model.graph.pump)) {
                        model.open(.insulinShape)
                    }
                } else {
                    PageRow(SettingsPage.ring.title, shared) { model.open(.ring) }
                }
            } header: {
                GroupHeader(L10n.t("How it looks"))
            }
        }
    }

    /// Which other metrics have the same ring.
    private var shared: String {
        let all = model.metrics
        let others = MetricSlot.allCases.filter { $0 != slot && all[$0.rawValue].kind == .tir }
        return switch (others.count, others.first) {
        case (0, _): L10n.t("Number, rewards and colours")
        case (1, .main): L10n.t("Number, rewards and colours. Your main metric has the same")
        case (1, .second): L10n.t("Number, rewards and colours. Your second metric has the same")
        case (1, _): L10n.t("Number, rewards and colours. Your third metric has the same")
        default: L10n.t("Number, rewards and colours. The same for your three metrics")
        }
    }
}

/// Metrics › Pump Status: which of the pump's statuses show beside the glucose while they last, each with its picture and
/// what it means. Insulin stopped always shows; what the connected pump never sends is greyed under *On other pumps*.
struct PumpStatusPage: View {
    let model: SettingsModel

    var body: some View {
        let needs = model.pumpNeeds
        let source = model.pumpState().source
        let words = PumpWords.of(source?.model)
        let sent = source.map(PumpWords.sends)
        let all = Self.first + PumpLook.statuses.filter { !Self.first.contains($0) }
        let mine = all.filter { sent?.contains($0) ?? true }, others = all.filter { !mine.contains($0) }
        SettingPage(model: model, page: .pumpStatus) {
            SettingsPreview(model: model, example: .card(pump: true, .suspended), yoursGreyed: needs)
        } sections: {
            ChoosePumpSection(model: model)
            Section {
                MetricStatusRow(model: model, kind: .stopped, words: words, greyed: needs)
                ForEach(mine, id: \.self) {
                    MetricStatusRow(model: model, kind: $0, words: words, greyed: needs ?? model.mirrored)
                }
            } header: {
                GroupHeader(L10n.t("Shows beside your glucose while it lasts"))
            }
            if !others.isEmpty {
                let why = Greyed(reason: PumpWords.notSent(model.pumpName))
                Section {
                    ForEach(others, id: \.self) {
                        MetricStatusRow(model: model, kind: $0, words: .plain, greyed: why)
                    }
                } header: {
                    GroupHeader(L10n.t("On other pumps"), greyed: why)
                }
            }
            SeeAlsoSection(links: [
                .page(.metricsOrder, MetricsOrderPage.temporary(model.graph), model),
                .pane(.graph, L10n.t("The same on the pump status line"), model),
            ])
        }
    }

    /// What every pump with an auto mode can say.
    private static let first: [OverrideKind] = [.paused, .limited, .manual, .less]
}

private struct MetricStatusRow: View {
    let model: SettingsModel
    let kind: OverrideKind
    let words: PumpWords
    let greyed: Greyed?

    var body: some View {
        let (title, detail) = words.status(kind)
        let always = kind == .stopped && greyed == nil ? Greyed(reason: L10n.t("Always shown: it needs you")) : nil
        Toggle(isOn: kind == .stopped ? .constant(true) : shows) {
            RowLabel(title: title, detail: detail, reason: always?.reason, dimmed: greyed != nil) {
                MetricPicture(model: model, picture: .status(kind, name: kind == .less ? words.less : nil))
            }
        }
        .greyed(greyed ?? always)
    }

    private var shows: Binding<Bool> {
        Binding(
            get: { model.graph.pump.statuses.contains(kind) },
            set: { on in
                model.updatePump { if on { $0.statuses.insert(kind) } else { $0.statuses.remove(kind) } }
            })
    }
}

/// Metrics › Last Treatment: its main switch, and how long rapid insulin and carbs show (greyed while it's off; rapid
/// insulin with a pump too: its boluses are in active insulin).
struct LastTreatmentPage: View {
    let model: SettingsModel

    var body: some View {
        let off = model.mirrored ?? .bySwitch(model.graph.lastOn)
        let inPump = Greyed.unless(!model.sendsIob, L10n.t("Your boluses are already in active insulin"))
        SettingPage(model: model, page: .lastTreatment) {
            SettingsPreview(model: model, example: .card(pump: model.sendsIob, .treated))
        } sections: {
            Section {
                Toggle(L10n.t("Show the last treatment"), isOn: model.graphValue(\.lastOn)).greyed(model.mirrored)
            } footer: {
                Text(
                    L10n.t("How long ago it was and how much. The ring is what's left of its automatic mute.")
                ).formFooter()
            }
            Section {
                VStack(alignment: .leading, spacing: 2) {
                    NumberSettingRow(
                        label: L10n.t("Rapid insulin"), detail: L10n.t("About as long as it works"),
                        format: SettingsSpec.rapidHours, value: hours(\.rapid)
                    )
                    .greyed(inPump ?? off)
                    if let inPump { Text(inPump.reason).font(.callout).foregroundStyle(.secondary) }
                }
                NumberSettingRow(
                    label: L10n.t("Carbs"), detail: L10n.t("At most: a small amount shows for less time"),
                    format: SettingsSpec.carbsHours, value: hours(\.carbs)
                )
                .greyed(off)
            } header: {
                GroupHeader(L10n.t("How long it shows"))
            } footer: {
                Text(L10n.t("Long-acting insulin and notes show on the graph, not here.")).formFooter()
            }
            SeeAlsoSection(links: [.page(.metricsOrder, MetricsOrderPage.temporary(model.graph), model)])
        }
    }

    private func hours(_ path: WritableKeyPath<LastShown, TimeInterval>) -> Binding<Double> {
        Binding(
            get: { model.graph.lastShown[keyPath: path] / 3600 },
            set: { v in model.updateGraph { $0.lastShown[keyPath: path] = v * 3600 } })
    }
}

/// A header with `config`, by the renderer, under its choice.
private struct HeaderPicture: View {
    let model: SettingsModel
    let picture: ExampleCard.Picture
    let config: GraphConfig
    let width: CGFloat

    var body: some View {
        ExamplePicture(picture: picture, config: model.drawn(config), unit: model.unit, width: width)
            .padding(.bottom, 4)
    }
}

/// Metrics › Metrics Shown: how many, what happens when they don't fit, and the widgets' own.
struct MetricsShownPage: View {
    let model: SettingsModel

    var body: some View {
        let iob = model.sendsIob
        SettingPage(model: model, page: .metricsShown) {
            SettingsPreview(model: model, example: .card(pump: iob))
        } sections: {
            Section {
                PictureChoice(
                    label: L10n.t("Menu bar"),
                    options: MetricWords.choices.map { n in
                        let (title, detail) = MetricWords.shown(n)
                        return PictureOption(value: n, title: title, detail: detail)
                    },
                    selection: model.graphValue(\.metricsShown), greyed: model.mirrored
                ) { n in
                    HeaderPicture(model: model, picture: .header(pump: iob), config: with(n), width: 320)
                }
            } header: {
                GroupHeader(L10n.t("Menu bar"))
            }
            Section {
                PictureChoice(
                    label: L10n.t("When they don't fit"),
                    options: [
                        .init(
                            value: false, title: L10n.t("Show fewer"), detail: L10n.t("Your glucose stays big"),
                            mark: L10n.t("Recommended")),
                        .init(
                            value: true, title: L10n.t("Make them smaller"),
                            detail: L10n.t("All show, with your glucose smaller too")),
                    ],
                    selection: Bindable(model).metricsSmaller
                ) { smaller in
                    HeaderPicture(
                        model: model, picture: .header(pump: iob, all: false), config: with(3, smaller: smaller),
                        width: 220)
                }
            } header: {
                GroupHeader(L10n.t("When they don't fit"))
            }
            WidgetsSection { WidgetsShownPopUp(model: model) }
        }
    }

    private func with(_ n: Int, smaller: Bool = false) -> GraphConfig {
        var c = model.graph
        c.metricsShown = n
        c.metricsSmaller = smaller
        return c
    }
}

private struct WidgetsShownPopUp: View {
    let model: SettingsModel

    var body: some View {
        let followed = MetricWords.shown(model.graph.metricsShown).title
        let own = model.widgetsMetrics
        PlacePopUp(
            label: L10n.t("Widgets"), selection: Bindable(model).widgetsMetrics, following: own == nil,
            followed: followed, spokenValue: own.map { MetricWords.shown($0).title } ?? followed
        ) {
            Text(PlaceSummary.sameAsMenuBar(followed)).tag(Int?.none)
            Divider()
            ForEach(MetricWords.choices, id: \.self) { Text(MetricWords.shown($0).title).tag(Int?.some($0)) }
        }
    }
}

/// Metrics › Metrics Order: the main metric on the right or beside the glucose, the temporary ones after it or before it.
/// The preview shows them all at once, with a temporary one, whatever fits on the card: the order is what it is about.
struct MetricsOrderPage: View {
    let model: SettingsModel

    /// Where the temporary metrics stand now, for the rows that lead here.
    static func temporary(_ g: GraphConfig) -> String {
        g.temporaryBefore ? L10n.t("Before the main metric") : L10n.t("After the main metric")
    }

    var body: some View {
        let iob = model.sendsIob
        let picture = ExampleCard.Picture.header(pump: iob, iob ? .suspended : .treated)
        let fits = ExampleCard.fits(model.graph, pump: iob, surface: .settingsExample)
        SettingPage(model: model, page: .metricsOrder) {
            SettingsPreview(model: model, example: picture, config: everything())
        } sections: {
            PreviewNote(
                fits < MetricSlot.allCases.count
                    ? L10n.t("All of them, to see the order. The panel fits \(String(fits)).")
                    : L10n.t("All of them, to see the order."))
            Section {
                PictureChoice(
                    label: L10n.t("Main metric"),
                    options: [
                        .init(value: false, title: L10n.t("On the right"), detail: L10n.t("The others to its left")),
                        .init(
                            value: true, title: L10n.t("On the left"),
                            detail: L10n.t("Beside your glucose, the others to its right")),
                    ],
                    selection: model.graphValue(\.mainLeft), greyed: model.mirrored
                ) { left in
                    HeaderPicture(model: model, picture: picture, config: everything(left: left), width: 360)
                }
            } header: {
                GroupHeader(L10n.t("Main metric"))
            }
            Section {
                PictureChoice(
                    label: L10n.t("Temporary metrics"),
                    options: [
                        .init(
                            value: false, title: L10n.t("After the main metric"),
                            detail: L10n.t("Between the main and the second")),
                        .init(
                            value: true, title: L10n.t("Before the main metric"),
                            detail: L10n.t("The main one moves aside while it lasts")),
                    ],
                    selection: model.graphValue(\.temporaryBefore), greyed: model.mirrored
                ) { before in
                    HeaderPicture(model: model, picture: picture, config: everything(before: before), width: 360)
                }
            } header: {
                GroupHeader(L10n.t("Temporary metrics"))
            } footer: {
                Text(
                    model.hasPump
                        ? L10n.t(
                            "Temporary metrics are your pump's status and your last treatment. When there's no room for all, they take the place of the last metric, never of active insulin."
                        )
                        : L10n.t(
                            "The temporary metric is your last treatment. When there's no room for all, it takes the place of the last metric."
                        )
                ).formFooter()
            }
        }
    }

    private func everything(left: Bool? = nil, before: Bool? = nil) -> GraphConfig {
        var c = model.graph
        c.metricsShown = MetricSlot.allCases.count
        c.mainLeft = left ?? c.mainLeft
        c.temporaryBefore = before ?? c.temporaryBefore
        return c
    }
}

/// Time in Range Ring (from a metric that shows one): how every time in range ring looks: what its number counts, the
/// rewards, the colour order (drag, with its own Reset).
struct TirRingPage: View {
    let model: SettingsModel

    var body: some View {
        SettingPage(model: model, page: .ring) {
            SettingsPreview(model: model, example: .card(pump: model.sendsIob))
        } sections: {
            PreviewNote(users)
            Section {
                Picker(L10n.t("Number in the ring"), selection: model.graphValue(\.ringRange)) {
                    ForEach([TirRange.inRange, .tight], id: \.self) { r in
                        RowLabel(r == .tight ? L10n.t("Very good") : L10n.t("In range"), span(r)).padding(.vertical, 2)
                            .tag(r)
                    }
                }
                .pickerStyle(.radioGroup)
                .labelsHidden()
                .greyed(model.mirrored)
            } header: {
                GroupHeader(L10n.t("Number in the ring"))
            }
            Section {
                SwitchRow(
                    L10n.t("Rewards"),
                    L10n.t(
                        "Laurel from \(Percent.text(90)), flowers from \(Percent.text(95)), crown at \(Percent.text(100))"
                    ),
                    isOn: model.graphValue(\.ringMarks), greyed: model.mirrored, says: false)
            }
            Section {
                RingOrderList(order: model.graph.ringOrder) { o in model.updateGraph { $0.ringOrder = o } }
                    .greyed(model.mirrored)
                HStack {
                    Spacer()
                    Button(L10n.t("Reset Order")) { withAnimation(.snappy) { model.resetRingOrder() } }
                        .greyed(model.mirrored ?? .unless(model.ringOrderChanged, L10n.t("Nothing to reset")))
                }
            } header: {
                GroupHeader(L10n.t("Colour order"))
            } footer: {
                Text(
                    L10n.t(
                        "The ring's colours clockwise from 12 o'clock. Drag a range to move it, or Control-click it for Move Up and Move Down."
                    )
                )
                .formFooter()
            }
            SeeAlsoSection(links: [.pane(.readings, L10n.t("The ranges it counts"), model)])
        }
    }

    /// "70–179 mg/dL": the values the number counts.
    private func span(_ r: TirRange) -> String {
        let b = model.graph.bands, unit = model.unit
        return "\(unit.format(b.low))–\(unit.format(r == .tight ? b.tight : b.high - 1)) \(unit.symbol)"
    }

    /// Whose ring it is.
    private var users: String {
        let all = model.metrics
        return switch MetricSlot.allCases.filter({ all[$0.rawValue].kind == .tir }) {
        case [.main, .second]: L10n.t("Your main and second metrics use it: what you change here changes in both.")
        case [.main, .third]: L10n.t("Your main and third metrics use it: what you change here changes in both.")
        case [.second, .third]: L10n.t("Your second and third metrics use it: what you change here changes in both.")
        case [.main]: L10n.t("Your main metric uses it.")
        case [.second]: L10n.t("Your second metric uses it.")
        case [.third]: L10n.t("Your third metric uses it.")
        case []: L10n.t("None of your metrics shows time in range now.")
        default: L10n.t("All your metrics use it: what you change here changes in the three.")
        }
    }
}
