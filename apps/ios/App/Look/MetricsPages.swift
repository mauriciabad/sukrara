// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Metrics: what stands beside the glucose on every card.
struct MetricsView: View {
    @Environment(AppModel.self) private var model
    @State private var isResetting = false

    var body: some View {
        LookPage(title: Text("Metrics")) { draft, theirs in
            let look = draft.look.wrappedValue
            yours(look)
            temporary(look)
            Section {
                PageRow(title: L10n.t("Metrics Shown"), line: MetricWords.shownRow(look.config)) {
                    MetricsShownPage()
                } picture: {
                }
                PageRow(title: L10n.t("Metrics Order"), line: MetricWords.orderRow(look.config)) {
                    MetricsOrderPage()
                } picture: {
                }
            } header: {
                Text(verbatim: L10n.t("All metrics"))
            } footer: {
                if let theirs { Text(theirs.reason) }
            }
            Section {
                NavigationLink(destination: GuidePage()) { Text(verbatim: GuideText.title) }
                Button(role: .destructive) {
                    isResetting = true
                } label: {
                    Text(verbatim: L10n.t("Reset Metrics…"))
                }
                .greyed(theirs ?? .unless(look.config.metricsChanged, "\(L10n.t("Nothing to reset"))"))
                .confirmationDialog(
                    Text(verbatim: L10n.t("Reset the metrics?")), isPresented: $isResetting,
                    titleVisibility: .visible
                ) {
                    Button(role: .destructive) {
                        draft.look.wrappedValue.config.resetMetrics()
                    } label: {
                        Text(verbatim: L10n.t("Reset"))
                    }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(
                        verbatim: L10n.t(
                            "The metrics, which ones show and in which order, the last treatment and the time in range ring go back to their defaults. Your ranges stay."
                        ))
                }
            }
        }
    }

    private func yours(_ look: LookFacts) -> some View {
        let metrics = look.config.metrics(sendsIob: model.sendsIob)
        // counted over what the card counts: the days this iPhone holds
        let numbers = SlotNumbers.of(
            model.readings, now: model.now.timeIntervalSince1970, configs: [look.config])
        return Section {
            ForEach(MetricSlot.allCases) { slot in
                let metric = metrics[slot.rawValue]
                PageRow(title: slot.title, line: summary(metric, numbers)) {
                    MetricPage(slot: slot)
                } picture: {
                    MetricPicture(picture: .metric(metric, rank: slot.rawValue), look: look)
                }
            }
        } header: {
            Text(verbatim: L10n.t("Your metrics"))
        }
    }

    /// What a metric shows and its period, and why the card doesn't draw it while its readings are too few.
    private func summary(_ metric: RingSpec, _ numbers: SlotNumbers) -> String {
        guard metric.kind != .iob, let need = numbers.need(metric.window) else {
            return MetricWords.summary(metric)
        }
        return "\(MetricWords.summary(metric))\n"
            + MetricNeed(have: need.have, window: metric.window, need: need.need).text
    }

    private func temporary(_ look: LookFacts) -> some View {
        Section {
            PageRow(
                title: L10n.t("Pump Status"), line: L10n.t("Insulin suspended or stopped, and modes"),
                greyed: model.pumpNeeds
            ) {
                PumpStatusPage()
            } picture: {
                MetricPicture(picture: .status(.paused), look: look)
            }
            PageRow(title: L10n.t("Last Treatment"), line: lastLine(look.config.lastOn)) {
                LastTreatmentPage()
            } picture: {
                MetricPicture(picture: .lastLogged(pump: model.sendsIob), look: look)
            }
        } header: {
            Text(verbatim: L10n.t("Temporary metrics"))
        }
    }

    private func lastLine(_ isOn: Bool) -> String {
        guard isOn else { return L10n.t("Off") }
        return model.sendsIob
            ? L10n.t("For a while after you log carbs")
            : L10n.t("For a while after you log insulin or carbs")
    }
}

