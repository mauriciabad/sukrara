// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// A number: a checkmarked list of round ones; *Custom* turns into a field. What is typed is kept when the person is done
/// with it, and a number that can't be says so in the footer.
struct NumberSection: View {
    let title: LocalizedStringKey
    let spec: NumberSpec
    var unit = GlucoseUnit.mgdl
    /// "mg/dL", "minutes".
    let unitName: String
    /// The number with its unit, as a choice of the list.
    let shown: (Double) -> String
    @Binding var level: Double
    let greyed: Greyed?
    @State private var isCustom = false
    @State private var typed = ""
    @FocusState private var isTyping: Bool

    private enum Pick: Hashable { case preset(Double), custom }

    var body: some View {
        Section {
            if let greyed {
                LabeledContent(title) { Text(verbatim: shown(level)) }.greyed(greyed)
            } else {
                Picker(selection: pick) {
                    ForEach(presets, id: \.self) { preset in
                        Text(verbatim: shown(preset)).tag(Pick.preset(preset))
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

    /// The least and the most, as they can be typed in this unit.
    private var limits: (min: String, max: String) {
        let shown = spec.inUnit(unit)
        return (Words.localNumber(shown.text(shown.min)), Words.localNumber(shown.text(shown.max)))
    }

    /// The number that is typed; nil = not one it can be.
    private var value: Double? {
        var entry = TypedLevel(spec, unit, level: level)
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

    /// Round numbers of the unit, as they are stored.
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

    private func text(_ value: Double) -> String { TypedLevel.text(spec, unit, value) }
}
