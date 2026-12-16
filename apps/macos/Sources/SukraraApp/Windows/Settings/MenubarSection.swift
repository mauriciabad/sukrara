// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// Settings › General › Menu bar (#258, #219): the value as text or a pill, coloured by range or not, the trend as the
/// arrow or a sparkline. Every choice shows its preview, drawn by the status item's own code (`MenubarItemView`) with
/// made-up readings in this Mac's unit and ranges, and follows the other two choices. Always this Mac's own.
struct MenubarSection: View {
    @Bindable var model: SettingsModel

    var body: some View {
        let style = model.menubarStyle
        Section {
            Picker(L10n.t("Value"), selection: $model.menubarStyle.value) {
                ForEach(MenubarStyle.Value.allCases, id: \.self) { v in
                    row(
                        Self.name(v),
                        previews: Self.values(model.graph.bands).map { sample($0, style.previewing(value: v)) }
                    )
                    .tag(v)
                }
            }
            .pickerStyle(.radioGroup)
            // only a pill has corners: dimmed while the value is always text
            Picker(L10n.t("Pill corners"), selection: $model.menubarStyle.corners) {
                ForEach(MenubarStyle.Corners.allCases, id: \.self) { c in
                    row(
                        Self.name(c),
                        previews: Self.pills(model.graph.bands).map { sample($0, style.previewing(corners: c)) }
                    )
                    .tag(c)
                }
            }
            .pickerStyle(.radioGroup)
            .greyed(.unless(style.value != .text, L10n.t("Only a pill has corners")), reason: .under)
            Toggle(isOn: $model.menubarStyle.color) {
                Text(L10n.t("Colour by range"))
                Text(L10n.t("Off: the menu bar's colour, like its other icons."))
            }
            SwitchRow(
                L10n.t("Active insulin"), L10n.t("Beside the glucose: 124 2.4u"), isOn: $model.menubarPumpIob,
                greyed: model.insulinNeeds)
            // five whole layouts as radio buttons, each previewed (HIG Toggles: mutually exclusive choices, two to
            // five): every one valid, the result seen before it is picked; no builder to drag or get wrong
            Picker(L10n.t("Trend"), selection: $model.menubarStyle.trend) {
                ForEach(MenubarStyle.Trend.allCases, id: \.self) { t in
                    row(Self.name(t), previews: [sample((112, -0.4), style.with(trend: t))])
                        .tag(t)
                }
            }
            .pickerStyle(.radioGroup)
        } header: {
            Text(L10n.t("Menu bar"))
        } footer: {
            Text(
                L10n.t(
                    "The sparkline shows the last 3 hours, the newest hour widest. On a Mac with a notch, a wider menu bar item may hide sooner."
                )
            )
            .formFooter()
        }
    }

    private func sample(_ v: (Int, Double), _ style: MenubarStyle) -> MenubarTitle {
        MenubarTitle.sample(v.0, rate: v.1, unit: model.unit, style: style, config: model.graph)
    }

    /// A choice: its name (and line) and its previews on a strip of menu bar.
    private func row(_ name: String, line: String? = nil, previews: [MenubarTitle]) -> some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 1) {
                Text(name)
                if let line { Text(line).font(.callout).foregroundStyle(.secondary) }
            }
            Spacer(minLength: 8)
            HStack(spacing: 14) {
                ForEach(previews.indices, id: \.self) { MenubarItemView(title: previews[$0]) }
            }
            .padding(.horizontal, 8)
            .frame(height: 24)
            .background(.bar, in: RoundedRectangle(cornerRadius: 5))
            .accessibilityHidden(true)
        }
        .padding(.vertical, 2)
    }

    /// The previews' readings in these ranges: very low, low, in range and very high, each with its trend.
    static func values(_ bands: Bands) -> [(Int, Double)] {
        [
            (bands.veryLow - 4, -1.6), ((bands.veryLow + bands.low) / 2 + 1, -0.8),
            ((bands.low + bands.high) / 2, 0.2), (bands.veryHigh + 26, 1.2),
        ]
    }

    /// The corners' previews: a two-digit very low and a three-digit very high, as pills.
    static func pills(_ bands: Bands) -> [(Int, Double)] { [(bands.veryLow - 4, -1.6), (bands.veryHigh + 26, 1.2)] }

    static func name(_ c: MenubarStyle.Corners) -> String {
        switch c {
        case .square: L10n.t("Square")
        case .rounded: L10n.t("Rounded")
        case .round: L10n.t("Round")
        }
    }

    static func name(_ v: MenubarStyle.Value) -> String {
        switch v {
        case .mixed: L10n.t("Pill when very low or very high")
        case .text: L10n.t("Text")
        case .pill: L10n.t("Pill")
        }
    }

    /// A layout's name, in the order it shows.
    static func name(_ t: MenubarStyle.Trend) -> String {
        switch t {
        case .arrowSparkRight: L10n.t("Arrow and sparkline to the right")
        case .arrowSparkLeft: L10n.t("Arrow, sparkline to the left")
        case .arrow: L10n.t("Arrow")
        case .sparkRight: L10n.t("Sparkline to the right")
        case .sparkLeft: L10n.t("Sparkline to the left")
        }
    }
}

extension MenubarStyle {
    /// The Value choices preview with the arrow: the value is what they differ in.
    func previewing(value: Value) -> MenubarStyle {
        MenubarStyle(value: value, corners: corners, color: color, trend: .arrow)
    }
    /// The Pill corners choices preview pills with the arrow.
    func previewing(corners: Corners) -> MenubarStyle {
        MenubarStyle(value: .pill, corners: corners, color: color, trend: .arrow)
    }
    func with(trend: Trend) -> MenubarStyle { MenubarStyle(value: value, corners: corners, color: color, trend: trend) }
}