/// A metric's page: what it shows, over how long, how strong, and the way to how its ring looks.
struct MetricPage: View {
    let slot: MetricSlot
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(title: Text(verbatim: slot.title), shows: shown, note: note) { draft, theirs in
            let look = draft.look.wrappedValue
            let all = look.config.metrics(sendsIob: model.sendsIob)
            let now = all[slot.rawValue]
            Section {
                ForEach(SlotKind.allCases, id: \.self) { kind in
                    let isInsulin = kind == .iob
                    ChoiceRow(
                        title: MetricWords.name(kind), line: line(kind, all, look.unit),
                        isChosen: kind == now.kind,
                        greyed: theirs, says: isInsulin ? model.insulinNeeds : nil
                    ) {
                        set(all.showing(kind, at: slot), draft)
                    } picture: {
                        MetricPicture(
                            picture: .metric(kind == now.kind ? now : all.showing(kind, at: slot)), look: look)
                    }
                }
            } header: {
                Text(verbatim: L10n.t("What it shows"))
            } footer: {
                if let theirs { Text(theirs.reason) }
            }
            only(now, all, draft, theirs)
            if now.kind == .tir {
                Section {
                    PageRow(title: L10n.t("Time in Range Ring"), line: L10n.t("Number, rewards and colours")) {
                        RingPage()
                    } picture: {
                    }
                } header: {
                    Text(verbatim: L10n.t("How it looks"))
                }
            }
        }
    }

    private func set(_ metric: RingSpec, _ draft: Bindable<LookDraft>) {
        draft.look.wrappedValue.config.setMetric(slot, metric, sendsIob: model.sendsIob)
    }

    /// Where another metric has active insulin, choosing it here swaps the two.
    private func line(_ kind: SlotKind, _ all: [RingSpec], _ unit: GlucoseUnit) -> String {
        guard kind == .iob, model.insulinNeeds == nil,
            let other = MetricSlot.allCases.first(where: { $0 != slot && all[$0.rawValue].kind == .iob })
        else { return MetricWords.detail(kind, unit: unit) }
        return other.swap
    }

    @ViewBuilder private func only(
        _ now: RingSpec, _ all: [RingSpec], _ draft: Bindable<LookDraft>, _ theirs: Greyed?
    ) -> some View {
        let isInsulin = now.kind == .iob
        let noDim =
            Greyed.unless(slot.dims, "\(L10n.t("The main metric is never dimmed"))")
            ?? .unless(!isInsulin, "\(L10n.t("Active insulin is never dimmed"))")
        if isInsulin {
            Section {
                PageRow(
                    title: L10n.t("Active Insulin Shape"),
                    line: InsulinShapePage.summary(draft.look.wrappedValue.config.pump)
                ) {
                    InsulinShapePage()
                } picture: {
                    let pump = draft.look.wrappedValue.config.pump
                    InsulinShape(kind: pump.shape, scale: pump.scale)
                }
            }
        }
        Section {
            if isInsulin {
                LabeledContent {
                    Text(verbatim: "–")
                } label: {
                    label(L10n.t("Period"), L10n.t("Active insulin is always now"))
                }
                .greyed(Greyed(reason: "\(L10n.t("Active insulin is always now"))"))
            } else {
                NavigationLink {
                    PeriodPage(slot: slot)
                } label: {
                    LabeledContent {
                        Text(verbatim: MetricWords.period(now))
                    } label: {
                        label(L10n.t("Period"), L10n.t("The days it counts, up to now"))
                    }
                }
            }
            Toggle(
                isOn: Binding {
                    now.faded && noDim == nil
                } set: { isOn in
                    var metric = now
                    metric.faded = isOn
                    set(metric, draft)
                }
            ) {
                label(
                    L10n.t("Dimmed"),
                    noDim.map { String(localized: $0.reason) } ?? L10n.t("Lighter than the main metric"))
            }
            .greyed(noDim ?? theirs)
        } header: {
            Text(verbatim: L10n.t("Only this metric"))
        }
    }

    @ViewBuilder private func label(_ title: String, _ line: String) -> some View {
        Text(verbatim: title)
        Text(verbatim: line)
    }

    /// Enough metrics to see this one, the third smaller than the card would.
    private func shown(_ config: GraphConfig) -> GraphConfig {
        var config = config
        config.metricsShown = max(config.metricsShown, slot.rawValue + 1)
        if slot == .third { config.metricsSmaller = true }
        return config
    }

    /// Where it shows, when home doesn't show it.
    private func note(_ config: GraphConfig) -> String? {
        let count = config.metricsShown
        if slot.rawValue >= count {
            return L10n.t("Home doesn't show it now. Metrics Shown: \(MetricWords.shown(count).title)")
        }
        let fits = ExampleCard.fits(config, pump: model.sendsIob, surface: .settingsExample)
        guard slot == .third, fits < MetricSlot.allCases.count, !config.metricsSmaller else {
            return nil
        }
        return L10n.t(
            "Home has room for \(String(fits)). The third shows where there is more, as on a wide widget."
        )
    }
}

