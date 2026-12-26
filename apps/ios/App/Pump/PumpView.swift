// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Insulin Pump: which pump, what it does now, what a person looks after on it, and what Sukrara says of it.
struct PumpView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        EveryMinute { now in
            List {
                if let care = model.pumpCare {
                    PumpNowSection(care: care, now: now)
                    PartsSection(care: care, now: now)
                    PumpWearerRows()
                    TheirPumpRow()
                    ClockSection(care: care)
                    ModeNamesSection(care: care)
                }
            }
        }
        .navigationTitle(Text(.pump("Insulin Pump")))
        .navigationBarTitleDisplayMode(.inline)
    }
}

extension PumpCare {
    /// Without a pump; nil = one is used.
    @MainActor var noPump: Greyed? { .unless(usesPump, .pump("Needs an insulin pump")) }
}

/// The pump, what it does now, and how old that is.
private struct PumpNowSection: View {
    let care: PumpCare
    let now: Date
    @Environment(AppModel.self) private var model

    var body: some View {
        let seconds = Int64(now.timeIntervalSince1970)
        let card = model.card(at: now).pump
        let use = model.pumpUse
        let says = PumpSays.of(model.pump, card: card, user: care.usesPump, chosen: chosen(use), now: seconds)
        Section {
            HStack(spacing: 14) {
                PumpPictureView(pump: use.pump, model: care.model)
                VStack(alignment: .leading, spacing: 2) {
                    Text(verbatim: name(says, use)).font(.headline)
                    if let state = state(says) {
                        HStack(alignment: .firstTextBaseline, spacing: 6) {
                            if case .doing(let state, _) = says, let kind = PumpPaneText.floor(state.kind) {
                                StateIcon(kind: kind).alignmentGuide(.firstTextBaseline) { $0[.bottom] - 3 }
                            }
                            Text(verbatim: state).font(.subheadline)
                        }
                    }
                    if let detail = detail(says) {
                        Text(verbatim: detail).font(.subheadline).foregroundStyle(.secondary)
                    }
                }
            }
            .accessibilityElement(children: .combine)
            if let glance = GlucoseCard.pumpGlance(card, now: seconds), let units = glance.beside {
                LabeledContent {
                    Text(verbatim: units).strikethrough(glance.struck).monospacedDigit()
                } label: {
                    Text(.pump("Active Insulin"))
                    if let counts = model.pump.status?.iob?.counts {
                        Text(verbatim: SetWords.sentence(PumpPageText.counts(counts)))
                    }
                }
            }
            if let apart = care.clockApartS {
                Label {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(verbatim: PumpText.clock(apartS: apart))
                        Text(.pump("Set it to this iPhone’s time: the pump’s basal follows its own clock."))
                            .font(.subheadline).foregroundStyle(.secondary)
                    }
                } icon: {
                    Image(systemName: "clock.badge.exclamationmark").foregroundStyle(Color.caution)
                }
            }
            if use.pump == .medtrum {
                NavigationLink {
                    MedtrumView()
                } label: {
                    Text(verbatim: "EasyView")
                }
            }
            NavigationLink {
                ChoosePumpView()
            } label: {
                Text(use.isAnswered || use.pump != nil ? .careLink("Change Pump") : .careLink("Choose Pump"))
                    .foregroundStyle(.tint)
            }
        } footer: {
            if let why = Words.why(use) {
                Text(verbatim: why)
            } else if let source = model.pump.source {
                Text(.pump("From \(PumpPageText.source(source.id)). Sukrara only reads the pump, it never changes it."))
            }
        }
    }

    /// The same as Settings › Source's: which pump, and why nothing of it is here.
    private func chosen(_ use: PumpFacts) -> SourceNow {
        var chosen = SourceNow(
            kind: care.now.glucose.map(PumpDesk.shared), pumpState: model.pump, account: use.account)
        chosen.pump = use.pump
        return chosen
    }

    private func name(_ says: PumpSays, _ use: PumpFacts) -> String {
        if says == .none { return PumpText.t("No Insulin Pump") }
        // one that nothing is heard of is called as it was chosen
        if care.model == nil, !model.isFollowing, let pump = use.pump { return Words.name(pump) }
        let whose: String? = model.isFollowing ? model.glucose.name ?? "" : nil
        return PumpPaneText.name(care.model, whose: whose)
    }

    private func state(_ says: PumpSays) -> String? {
        switch says {
        case .none, .arrives: nil
        case .noSource, .waiting: PumpText.t("Nothing from your pump yet")
        case .held: PumpText.t("Not shown")
        case .unread: PumpText.t("Sukrara can’t read it")
        case .old: PumpText.t("No new data")
        case .doing(let state, _): doing(state)
        case .auto: PumpText.t("\(PumpWords.of(care.model).auto) on")
        }
    }

    /// "Temp Target until 21:30".
    private func doing(_ state: PumpCard.State) -> String {
        let name = PumpPaneText.state(state, of: model.pump, model: care.model, look: model.look.config.pump)
        guard let end = state.end, end > Int64(now.timeIntervalSince1970) else { return name }
        return PumpText.t("\(name) until \(PumpText.time(end))")
    }

    private func detail(_ says: PumpSays) -> String? {
        switch says {
        case .none: PumpText.t("It shows here once a source that reads one is chosen.")
        case .noSource: PumpText.t("Choose where its data comes from in Source.")
        case .unread: PumpText.t("It still counts your infusion set’s days.")
        case .held, .waiting: nil
        case .old(let age): PumpText.t("Last data \(PumpPaneText.age(age)) ago")
        case .doing(_, let age), .auto(let age), .arrives(let age): PumpPaneText.updated(age)
        }
    }
}

