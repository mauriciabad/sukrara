// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// A number: a checkmarked list of round ones; *Custom* turns into a field. What is typed is kept when the person is done
/// with it, and a number that can't be says so in the footer.
struct NumberSection: View {
    let title: LocalizedStringKey
    /// Where its words are; nil = with most of the app's.
    var table: String?
    let spec: NumberSpec
    var unit = GlucoseUnit.mgdl
    /// Between which others it must stay: what isn't can't be picked nor typed.
    var room = LevelRoom()
    /// What narrows it are the alerts next to it.
    var isBetweenAlerts = true
    /// "mg/dL", "minutes".
    let unitName: String
    /// The number with its unit, as a choice of the list.
    let shown: (Double) -> String
    @Binding var level: Double
    /// What it does, for one whose name doesn't say it all.
    var about: String?
    let greyed: Greyed?
    /// Why it is greyed, under it: for when nothing near it says so.
    var saysWhy = false
    @State private var isCustom = false
    @State private var typed = ""
    @FocusState private var isTyping: Bool

    private enum Pick: Hashable { case preset(Double), custom }

    var body: some View {
        Section {
            if let greyed {
                LabeledContent {
                    Text(verbatim: shown(level))
                } label: {
                    name
                }
                .greyed(greyed)
            } else {
                Picker(selection: pick) {
                    ForEach(presets, id: \.self) { preset in
                        Text(verbatim: shown(preset)).tag(Pick.preset(preset))
                    }
                    if spec.custom || isShowingField { Text("Custom").tag(Pick.custom) }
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
                            .accessibilityLabel(name)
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
            if greyed == nil { name }
        } footer: {
            if let about {
                VStack(alignment: .leading, spacing: 4) {
                    Text(verbatim: about)
                    below
                }
            } else {
                below
            }
        }
        .onAppear { typed = text(level) }
        .onChange(of: isTyping) { if !isTyping { keep() } }
        // another one is in force: picked above, the wearer's, or this one couldn't be kept
        .onChange(of: level) { if !isTyping { typed = text(level) } }
        .onChange(of: unit) { typed = text(level) }
    }

    /// Why it is greyed, what was typed wrong, or from what to what it goes.
    @ViewBuilder private var below: some View {
        if let greyed, saysWhy || !spec.custom {
            Text(greyed.reason)
        } else if !spec.custom {
            EmptyView()
        } else if isWrong {
            Text("From \(limits.min) to \(limits.max) \(unitName). It is still \(text(level)).")
                .foregroundStyle(.low)
        } else if entry.isNarrowed, isBetweenAlerts {
            Text("In \(unitName), from \(limits.min) to \(limits.max). It can't pass the alerts next to it.")
        } else {
            Text("In \(unitName), from \(limits.min) to \(limits.max).")
        }
    }

    private var name: Text { Text(title, tableName: table) }

    /// The least and the most, as they can be typed in this unit.
    private var limits: (min: String, max: String) {
        let (shown, limits) = (spec.inUnit(unit), entry.limits)
        return (Words.localNumber(shown.text(limits.min)), Words.localNumber(shown.text(limits.max)))
    }

    /// The number as it is typed; its `value` is nil while it isn't one it can be.
    private var entry: TypedLevel {
        var entry = TypedLevel(spec, unit, level: level, room: room)
        entry.text = typed
        return entry
    }

    /// Said once the person is done, not while a number is half typed.
    private var isWrong: Bool { greyed == nil && isShowingField && !isTyping && !typed.isEmpty && entry.value == nil }

    private func keep() {
        if typed.isEmpty { typed = text(level) }
        guard greyed == nil, isShowingField, let value = entry.value, value != level else { return }
        level = value
    }

    private var isShowingField: Bool { isCustom || !presets.contains(level) }

    private var presets: [Double] { entry.presets }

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