/// The days a metric counts. One that another metric of its kind shows can't be chosen: a metric is never there twice.
private struct PeriodPage: View {
    let slot: MetricSlot
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(title: Text(verbatim: L10n.t("Period"))) { draft, theirs in
            let all = draft.look.wrappedValue.config.metrics(sendsIob: model.sendsIob)
            let now = all[slot.rawValue]
            let windows = Set(GraphConfig.windowSpec(now.kind).presets + [now.window]).sorted()
            Section {
                ForEach(windows, id: \.self) { window in
                    ChoiceRow(
                        title: MetricNeed.period(window), isChosen: window == now.window, greyed: theirs,
                        says: all.shows(now.kind, window, but: slot).map { Greyed(reason: "\($0.taken)") }
                    ) {
                        var metric = now
                        metric.window = window
                        draft.look.wrappedValue.config.setMetric(slot, metric, sendsIob: model.sendsIob)
                    }
                }
            } header: {
                Text(verbatim: "\(slot.title) · \(MetricWords.name(now.kind))")
            } footer: {
                Text(verbatim: L10n.t("The days it counts, up to now"))
            }
        }
    }
}

/// Metrics › Pump Status: which of the pump's statuses show beside the glucose while they last.
struct PumpStatusPage: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let source = model.pump.source
        let words = PumpWords.of(source?.model)
        let sent = source.map(PumpWords.sends)
        let mine = PumpLook.statuses.filter { sent?.contains($0) ?? true }
        let others = PumpLook.statuses.filter { !mine.contains($0) }
        LookPage(title: Text(verbatim: L10n.t("Pump Status")), example: .card(pump: true, .suspended)) {
            draft, theirs in
            Section {
                row(
                    .stopped, words, draft, Greyed(reason: "\(L10n.t("Always shown: it needs you"))"),
                    says: true)
                ForEach(mine, id: \.self) { row($0, words, draft, model.pumpNeeds ?? theirs) }
            } header: {
                Text(verbatim: L10n.t("Shows beside your glucose while it lasts"))
            } footer: {
                if let why = model.pumpNeeds ?? theirs { Text(why.reason) }
            }
            if !others.isEmpty {
                let why = Greyed(reason: "\(PumpWords.notSent(model.pumpName))")
                Section {
                    ForEach(others, id: \.self) { row($0, .plain, draft, why) }
                } header: {
                    Text(verbatim: L10n.t("On other pumps"))
                } footer: {
                    Text(why.reason)
                }
            }
        }
    }

    private func row(
        _ kind: OverrideKind, _ words: PumpWords, _ draft: Bindable<LookDraft>, _ why: Greyed?,
        says: Bool = false
    ) -> some View {
        let (title, line) = words.status(kind)
        let look = draft.look.wrappedValue
        return Toggle(
            isOn: kind == .stopped
                ? .constant(true)
                : Binding {
                    draft.look.wrappedValue.config.pump.statuses.contains(kind)
                } set: { isOn in
                    if isOn {
                        draft.look.wrappedValue.config.pump.statuses.insert(kind)
                    } else {
                        draft.look.wrappedValue.config.pump.statuses.remove(kind)
                    }
                }
        ) {
            HStack(spacing: 14) {
                MetricPicture(picture: .status(kind, name: kind == .less ? words.less : nil), look: look)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: title)
                    Text(verbatim: line).font(.subheadline).foregroundStyle(.secondary)
                    if says, let why { Text(why.reason).font(.subheadline) }
                }
            }
        }
        .greyed(why)
    }
}

