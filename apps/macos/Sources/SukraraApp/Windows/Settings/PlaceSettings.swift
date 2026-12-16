// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SwiftUI

/// THE pattern for a setting the menu bar sets that the widgets can change (#209, docs/38-place-overrides.md), the
/// Mac's side of Android's place rows: one row in the pane (`PageRow`) opens the setting's page (`SettingPage`) with the
/// shared value, the menu bar's, and *Widgets*, a pop-up whose first item is *Same as the menu bar (…)* and which is quiet while it follows
/// (`PlacePopUp`).
enum PlaceSummary {
    /// The line under the setting's row: the widgets' value where it differs from the menu bar's ("6 h on widgets",
    /// "Off on widgets"); nil = nothing differs (they follow, or their own value is the menu bar's).
    static func line<V: Equatable>(menuBar: V, widgets: V?, word: (V) -> String) -> String? {
        guard let widgets, widgets != menuBar else { return nil }
        return L10n.t("\(word(widgets)) on widgets")
    }

    /// "Same as the menu bar (12 h)": the widgets' pop-up's first item.
    static func sameAsMenuBar(_ value: String) -> String { L10n.t("Same as the menu bar (\(value))") }

    /// What VoiceOver says of a pop-up that follows: "12 hours, same as the menu bar".
    static func spokenFollowing(_ value: String) -> String { L10n.t("\(value), same as the menu bar") }
}

/// The widgets' pop-up: while it follows the menu bar its closed label is quiet (the followed value alone, secondary,
/// borderless), so the menu bar's control stays the prominent one; with its own value it is a normal pop-up. The same
/// menu either way: `items` (*Same as the menu bar (…)* first, then the values) bound to `selection`.
struct PlacePopUp<V: Hashable, Items: View>: View {
    let label: String
    let selection: Binding<V>
    let following: Bool
    /// The value it follows, in words ("12 h"), and as VoiceOver says the pop-up's value ("12 hours" while it follows,
    /// "6 hours").
    let followed: String
    let spokenValue: String
    @ViewBuilder var items: () -> Items

    var body: some View {
        if following {
            LabeledContent {
                Menu {
                    Picker(selection: selection, content: items) { EmptyView() }
                        .pickerStyle(.inline)
                        .labelsHidden()
                } label: {
                    // drawn by SwiftUI (a plain button style), so it can be secondary: the value and the pop-up's
                    // chevrons, no bezel
                    HStack(spacing: 4) {
                        Text(followed)
                        Image(systemName: "chevron.up.chevron.down")
                            .font(.caption2.weight(.semibold))
                    }
                    .foregroundStyle(.secondary)
                    .padding(.trailing, 4)
                    .contentShape(Rectangle())
                }
                .menuStyle(.button)
                .buttonStyle(.plain)
                .menuIndicator(.hidden)
                .fixedSize()
                .accessibilityLabel(label)
                .accessibilityValue(PlaceSummary.spokenFollowing(spokenValue))
            } label: {
                Text(label).accessibilityHidden(true)
            }
        } else {
            Picker(label, selection: selection, content: items)
                .accessibilityValue(spokenValue)
        }
    }
}

/// The widgets' pop-up of a switch: *Same as the menu bar (On)*, then On / Off. nil = Same.
struct SwitchPlacePopUp: View {
    let label: String
    /// The menu bar's switch.
    let menuBar: Bool
    @Binding var own: Bool?

    var body: some View {
        let followed = ReadOnlyValue.onOff(menuBar)
        PlacePopUp(
            label: label, selection: $own, following: own == nil, followed: followed,
            spokenValue: own.map(ReadOnlyValue.onOff) ?? followed
        ) {
            Text(PlaceSummary.sameAsMenuBar(followed)).tag(Bool?.none)
            Divider()
            Text(ReadOnlyValue.onOff(true)).tag(Bool?.some(true))
            Text(ReadOnlyValue.onOff(false)).tag(Bool?.some(false))
        }
    }
}

/// A setting's page's last group: the widgets' own value (`control`) and how it works.
struct WidgetsSection<Control: View>: View {
    @ViewBuilder var control: () -> Control

    var body: some View {
        Section {
            control()
        } footer: {
            Text(
                L10n.t(
                    "Widgets follow the menu bar unless you choose their own. One widget can also have its own: Control-click it, then Edit Widget."
                )
            ).formFooter()
        }
    }
}
