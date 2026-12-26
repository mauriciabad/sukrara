// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraGraph
import SwiftUI

/// The ring order as a reorderable list: drag a range (the list draws the insertion line), or Move Up / Move Down
/// from its context menu and VoiceOver's actions. No position numbers on screen (the user, 2026-10-21); VoiceOver
/// reads each row's place ("2 of 6").
struct RingOrderList: View {
    let order: [Band]
    let set: ([Band]) -> Void
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        List {
            ForEach(Array(order.enumerated()), id: \.element) { i, band in
                HStack {
                    Image(systemName: "line.3.horizontal").foregroundStyle(.tertiary).accessibilityHidden(true)
                    Circle().fill(Self.color(band, dark: scheme == .dark)).frame(width: 10, height: 10)
                        .accessibilityHidden(true)
                    Text(RingOrder.name(band))
                    Spacer()
                }
                .contextMenu {
                    Button(L10n.t("Move Up")) { set(RingOrder.step(order, i, by: -1)) }
                        .greyed(.unless(i > 0, L10n.t("It is the first one")))
                    Button(L10n.t("Move Down")) { set(RingOrder.step(order, i, by: 1)) }
                        .greyed(.unless(i < order.count - 1, L10n.t("It is the last one")))
                }
                .accessibilityElement(children: .combine)
                .accessibilityValue(L10n.t("\(String(i + 1)) of \(String(order.count))"))
                .accessibilityAction(named: L10n.t("Move Up")) { set(RingOrder.step(order, i, by: -1)) }
                .accessibilityAction(named: L10n.t("Move Down")) { set(RingOrder.step(order, i, by: 1)) }
            }
            .onMove { from, to in
                withAnimation(.snappy) { set(RingOrder.move(order, from: from, to: to)) }
            }
        }
        .listStyle(.bordered(alternatesRowBackgrounds: false))
        .frame(height: CGFloat(order.count) * 28 + 8)
    }

    /// The range's colour on the card, in the window's appearance.
    static func color(_ b: Band, dark: Bool) -> Color { Color(cgColor: b.color(dark: dark)) }
}