/// Metrics › Last Treatment: its switch, and how long rapid insulin and carbs show.
struct LastTreatmentPage: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(
            title: Text(verbatim: L10n.t("Last Treatment")),
            example: .card(pump: model.sendsIob, .treated)
        ) {
            draft, theirs in
            let config = draft.look.config
            let off = theirs ?? .bySwitch(config.wrappedValue.lastOn)
            let inPump = Greyed.unless(
                !model.sendsIob, "\(L10n.t("Your boluses are already in active insulin"))")
            Section {
                Toggle(isOn: config.lastOn) { Text(verbatim: L10n.t("Show the last treatment")) }.greyed(
                    theirs)
            } footer: {
                Text(
                    verbatim: L10n.t(
                        "How long ago it was and how much. The ring is what's left of its automatic mute."))
            }
            Section {
                hours(
                    L10n.t("Rapid insulin"),
                    inPump.map { String(localized: $0.reason) } ?? L10n.t("About as long as it works"),
                    SettingsSpec.rapidHours, config.lastShown.rapid, inPump ?? off)
                hours(
                    L10n.t("Carbs"), L10n.t("At most: a small amount shows for less time"),
                    SettingsSpec.carbsHours,
                    config.lastShown.carbs, off)
            } header: {
                Text(verbatim: L10n.t("How long it shows"))
            } footer: {
                if let theirs {
                    Text(theirs.reason)
                } else {
                    Text(verbatim: L10n.t("Long-acting insulin and notes show on the graph, not here."))
                }
            }
        }
    }

    private func hours(
        _ title: String, _ line: String, _ spec: NumberSpec, _ seconds: Binding<TimeInterval>,
        _ why: Greyed?
    ) -> some View {
        Picker(selection: seconds) {
            ForEach(Set(spec.presets.map { $0 * 3600 } + [seconds.wrappedValue]).sorted(), id: \.self) {
                choice in
                Text(verbatim: Durations.text(Int((choice / 60).rounded()))).tag(choice)
            }
        } label: {
            Text(verbatim: title)
            Text(verbatim: line)
        }
        .greyed(why)
    }
}

/// The glucose and what stands beside it, as wide as its row.
private struct HeaderPicture: View {
    let picture: ExampleCard.Picture
    let look: LookFacts
    let config: GraphConfig
    @Environment(AppModel.self) private var model

    var body: some View {
        ExamplePicture(
            picture: picture, config: config, unit: look.unit, quiet: model.exampleQuiet, width: 300)
    }
}

/// Metrics › Metrics Shown: how many, and what happens when they don't fit.
struct MetricsShownPage: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        LookPage(title: Text(verbatim: L10n.t("Metrics Shown"))) { draft, theirs in
            let look = draft.look.wrappedValue
            Section {
                ForEach(MetricWords.choices, id: \.self) { count in
                    let (title, line) = MetricWords.shown(count)
                    ChoiceRow(
                        title: title, line: line, isChosen: count == look.config.metricsShown, greyed: theirs,
                        isWide: true
                    ) {
                        draft.look.wrappedValue.config.metricsShown = count
                    } picture: {
                        HeaderPicture(
                            picture: .header(pump: model.sendsIob), look: look, config: with(look.config, count))
                    }
                }
            } footer: {
                if let theirs { Text(theirs.reason) } else { Text("As many as fit beside the glucose.") }
            }
            // each device's own: it goes by its screen
            Section {
                ForEach([false, true], id: \.self) { isSmaller in
                    ChoiceRow(
                        title: isSmaller ? L10n.t("Make them smaller") : L10n.t("Show fewer"),
                        line: isSmaller
                            ? L10n.t("All show, with your glucose smaller too")
                            : L10n.t("Your glucose stays big"),
                        isRecommended: !isSmaller, isChosen: isSmaller == look.config.metricsSmaller,
                        isWide: true
                    ) {
                        draft.look.wrappedValue.config.metricsSmaller = isSmaller
                    } picture: {
                        HeaderPicture(
                            picture: .header(pump: model.sendsIob, all: false), look: look,
                            config: with(look.config, MetricSlot.allCases.count, isSmaller: isSmaller))
                    }
                }
            } header: {
                Text(verbatim: L10n.t("When they don't fit"))
            }
        }
    }

    private func with(_ config: GraphConfig, _ count: Int, isSmaller: Bool = false) -> GraphConfig {
        var config = config
        (config.metricsShown, config.metricsSmaller) = (count, isSmaller)
        return config
    }
}

