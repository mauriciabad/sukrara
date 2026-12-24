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
        // the switch and the level are the wearer's while their settings apply; how it sounds is this iPhone's
        let theirs = Greyed.unless(!model.alerts.mirroring, "Comes from their phone")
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
                NavigationLink("Sound") { NotYetView(title: "Sound") }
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
        case .noData: "Repeats until readings come back."
        case .fallingFast, .risingFast: "Repeats until glucose is steadier."
        case .veryLow, .low, .high, .veryHigh, .extremelyHigh: "Repeats until glucose is back in range."
        }
    }
}

/// The level: a checkmarked list; *Custom* turns into a field, its limits are in the footer.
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
        let spec = AlertLimits.threshold(kind)
        Section {
            if let greyed {
                LabeledContent(title) { Text(verbatim: text(level)) }.greyed(greyed)
            } else {
                Picker(selection: pick) {
                    ForEach(presets, id: \.self) { preset in
                        Text(verbatim: text(preset)).tag(Pick.preset(preset))
                    }
                    Text("Custom").tag(Pick.custom)
                } label: {
                    EmptyView()
                }
                .pickerStyle(.inline)
                .labelsHidden()
                if isShowingField {
                    TextField(text(level), text: $typed)
                        .keyboardType(spec.inUnit(unit).decimals == 0 ? .numberPad : .decimalPad)
                        .focused($isTyping)
                }
            }
        } header: {
            if greyed == nil { Text(title) }
        } footer: {
            Text("In \(unitName), from \(number(spec.min)) to \(number(spec.max)).")
        }
        .onChange(of: typed) {
            // kept as soon as it is a level this alert accepts
            if let value = spec.inUnit(unit).parse(typed) { level = spec.stored(value, unit) }
        }
    }

    private var isShowingField: Bool { isCustom || !presets.contains(level) }

    /// Round numbers of the unit, as the stored mg/dL.
    private var presets: [Double] {
        let spec = AlertLimits.threshold(kind)
        return spec.inUnit(unit).presets.map { spec.stored($0, unit) }
    }

    private var pick: Binding<Pick> {
        Binding(
            get: { isShowingField ? .custom : .preset(level) },
            set: { new in
                switch new {
                case .preset(let value):
                    isCustom = false
                    level = value
                case .custom:
                    typed = number(level)
                    isCustom = true
                    isTyping = true
                }
            })
    }

    private func number(_ value: Double) -> String { Words.localNumber(AlertLimits.threshold(kind).text(value, unit)) }

    private func text(_ value: Double) -> String { kind == .noData ? Durations.text(Int(value)) : number(value) }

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
