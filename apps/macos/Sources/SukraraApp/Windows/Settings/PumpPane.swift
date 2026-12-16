// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › Pump (docs/50 "Settings"; Android's Settings › Insulin pump the same): *I use an insulin pump* while no
/// pump is linked (off: the switch alone, with what it does), then Active insulin (*Shape* as tiles drawn by the
/// renderer with *How to read it*, *Automatic corrections* where the source tells them apart, *Time counted*, *Full at*
/// with her own shape under each choice), what the badges say, her names for the modes, the graph (the line's icons,
/// the bands, insulin flowing, mute lines) and active insulin in the menu bar. Outside Custom the mirrored rows are
/// read-only with where they come from.
struct PumpPane: View {
    @Bindable var model: SettingsModel
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var look: PumpLook { model.graph.pump }
    private var state: PumpState { model.pumpState() }
    private var now: Int64 { Int64(Date().timeIntervalSince1970) }
    private var params: PumpParams { model.pumpParams() }
    private var linked: Bool { state.source != nil }
    private var usual: Double? { state.now(now, params: params)?.usual }
    private var shownUsual: Double { usual ?? PumpPreview.typicalUsual }
    /// Her shape now, else the tiles' moment (2u active, her usual going in).
    private var preview: PumpCard {
        if var c = PumpCard.of(state, now: now, params: params) {
            // its active insulin and rate, no state over it
            c.states = []
            c.bolus = nil
            c.extended = nil
            c.chart = nil
            return c
        }
        return PumpPreview.card(now: now, iob: PumpPreview.tileIob, rate: shownUsual, usual: shownUsual)
    }
    private var ro: Bool { !model.editable }
    private var dark: Bool { scheme == .dark }
    private var words: CardWords { .current }

    var body: some View {
        Form {
            if !linked {
                Section {
                    Toggle(L10n.t("I use an insulin pump"), isOn: $model.pumpUser)
                } footer: {
                    Text(
                        model.pumpUser
                            ? L10n.t("No pump linked yet: these settings apply once its data comes to Sukrara.")
                            : L10n.t(
                                "On: the card shows your pump's active insulin, its state and its parts once its data comes to Sukrara."
                            )
                    )
                    .formFooter()
                }
            }
            EasyViewSection(model: model.easyView)
            if linked || model.pumpUser {
                SettingsFromSection(model: model)
                activeSection
                howToRead
                fullSection
                badgesSection
                modesSection
                graphSection
                Section {
                    Toggle(L10n.t("Active insulin in the menu bar"), isOn: $model.menubarPumpIob)
                } footer: {
                    Text(L10n.t("Beside the glucose: 124 2.4u")).formFooter()
                }
            }
        }
        .formStyle(.grouped)
        .animation(reduceMotion ? nil : .snappy, value: model.pumpUser)
    }

    // MARK: pictures

    private func shape(_ card: PumpCard, _ kind: PumpShapeKind, full: Double?, side: CGFloat) -> some View {
        let ground =
            NSColor.controlBackgroundColor.usingColorSpace(.sRGB)?.cgColor ?? CGColor(gray: dark ? 0.15 : 1, alpha: 1)
        return Group {
            if let img = PumpPreview.image(
                card, kind: kind, fullFixed: full, now: now, words: words, side: side, scale: scale, ground: ground,
                dark: dark)
            {
                Image(decorative: img, scale: scale)
            } else {
                Color.clear
            }
        }
        .frame(width: side, height: side)
        .accessibilityHidden(true)
    }

    private func floorIcon(_ kind: FloorKind) -> some View {
        Group {
            if let img = PumpPreview.floorIcon(kind, side: 16, scale: scale, dark: dark) {
                Image(decorative: img, scale: scale)
            }
        }
        .frame(width: 16, height: 16)
        .accessibilityHidden(true)
    }

    // MARK: sections