/// Metrics › Metrics Order. The preview has them all at once, with a temporary one: the order is what it is about.
struct MetricsOrderPage: View {
    @Environment(AppModel.self) private var model

    private var picture: ExampleCard.Picture {
        .header(pump: model.sendsIob, model.sendsIob ? .suspended : .treated)
    }

    var body: some View {
        LookPage(
            title: Text(verbatim: L10n.t("Metrics Order")), example: picture, shows: { all($0) },
            note: { _ in L10n.t("All of them, to see the order.") }
        ) { draft, theirs in
            let look = draft.look.wrappedValue
            Section {
                ForEach([false, true], id: \.self) { isLeft in
                    ChoiceRow(
                        title: isLeft ? L10n.t("On the left") : L10n.t("On the right"),
                        line: isLeft
                            ? L10n.t("Beside your glucose, the others to its right")
                            : L10n.t("The others to its left"),
                        isChosen: isLeft == look.config.mainLeft, greyed: theirs, isWide: true
                    ) {
                        draft.look.wrappedValue.config.mainLeft = isLeft
                    } picture: {
                        HeaderPicture(picture: picture, look: look, config: all(look.config, isLeft: isLeft))
                    }
                }
            } header: {
                Text(verbatim: L10n.t("Main metric"))
            } footer: {
                if let theirs { Text(theirs.reason) }
            }
            Section {
                ForEach([false, true], id: \.self) { isBefore in
                    ChoiceRow(
                        title: isBefore ? L10n.t("Before the main metric") : L10n.t("After the main metric"),
                        line: isBefore
                            ? L10n.t("The main one moves aside while it lasts")
                            : L10n.t("Between the main and the second"),
                        isChosen: isBefore == look.config.temporaryBefore, greyed: theirs, isWide: true
                    ) {
                        draft.look.wrappedValue.config.temporaryBefore = isBefore
                    } picture: {
                        HeaderPicture(
                            picture: picture, look: look, config: all(look.config, isBefore: isBefore))
                    }
                }
            } header: {
                Text(verbatim: L10n.t("Temporary metrics"))
            } footer: {
                Text(
                    verbatim: model.pump.source != nil
                        ? L10n.t(
                            "Temporary metrics are your pump's status and your last treatment. When there's no room for all, they take the place of the last metric, never of active insulin."
                        )
                        : L10n.t(
                            "The temporary metric is your last treatment. When there's no room for all, it takes the place of the last metric."
                        ))
            }
        }
    }

    private func all(_ config: GraphConfig, isLeft: Bool? = nil, isBefore: Bool? = nil) -> GraphConfig {
        var config = config
        config.metricsShown = MetricSlot.allCases.count
        config.mainLeft = isLeft ?? config.mainLeft
        config.temporaryBefore = isBefore ?? config.temporaryBefore
        return config
    }
}

