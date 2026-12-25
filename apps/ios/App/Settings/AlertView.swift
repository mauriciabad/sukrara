// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SwiftUI
import UIKit

/// One alert's page: a switch, its level, how it rings.
struct AlertView: View {
    let kind: AlertKind
    @Bindable var draft: AlertsDraft
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL

    var body: some View {
        // the switch and the level are the wearer's while their settings apply; how it sounds is this iPhone's, and so is
        // all of *No Readings*
        let theirs = Greyed.unless(
            !model.alerts.mirroring || !AlertSettings.mirroredKinds.contains(kind),
            model.followed.whose == .yours ? "Comes from your other phone" : "Comes from their phone")
        let allOff = Greyed.unless(draft.rules.on, "Needs Alerts on")
        let off = allOff ?? Greyed.bySwitch(draft.rules[kind].on)
        let alarms = Greyed.unless(
            model.phone.alarms != .denied, "Needs alarms allowed for Sukrara",
            fix: .init(label: "Open Settings") {
                if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
            })
        Form {
            Section {
                Toggle(isOn: $draft.rules[kind].on) { Text(verbatim: Words.alert(kind)) }.greyed(allOff ?? theirs)
            } footer: {
                if let why = allOff ?? theirs { Text(why.reason) }
            }
            LevelSection(
                kind: kind, unit: model.look.unit, level: $draft.rules[kind].threshold, greyed: allOff ?? theirs ?? off)
            Section {
                Toggle(isOn: $draft.rules[kind].alarm) {
                    Text("Ring Like an Alarm")
                    Text("In silent mode and Focus too")
                }
                .greyed(off ?? alarms)
                Picker("Repeat", selection: $draft.rules[kind].repeatMin) {
                    ForEach(repeats, id: \.self) { minutes in
                        if minutes == 0 {
                            Text("Never").tag(0)
                        } else {
                            Text("Every \(Durations.text(minutes))").tag(minutes)
                        }
                    }
                }
                .greyed(allOff ?? theirs ?? off)
                LabeledContent("Sound") { Text("Not in this version yet") }.greyed(.notYet)
            } footer: {
                if draft.rules[kind].repeatMin > 0 { Text(end) }
            }
        }
        .navigationTitle(Text(verbatim: Words.alert(kind)))
        .navigationBarTitleDisplayMode(.inline)
        .problemAlert($draft.problem)
    }

    /// The presets, and the value in force when it is another.
    private var repeats: [Int] {
        let presets = SettingsSpec.alertRepeat.presets.map { Int($0) }
        let own = draft.rules[kind].repeatMin
        return presets.contains(own) ? presets : (presets + [own]).sorted()
    }

    private var end: LocalizedStringKey {
        switch kind {
        case .noData:
            model.source.mustBeAsked
                ? "Only while Sukrara is open. Repeats until readings come back." : "Repeats until readings come back."
        case .fallingFast, .risingFast: "Repeats until glucose is steadier."
        case .veryLow, .low, .high, .veryHigh, .extremelyHigh: "Repeats until glucose is back in range."
        }
    }
}

/// The level: a checkmarked list; *Custom* turns into a field. What is typed is kept when the person is done with it, and
/// a number that isn't a level of this alert says so in the footer.
private struct LevelSection: View {
    let kind: AlertKind
    let unit: GlucoseUnit
    @Binding var level: Double
    let greyed: Greyed?
    @State private var isCustom = false
    @State private var typed = ""
    @FocusState private var isTyping: Bool

    private enum Pick: Hashable { case preset(Double), custom }

    var body: some View {
        Section {
            if let greyed {
                LabeledContent(title) { Text(verbatim: Words.levelValue(kind, level, unit)) }.greyed(greyed)
            } else {
                Picker(selection: pick) {
                    ForEach(presets, id: \.self) { preset in
                        Text(verbatim: Words.levelValue(kind, preset, unit)).tag(Pick.preset(preset))
                    }
                    Text("Custom").tag(Pick.custom)
                } label: {
                    EmptyView()
                }
                .pickerStyle(.inline)
                .labelsHidden()
                if isShowingField {
                    LabeledContent {
                        Text(verbatim: unitName)
                    } label: {
                        TextField(text(level), text: $typed)
                            .keyboardType(spec.inUnit(unit).decimals == 0 ? .numberPad : .decimalPad)
                            .focused($isTyping)
                            .onSubmit(keep)
                            .accessibilityLabel(title)
                            // the number pad has no key of its own to say so; over the pad it would hide the unit
                            .toolbar {
                                if isTyping {
                                    ToolbarItem(placement: .confirmationAction) {
                                        Button(role: .confirm) { isTyping = false }.tint(.prominent)
                                    }
                                }
                            }
                            .onDisappear(perform: keep)
                    }
                }
            }
        } header: {
            if greyed == nil { Text(title) }
        } footer: {
            if isWrong {
                Text("From \(limits.min) to \(limits.max) \(unitName). It is still \(text(level)).")
                    .foregroundStyle(.low)
            } else {
                Text("In \(unitName), from \(limits.min) to \(limits.max).")
            }
        }
        .onAppear { typed = text(level) }
        .onChange(of: isTyping) { if !isTyping { keep() } }
        // another one is in force: picked above, the wearer's, or this one couldn't be kept
        .onChange(of: level) { if !isTyping { typed = text(level) } }
        .onChange(of: unit) { typed = text(level) }
    }

    private var spec: NumberSpec { AlertLimits.threshold(kind) }

    /// The least and the most, as they can be typed in this unit.
    private var limits: (min: String, max: String) {
        let shown = spec.inUnit(unit)
        return (Words.localNumber(shown.text(shown.min)), Words.localNumber(shown.text(shown.max)))
    }

    /// The level that is typed; nil = not one of this alert's.
    private var value: Double? {
        var entry = TypedLevel(kind, unit, level: level)
        entry.text = typed
        return entry.value
    }

    /// Said once the person is done, not while a number is half typed.
    private var isWrong: Bool { greyed == nil && isShowingField && !isTyping && !typed.isEmpty && value == nil }

    private func keep() {
        if typed.isEmpty { typed = text(level) }
        guard greyed == nil, isShowingField, let value, value != level else { return }
        level = value
    }

    private var isShowingField: Bool { isCustom || !presets.contains(level) }

    /// Round numbers of the unit, as the stored mg/dL.
    private var presets: [Double] { spec.inUnit(unit).presets.map { spec.stored($0, unit) } }

    private var pick: Binding<Pick> {
        Binding(
            get: { isShowingField ? .custom : .preset(level) },
            set: { new in
                switch new {
                case .preset(let value):
                    isCustom = false
                    isTyping = false
                    level = value
                    typed = text(value)
                case .custom:
                    typed = text(level)
                    isCustom = true
                    isTyping = true
                }
            })
    }

    private func text(_ value: Double) -> String { TypedLevel.text(kind, unit, value) }

    private var unitName: String {
        switch kind {
        case .noData: String(localized: "minutes")
        case .fallingFast, .risingFast: unit.rateSymbol
        case .veryLow, .low, .high, .veryHigh, .extremelyHigh: unit.symbol
        }
    }

    private var title: LocalizedStringKey {
        switch kind {
        case .low: "Alert Below"
        case .veryLow: "Alert At or Below"
        case .high, .veryHigh, .extremelyHigh, .fallingFast, .risingFast: "Alert From"
        case .noData: "Alert After"
        }
    }
}