    private var activeSection: some View {
        Section {
            HStack(spacing: 12) {
                ForEach(PumpShapeKind.allCases, id: \.self) { k in
                    tile(k)
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityLabel(L10n.t("Shape"))
            if state.source?.caps.separatesAutoBoluses == true {
                if ro {
                    LabeledContent(L10n.t("Automatic corrections")) {
                        ReadOnlyValue(value: correctionsLine(look.corrections), source: model.mirrorSource)
                    }
                } else {
                    Toggle(
                        isOn: Binding(get: { look.corrections }, set: { v in model.updatePump { $0.corrections = v } })
                    ) {
                        Text(L10n.t("Automatic corrections"))
                        Text(correctionsLine(look.corrections))
                    }
                }
            }
            NumberSettingRow(
                label: L10n.t("Time counted"), format: SettingsSpec.rateWindow,
                value: Binding(
                    get: { Double(look.windowMin) },
                    set: { v in model.updatePump { $0.windowMin = Int(v.rounded()) } }),
                readOnly: ro, source: model.mirrorSource)
        } header: {
            Text(L10n.t("Active insulin"))
        }
    }

    private func tile(_ k: PumpShapeKind) -> some View {
        let on = model.pumpShape == k
        return Button {
            withAnimation(.snappy) { model.pumpShape = k }
            NSHapticFeedbackManager.defaultPerformer.perform(.alignment, performanceTime: .default)
        } label: {
            VStack(spacing: 6) {
                shape(preview, k, full: look.fullFixed, side: 72)
                HStack(spacing: 6) {
                    Image(systemName: on ? "largecircle.fill.circle" : "circle")
                        .foregroundStyle(on ? Color.accentColor : .secondary)
                    Text(k == .drop ? L10n.t("Drop") : L10n.t("Cookie")).fontWeight(on ? .semibold : .regular)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(10)
            .background(RoundedRectangle(cornerRadius: 12).fill(.quaternary.opacity(0.5)))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(on ? Color.accentColor : .clear, lineWidth: 2))
            .contentShape(RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(k == .drop ? L10n.t("Drop") : L10n.t("Cookie"))
        .accessibilityAddTraits(on ? [.isSelected] : [])
    }

    private func correctionsLine(_ on: Bool) -> String {
        guard on else { return L10n.t("Basal only") }
        // Adds what the title doesn't: only an AAPS-style source's own word (SMBs).
        return state.source?.algorithm == .phone ? L10n.t("SMBs counted in the rate") : L10n.t("Counted in the rate")
    }

    private var howToRead: some View {
        Section {
            Grid(alignment: .center, horizontalSpacing: 4, verticalSpacing: 4) {
                GridRow {
                    Text(L10n.t("Pump giving now")).font(.caption.weight(.semibold))
                    ForEach(PumpPreview.columns, id: \.self) { v in
                        Text(v == 0 ? "0" : "\(v.formatted())u").font(.caption).foregroundStyle(.secondary)
                    }
                }
                ForEach(PumpPreview.rows.indices, id: \.self) { r in
                    GridRow {
                        Text(rowName(r)).font(.caption).foregroundStyle(.secondary)
                            .gridColumnAlignment(.leading)
                        ForEach(PumpPreview.columns.indices, id: \.self) { c in
                            shape(
                                PumpPreview.cell(now: now, row: r, col: c, usual: shownUsual), look.shape, full: nil,
                                side: 54)
                        }
                    }
                }
            }
            HStack {
                ForEach(PumpPreview.Other.allCases, id: \.self) { o in
                    VStack(spacing: 2) {
                        shape(PumpPreview.other(now: now, o, usual: shownUsual), look.shape, full: nil, side: 46)
                        Text(otherName(o)).font(.caption).foregroundStyle(.secondary)
                    }
                    .frame(maxWidth: .infinity)
                }
            }
        } header: {
            Text(L10n.t("How to read it"))
        } footer: {
            Text(
                L10n.t(
                    "Active insulin grows to the right. The number is your active insulin; under it, smaller: what the pump is giving per hour."
                )
            )
            .formFooter()
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            L10n.t(
                "How to read it: the fill darkens as active insulin grows; the point grows as the pump gives more. Paused and stopped are octagons; no data is a dashed outline."
            ))
    }

    private func rowName(_ r: Int) -> String {
        [L10n.t("None"), L10n.t("Low"), L10n.t("Usual"), L10n.t("A lot")][r]
    }

    private func otherName(_ o: PumpPreview.Other) -> String {
        switch o {
        case .bolus: L10n.t("Bolus")
        case .paused: L10n.t("Paused")
        case .stopped: L10n.t("Stopped")
        case .noData: L10n.t("No data")
        }
    }

    private func rate(_ v: Double) -> String { "\(String(format: "%.2f", v)) u/h" }

    private var fullSection: some View {
        Section {
            if ro {
                LabeledContent(L10n.t("Full at")) {
                    ReadOnlyValue(
                        value: look.fullFixed.map(rate) ?? L10n.t("Twice your usual"), source: model.mirrorSource)
                }
            } else {
                Picker(
                    L10n.t("Full at"),
                    selection: Binding(
                        get: { look.fullFixed != nil },
                        set: { fixed in
                            model.updatePump {
                                // a fixed rate starts at twice her usual (the rate the shape fills at now)
                                $0.fullFixed =
                                    fixed ? SettingsSpec.rateFixed.coerce(2 * shownUsual) : nil
                            }
                        })
                ) {
                    HStack {
                        shape(preview, look.shape, full: nil, side: 32)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(L10n.t("Twice your usual"))
                            Text(usual.map { rate(2 * $0) } ?? L10n.t("Needs a day of pump data"))
                                .font(.callout).foregroundStyle(.secondary)
                        }
                    }
                    .tag(false)
                    HStack {
                        shape(preview, look.shape, full: look.fullFixed ?? SettingsSpec.rateFixed.default, side: 32)
                        Text(L10n.t("A fixed rate"))
                    }
                    .tag(true)
                }
                .pickerStyle(.radioGroup)
                if look.fullFixed != nil {
                    NumberSettingRow(
                        label: L10n.t("Fixed rate"), format: SettingsSpec.rateFixed,
                        value: Binding(
                            get: { look.fullFixed ?? SettingsSpec.rateFixed.default },
                            set: { v in model.updatePump { $0.fullFixed = v } }))
                }
            }
        } header: {
            Text(L10n.t("Full at"))
        } footer: {
            Text(
                "\(usual.map { L10n.t("Your usual: \(rate($0))") } ?? L10n.t("Your usual: not known yet")) · \(state.maxBasal.map { L10n.t("The pump's maximum: \(rate($0))") } ?? L10n.t("The pump's maximum: the source doesn't send it"))"
            )
            .formFooter()
        }
    }

    private var badgesSection: some View {
        Section {
            if ro {
                LabeledContent(L10n.t("Insulin and battery show")) {
                    ReadOnlyValue(value: badgeName(look.badges), source: model.mirrorSource)
                }
            } else {
                Picker(
                    L10n.t("Insulin and battery show"),
                    selection: Binding(get: { look.badges }, set: { v in model.updatePump { $0.badges = v } })
                ) {
                    ForEach(BadgeFormat.allCases, id: \.self) { f in
                        VStack(alignment: .leading, spacing: 1) {
                            Text(badgeName(f))
                            Text(badgeExample(f)).font(.callout).foregroundStyle(.secondary)
                        }
                        .tag(f)
                    }
                }
                .pickerStyle(.radioGroup)
            }
        } header: {
            Text(L10n.t("Badges"))
        }
    }

    private func badgeName(_ f: BadgeFormat) -> String {
        switch f {
        case .both: L10n.t("Both")
        case .units: L10n.t("Amount")
        case .time: L10n.t("Time left")
        case .timeFirst: L10n.t("Time first")
        }
    }

    /// What an insulin badge says with `f`: the choice's own picture in words.
    private func badgeExample(_ f: BadgeFormat) -> String {
        switch f {
        case .both: "112u · 2d"
        case .units: "112u"
        case .time: "2d"
        case .timeFirst: "2d · 112u"
        }
    }

    private var modesSection: some View {
        Section {
            ForEach(PumpLook.modes, id: \.id) { mode in
                if ro {
                    LabeledContent(modeName(mode.kind)) {
                        ReadOnlyValue(
                            value: look.modeNames[mode.kind] ?? L10n.t("Your pump's word"), source: model.mirrorSource)
                    }
                } else {
                    // empty = the pump's word (the footer says it); no placeholder (TextInput)
                    LabeledContent(modeName(mode.kind)) {
                        TextInput(
                            label: modeName(mode.kind),
                            text: Binding(
                                get: { look.modeNames[mode.kind] ?? "" },
                                set: { v in model.updatePump { $0.modeNames[mode.kind] = String(v.prefix(16)) } }))
                    }
                }
            }
        } header: {
            Text(L10n.t("Mode names"))
        } footer: {
            Text(L10n.t("Empty: your pump's word. A name shows instead of it when the mode has no value.")).formFooter()
        }
    }

    private func modeName(_ k: OverrideKind) -> String {
        switch k {
        case .less: L10n.t("Less insulin")
        case .more: L10n.t("More insulin")
        default: L10n.t("Sleep")
        }
    }

    private func stateName(_ k: FloorKind, band: Bool = false) -> String {
        switch k {
        case .holding: L10n.t("Pump holding insulin back")
        case .paused: band ? L10n.t("Paused or stopped") : L10n.t("Paused")
        case .stopped: L10n.t("Pump stopped")
        case .limited: L10n.t("Automation limited")
        case .manual: L10n.t("Manual mode")
        case .less: L10n.t("Less insulin")
        case .more: L10n.t("More insulin")
        case .sleep: L10n.t("Sleep")
        case .flowing: ""
        }
    }

    private var graphSection: some View {
        Group {
            Section {
                Toggle(
                    L10n.t("Show icons"),
                    isOn: Binding(get: { model.pumpIconsOn }, set: { model.setPumpIcons($0) })
                )
                .greyed(.theirs(ro))
                if model.pumpIconsOn {
                    ForEach(PumpLook.iconOptions, id: \.self) { k in
                        Toggle(
                            isOn: Binding(get: { model.pumpIconKinds.contains(k) }, set: { model.setPumpIcon(k, $0) })
                        ) {
                            Label {
                                Text(stateName(k))
                            } icon: {
                                floorIcon(k)
                            }
                        }
                        .greyed(.theirs(ro))
                        .padding(.leading, 12)
                    }
                }
            } header: {
                Text(L10n.t("States on the line"))
            } footer: {
                Text(
                    L10n.t(
                        "The line under the graph marks only what isn't normal; its segments stay with the icons off."
                    )
                )
                .formFooter()
            }
            Section {
                ForEach(PumpLook.bandOptions, id: \.self) { k in
                    Toggle(
                        isOn: Binding(
                            get: { look.bands.contains(k) },
                            set: { on in
                                model.updatePump {
                                    $0.bands = PumpLook.bands(
                                        PumpLook.bandsText(on ? $0.bands.union([k]) : $0.bands.subtracting([k])))
                                }
                            })
                    ) {
                        Label {
                            Text(stateName(k, band: true))
                        } icon: {
                            floorIcon(k)
                        }
                    }
                    .greyed(.theirs(ro))
                }
            } header: {
                Text(L10n.t("Bands on the graph"))
            } footer: {
                Text(L10n.t("A band tints the graph's ranges while its state lasts; the readings stay as they are."))
                    .formFooter()
            }
            Section {
                Toggle(isOn: Binding(get: { look.flow }, set: { v in model.updatePump { $0.flow = v } })) {
                    Text(L10n.t("Insulin flowing"))
                    Text(L10n.t("A line while insulin goes in normally"))
                }
                .greyed(.theirs(ro))
                Toggle(isOn: $model.muteLines) {
                    Text(L10n.t("Mute lines"))
                    Text(L10n.t("How long a dose quiets high alerts"))
                }
                .greyed(.theirs(ro))
            }
        }
    }
}