/// What the pump does now, in the graph's own icon and colour, as on the Mac's pump page.
private struct StateIcon: View {
    let kind: FloorKind
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale
    @ScaledMetric(relativeTo: .subheadline) private var side: CGFloat = 18

    var body: some View {
        if let icon = PumpPreview.icon(kind, side: side, scale: scale, dark: scheme == .dark) {
            Image(decorative: icon, scale: scale)
        }
    }
}

/// The set, the insulin and the batteries, as the card's badges count them.
private struct PartsSection: View {
    let care: PumpCare
    let now: Date
    @Environment(AppModel.self) private var model

    var body: some View {
        let parts = model.card(at: now).pump?.parts ?? []
        Section {
            NavigationLink {
                SetView()
            } label: {
                row(.pump("Infusion Set"), SetView.summary(care))
            }
            .greyed(care.noPump)
            amount(.pump("Reservoir"), .insulin, parts)
            amount(.pump("Pump Battery"), .battery, parts)
            if parts.contains(where: { $0.kind == .controller }) {
                amount(.pump("Phone Battery"), .controller, parts)
            }
        } header: {
            Text(.pump("What You Look After"))
        }
    }

    private func row(_ title: LocalizedStringResource, _ value: String?) -> some View {
        LabeledContent {
            Text(verbatim: value ?? "")
        } label: {
            Text(title)
        }
    }

    private func amount(_ title: LocalizedStringResource, _ kind: PartKind, _ parts: [PumpCard.Part]) -> some View {
        let left = PumpPaneText.left(parts.first { $0.kind == kind })
        return LabeledContent {
            Text(verbatim: left ?? "")
        } label: {
            Text(title)
        }
        .greyed(care.noPump ?? .unless(left != nil, .pump("Your pump doesn’t send this")))
    }
}

/// *High That Won't Come Down*, on the pump's page and among the alerts.
struct HighCheckRow: View {
    @Environment(AppModel.self) private var model
    @State private var draft: Bool?
    @State private var problem: Problem?

    var body: some View {
        Toggle(
            isOn: Binding {
                draft ?? model.alerts.rules.highCheck
            } set: { on in
                draft = on
                Task {
                    var rules = model.alerts.rules
                    rules.highCheck = on
                    problem = await model.set(alerts: rules)
                    if draft == on { draft = nil }
                }
            }
        ) {
            Text(.pump("High That Won’t Come Down"))
        }
        .greyed(model.pumpCare.map { RingsView.greyed(model, $0) } ?? .notYet)
        .problemAlert($problem)
    }
}