/// Time in Range Ring: how every one looks: its number, the rewards, the order of its colours.
struct RingPage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        LookPage(title: Text(verbatim: L10n.t("Time in Range Ring")), note: users) { draft, theirs in
            let look = draft.look.wrappedValue
            Section {
                ForEach([TirRange.inRange, .tight], id: \.self) { range in
                    ChoiceRow(
                        title: range == .tight ? L10n.t("Very good") : L10n.t("In range"),
                        line: span(range, look),
                        isChosen: range == look.config.ringRange, greyed: theirs
                    ) {
                        draft.look.wrappedValue.config.ringRange = range
                    } picture: {
                        MetricPicture(picture: .metric(ring(look)), look: with(range, look))
                    }
                }
            } header: {
                Text(verbatim: L10n.t("Number in the ring"))
            } footer: {
                if let theirs { Text(theirs.reason) }
            }
            Section {
                Toggle(isOn: draft.look.config.ringMarks) {
                    Text(verbatim: L10n.t("Rewards"))
                    Text(
                        verbatim: L10n.t(
                            "Laurel from \(Percent.text(90)), flowers from \(Percent.text(95)), crown at \(Percent.text(100))"
                        ))
                }
                .greyed(theirs)
                RewardExamples(config: look.config, unit: look.unit)
            }
            Section {
                ForEach(look.config.ringOrder, id: \.self) { band in
                    HStack(spacing: 14) {
                        Circle().fill(Color(cgColor: band.color(dark: scheme == .dark))).frame(
                            width: 14, height: 14
                        )
                        .accessibilityHidden(true)
                        Text(verbatim: RingOrder.name(band))
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityActions {
                        if theirs == nil {
                            Button("Move Up") { step(band, by: -1, draft) }
                            Button("Move Down") { step(band, by: 1, draft) }
                        }
                    }
                    .moveDisabled(theirs != nil)
                    .greyed(theirs)
                }
                .onMove { from, to in
                    draft.look.wrappedValue.config.ringOrder = RingOrder.move(
                        look.config.ringOrder, from: from, to: to)
                }
                Button {
                    withAnimation { draft.look.wrappedValue.config.ringOrder = GraphConfig().ringOrder }
                } label: {
                    Text(verbatim: L10n.t("Reset Order"))
                }
                .greyed(
                    theirs
                        ?? .unless(
                            look.config.ringOrder != GraphConfig().ringOrder, "\(L10n.t("Nothing to reset"))"))
            } header: {
                Text(verbatim: L10n.t("Colour order"))
            } footer: {
                Text(
                    verbatim: L10n.t(
                        "The ring's colours clockwise from 12 o'clock. Touch and hold a range, then drag it."))
            }
        }
    }

    private func step(_ band: Band, by places: Int, _ draft: Bindable<LookDraft>) {
        let order = draft.look.wrappedValue.config.ringOrder
        guard let index = order.firstIndex(of: band) else { return }
        draft.look.wrappedValue.config.ringOrder = RingOrder.step(order, index, by: places)
    }

    /// The first ring there is, else the standard one.
    private func ring(_ look: LookFacts) -> RingSpec {
        look.config.metrics(sendsIob: model.sendsIob).first { $0.kind == .tir }
            ?? GraphConfig.defaultSlots[0]
    }

    private func with(_ range: TirRange, _ look: LookFacts) -> LookFacts {
        var look = look
        look.config.ringRange = range
        return look
    }

    /// "70–179 mg/dL": the values the number counts.
    private func span(_ range: TirRange, _ look: LookFacts) -> String {
        let (bands, unit) = (look.config.bands, look.unit)
        return
            "\(unit.format(bands.low))–\(unit.format(range == .tight ? bands.tight : bands.high - 1)) \(unit.symbol)"
    }

    /// Which metrics show one.
    private func users(_ config: GraphConfig) -> String? {
        let all = config.metrics(sendsIob: model.sendsIob)
        return switch all.count(where: { $0.kind == .tir }) {
        case 0: L10n.t("None of your metrics shows time in range now.")
        case 1: L10n.t("One of your metrics shows it.")
        case let count:
            L10n.t("\(String(count)) of your metrics show it: what you change here changes in all.")
        }
    }
}
