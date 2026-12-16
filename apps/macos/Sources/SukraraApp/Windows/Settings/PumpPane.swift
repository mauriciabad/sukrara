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
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var look: PumpLook { model.graph.pump }
    private var state: PumpState { model.pumpState() }
    private var now: Int64 { Int64(Date().timeIntervalSince1970) }
    private var params: PumpParams { model.pumpParams() }
    private var linked: Bool { state.source != nil }
    private var usual: Double? { state.now(now, params: params)?.usual }
    private var shownUsual: Double { usual ?? PumpPreview.exampleRate }
    /// Her shape now, else the settings' example (6.2u active, her usual going in).
    private var preview: PumpCard {
        if var c = PumpCard.of(state, now: now, params: params) {
            // its active insulin and rate, no state over it
            c.states = []
            c.bolus = nil
            c.extended = nil
            c.chart = nil
            return c
        }
        return PumpPreview.card(now: now, iob: PumpPreview.exampleIob, rate: shownUsual, usual: shownUsual)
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
                scaleSections
                timeLeftSection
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

    private func shape(_ card: PumpCard, _ kind: PumpShapeKind, side: CGFloat) -> some View {
        let ground =
            NSColor.controlBackgroundColor.usingColorSpace(.sRGB)?.cgColor ?? CGColor(gray: dark ? 0.15 : 1, alpha: 1)
        return Group {
            if let img = PumpPreview.image(
                card, kind: kind, look: look.scale, now: now, words: words, side: side, scale: scale, ground: ground,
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

    /// A status's picture on the line, as Android's rows show it (`PumpPreview.tile`).
    private func tile(_ kind: FloorKind, shade: Bool) -> some View {
        let ground =
            NSColor.controlBackgroundColor.usingColorSpace(.sRGB)?.cgColor ?? CGColor(gray: dark ? 0.15 : 1, alpha: 1)
        return Group {
            if let img = PumpPreview.tile(
                kind, shade: shade, side: 28, scale: scale, ground: ground, dark: dark, contrast: contrast == .increased
            ) {
                Image(decorative: img, scale: scale)
            }
        }
        .frame(width: 28, height: 28)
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
                label: L10n.t("Time averaged"), format: SettingsSpec.rateWindow,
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
                shape(preview, k, side: 72)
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

    /// *How to read it*: the chosen shape across active insulin (the colour, up to the darkest) and down the insulin rate
    /// (the tip or the waves: none, her average, the longest).
    private var howToRead: some View {
        let typical = state.now(now, params: params)?.peak ?? PumpPreview.examplePeak
        let columns = PumpPreview.columns(look.scale.colour(typical))
        let rates = [0, shownUsual, look.scale.tip(shownUsual) ?? 2 * shownUsual].sorted()
        return Section {
            Grid(alignment: .center, horizontalSpacing: 4, verticalSpacing: 4) {
                GridRow {
                    Text(L10n.t("Insulin rate")).font(.caption.weight(.semibold))
                    ForEach(columns, id: \.self) { v in
                        Text(PumpAmount.units(v, locale: .current)).font(.caption).foregroundStyle(.secondary)
                    }
                }
                ForEach(rates, id: \.self) { r in
                    GridRow {
                        Text(rate(r)).font(.caption).foregroundStyle(.secondary).gridColumnAlignment(.leading)
                        ForEach(columns, id: \.self) { v in
                            shape(shapeCard(v, r, typical), look.shape, side: 54)
                        }
                    }
                }
            }
        } header: {
            Text(L10n.t("How to read it"))
        } footer: {
            Text(
                L10n.t("The more active insulin, the darker it is. The higher the insulin rate, the more it sharpens.")
            )
            .formFooter()
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            L10n.t("The more active insulin, the darker it is. The higher the insulin rate, the more it sharpens."))
    }

    private func shapeCard(_ iob: Double, _ rate: Double, _ typical: Double) -> PumpCard {
        var c = PumpPreview.card(now: now, iob: iob, rate: rate, usual: shownUsual)
        c.peak = typical
        return c
    }

    private func rate(_ v: Double) -> String { "\(v.formatted(.number.precision(.fractionLength(0...2))))u/h" }

    /// *Scale*: Automatic, or the two highest values she makes herself (contracts/pump/README.md "The scale").
    private var scaleSections: some View {
        Group {
            Section {
                Toggle(
                    L10n.t("Automatic"),
                    isOn: Binding(
                        get: { look.scale.auto },
                        set: { on in
                            // on puts the six back to the automatic ones, which is where off starts
                            model.updatePump { $0.scale = PumpScale(auto: on) }
                        })
                )
                .greyed(.theirs(ro))
            } header: {
                Text(L10n.t("Scale"))
            } footer: {
                Text(L10n.t("Adapts to your last 7 days.")).formFooter()
            }
            if !look.scale.auto {
                Section(L10n.t("Darkest colour")) {
                    number(L10n.t("Multiplier"), SettingsSpec.colourTimes, \.colourTimes)
                    number(L10n.t("Days counted"), SettingsSpec.scaleDays, days(\.colourDays))
                    number(L10n.t("Extra"), SettingsSpec.colourExtra, \.colourExtra)
                }
                Section(look.shape == .drop ? L10n.t("Longest tip") : L10n.t("Deepest waves")) {
                    number(L10n.t("Multiplier"), SettingsSpec.tipTimes, \.tipTimes)
                    number(L10n.t("Days counted"), SettingsSpec.scaleDays, days(\.tipDays))
                    number(L10n.t("Extra"), SettingsSpec.tipExtra, \.tipExtra)
                }
            }
        }
    }

    private func number(_ label: String, _ format: NumberSpec, _ part: WritableKeyPath<PumpScale, Double>) -> some View
    {
        number(
            label, format,
            Binding(get: { look.scale[keyPath: part] }, set: { v in model.updatePump { $0.scale[keyPath: part] = v } }))
    }

    private func number(_ label: String, _ format: NumberSpec, _ value: Binding<Double>) -> some View {
        NumberSettingRow(label: label, format: format, value: value, readOnly: ro, source: model.mirrorSource)
    }

    private func days(_ part: WritableKeyPath<PumpScale, Int>) -> Binding<Double> {
        Binding(
            get: { Double(look.scale[keyPath: part]) },
            set: { v in model.updatePump { $0.scale[keyPath: part] = Int(v.rounded()) } })
    }

    /// What the reservoir's and the battery's time left say beside the graph.
    private var timeLeftSection: some View {
        Section(L10n.t("Time left")) {
            formatPicker(L10n.t("Reservoir"), \.reservoir)
            formatPicker(L10n.t("Pump battery"), \.battery)
        }
    }

    @ViewBuilder private func formatPicker(_ label: String, _ part: WritableKeyPath<PumpLook, BadgeFormat>) -> some View
    {
        if ro {
            LabeledContent(label) {
                ReadOnlyValue(value: badgeName(look[keyPath: part]), source: model.mirrorSource)
            }
        } else {
            Picker(
                label,
                selection: Binding(
                    get: { look[keyPath: part] }, set: { v in model.updatePump { $0[keyPath: part] = v } })
            ) {
                ForEach(BadgeFormat.allCases, id: \.self) { Text(badgeName($0)).tag($0) }
            }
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

    private func stateName(_ k: FloorKind) -> String {
        switch k {
        case .holding: L10n.t("Basal at 0")
        case .paused: L10n.t("Insulin suspended")
        case .stopped: L10n.t("Insulin stopped")
        case .limited: L10n.t("Auto mode limited")
        case .manual: L10n.t("Manual mode")
        case .less: L10n.t("Less insulin")
        case .more: L10n.t("More insulin")
        case .sleep: L10n.t("Sleep")
        case .flowing: ""
        }
    }

    /// `set` with `k` in it or not.
    private func has(_ k: FloorKind, _ part: WritableKeyPath<PumpLook, Set<FloorKind>>) -> Binding<Bool> {
        Binding(
            get: { look[keyPath: part].contains(k) },
            set: { on in
                model.updatePump {
                    if on { $0[keyPath: part].insert(k) } else { $0[keyPath: part].remove(k) }
                }
            })
    }

    private var graphSection: some View {
        Group {
            Section {
                Toggle(
                    L10n.t("Active insulin graph"),
                    isOn: Binding(get: { model.graph.iobGraph }, set: { on in model.updateGraph { $0.iobGraph = on } })
                )
                .greyed(.theirs(ro))
                Toggle(
                    L10n.t("Pump status line"),
                    isOn: Binding(get: { model.graph.pumpLine }, set: { on in model.updateGraph { $0.pumpLine = on } })
                )
                .greyed(.theirs(ro))
                if model.graph.pumpLine {
                    ForEach(PumpLook.lineOptions, id: \.self) { k in
                        Toggle(isOn: has(k, \.line)) {
                            Label {
                                Text(stateName(k))
                            } icon: {
                                tile(k, shade: look.bands.contains(k))
                            }
                        }
                        .greyed(.theirs(ro))
                        .padding(.leading, 12)
                    }
                }
            } header: {
                Text(L10n.t("Under the graph"))
            }
            if model.graph.pumpLine {
                Section(L10n.t("Shading on the graph")) {
                    ForEach(PumpLook.bandOptions.filter(look.line.contains), id: \.self) { k in
                        Toggle(stateName(k), isOn: has(k, \.bands)).greyed(.theirs(ro))
                    }
                }
            }
            Section {
                Toggle(isOn: $model.muteLines) {
                    Text(L10n.t("Mute lines"))
                    Text(L10n.t("How long a dose quiets high alerts"))
                }
                .greyed(.theirs(ro))
            }
        }
    }
}