/// The pump's own clock against this iPhone's.
private struct ClockSection: View {
    let care: PumpCare
    @Environment(AppModel.self) private var model
    @State private var problem: Problem?

    var body: some View {
        let why =
            care.noPump
            ?? .unless(care.isWearers, .pump("Only on the iPhone that reads your own glucose"))
            ?? (care.canRemind ? nil : .notYet)
            ?? .unless(care.now.use.clock != nil, .pump("Only CareLink tells a pump’s clock"))
        Section {
            Toggle(
                isOn: Binding {
                    care.kept.clockPrompt
                } set: { on in
                    Task { problem = model.settingProblem(await care.set(clockPrompt: on)) }
                }
            ) {
                Text(.pump("Tell Me When It Differs"))
            }
            .greyed(why)
            Picker(
                selection: Binding {
                    care.kept.clockApartMin
                } set: { minutes in
                    Task { problem = model.settingProblem(await care.set(clockApartMin: minutes)) }
                }
            ) {
                ForEach(SettingsSpec.clockApart.presets.map { Int($0) }, id: \.self) { minutes in
                    Text(verbatim: Durations.text(minutes)).tag(minutes)
                }
            } label: {
                Text(.pump("Difference Allowed"))
            }
            .greyed(why ?? .bySwitch(care.kept.clockPrompt))
        } header: {
            Text(.pump("Pump’s Clock"))
        } footer: {
            Text(.pump("After a trip or a change to summer time the pump keeps its old time until you set it."))
        }
        .problemAlert($problem)
    }
}

/// The person's own names for the pump's modes, on the card in place of the pump's.
private struct ModeNamesSection: View {
    let care: PumpCare
    @Environment(AppModel.self) private var model

    var body: some View {
        let why =
            care.noPump
            ?? .unless(!model.alerts.settingsFromThem, .pump("These come from their phone"))
        Section {
            ForEach([OverrideKind.less, .more, .sleep], id: \.self) { kind in
                ModeNameRow(kind: kind, title: PumpWords.of(care.model).status(kind).title).greyed(why)
            }
        } header: {
            Text(.pump("Mode Names"))
        } footer: {
            Text(.pump("A name of yours shows in place of the pump’s. Empty: the pump’s own."))
        }
    }
}

private struct ModeNameRow: View {
    let kind: OverrideKind
    let title: String
    @Environment(AppModel.self) private var model
    @State private var text: String?
    @State private var problem: Problem?
    @FocusState private var isTyping: Bool

    var body: some View {
        let kept = model.look.config.pump.modeNames[kind] ?? ""
        LabeledContent {
            VStack(alignment: .trailing, spacing: 2) {
                TextField(
                    text: Binding {
                        text ?? kept
                    } set: {
                        text = $0
                    }, prompt: Text(verbatim: title)
                ) {
                    Text(verbatim: title)
                }
                .multilineTextAlignment(.trailing)
                .submitLabel(.done)
                .focused($isTyping)
                if let text, !Self.isGood(text) {
                    Text(.pump("Use at least one letter")).font(.footnote).foregroundStyle(Color.low)
                }
            }
        } label: {
            Text(verbatim: title)
        }
        .onChange(of: isTyping) { _, typing in if !typing { keep() } }
        .problemAlert($problem)
    }

    /// "120" beside the glucose would read as a glucose or a goal.
    private static func isGood(_ text: String) -> Bool {
        let name = text.trimmingCharacters(in: .whitespaces)
        return name.isEmpty || PumpLook.isModeName(name)
    }

    private func keep() {
        guard let text, Self.isGood(text) else { return self.text = nil }
        let name = text.trimmingCharacters(in: .whitespaces)
        var look = model.look
        look.config.pump.modeNames[kind] = name.isEmpty ? nil : name
        guard look != model.look else { return self.text = nil }
        Task {
            problem = await model.set(look: look)
            self.text = nil
        }
    }
}
