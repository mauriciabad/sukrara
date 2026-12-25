// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Two choices of the same weight, side by side in equal widths; one under the other when a label wouldn't fit whole
/// (Spanish, large text).
struct ButtonPair: Layout {
    private let spacing: CGFloat = 12

    private func isRow(_ width: CGFloat?, _ subviews: Subviews) -> Bool {
        guard let width else { return true }
        let widest = subviews.map { $0.sizeThatFits(.unspecified).width }.max() ?? 0
        return widest * CGFloat(subviews.count) + gaps(subviews) <= width
    }

    private func gaps(_ subviews: Subviews) -> CGFloat { spacing * CGFloat(max(0, subviews.count - 1)) }

    /// What each one is offered.
    private func share(_ width: CGFloat?, _ subviews: Subviews, isRow: Bool) -> ProposedViewSize {
        guard let width else { return .unspecified }
        return ProposedViewSize(
            width: isRow ? (width - gaps(subviews)) / CGFloat(max(1, subviews.count)) : width, height: nil)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard !subviews.isEmpty else { return .zero }
        let isRow = isRow(proposal.width, subviews)
        let share = share(proposal.width, subviews, isRow: isRow)
        let sizes = subviews.map { $0.sizeThatFits(share) }
        let widths = sizes.map(\.width)
        let heights = sizes.map(\.height)
        return isRow
            ? CGSize(
                width: proposal.width ?? widths.reduce(gaps(subviews), +), height: heights.max() ?? 0)
            : CGSize(width: proposal.width ?? widths.max() ?? 0, height: heights.reduce(gaps(subviews), +))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let isRow = isRow(bounds.width, subviews)
        let share = share(bounds.width, subviews, isRow: isRow)
        var at = bounds.origin
        for subview in subviews {
            subview.place(at: at, proposal: share)
            if isRow {
                at.x += (share.width ?? 0) + spacing
            } else {
                at.y += subview.sizeThatFits(share).height + spacing
            }
        }
    }
}

/// How the label of a block's button fills its half.
struct WideLabel: View {
    let title: Text
    var symbol: String?
    var colour: Color

    init(_ title: LocalizedStringKey, symbol: String? = nil, colour: Color = .primary) {
        self.title = Text(title)
        self.symbol = symbol
        self.colour = colour
    }

    init(verbatim title: String, symbol: String? = nil, colour: Color = .primary) {
        self.title = Text(verbatim: title)
        self.symbol = symbol
        self.colour = colour
    }

    var body: some View {
        HStack(spacing: 6) {
            if let symbol { Image(systemName: symbol).imageScale(.small).accessibilityHidden(true) }
            title.multilineTextAlignment(.center)
        }
        .fontWeight(.semibold)
        .foregroundStyle(colour)
        .frame(maxWidth: .infinity)
    }
}

extension EnvironmentValues {
    /// The buttons of home's blocks were swapped for others a moment ago.
    @Entry var ignoresTouches = false
}

/// Half asleep, a finger taps twice. Buttons that take the place of others ignore touches for a second, so that the
/// second tap isn't an answer. `key` = what the buttons do; the first ones answer at once.
struct IgnoresSecondTap<Key: Equatable>: ViewModifier {
    let key: Key
    @State private var isOn = false
    @State private var end: Task<Void, Never>?

    func body(content: Content) -> some View {
        content
            .environment(\.ignoresTouches, isOn)
            .onChange(of: key) {
                isOn = true
                end?.cancel()
                end = Task {
                    try? await Task.sleep(for: .seconds(1))
                    if !Task.isCancelled { isOn = false }
                }
            }
    }
}

extension View {
    /// A button inside a block on home: bordered, 50 pt high, a capsule; its label says its own colour (`WideLabel`).
    func blockButton(_ tint: Color = .gray) -> some View {
        buttonStyle(.bordered).controlSize(.large).buttonBorderShape(.capsule).tint(tint)
    }

    /// The one main button under a page.
    func mainButton() -> some View {
        buttonStyle(.borderedProminent).controlSize(.large).buttonBorderShape(.capsule).tint(.prominent)
    }

    /// The quieter way on, under the main one.
    func quietButton() -> some View {
        buttonStyle(.borderless).controlSize(.large).frame(minHeight: 44)
    }
}
