// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Two choices side by side: in equal widths, or, when a label wouldn't fit its half whole, each with what it needs and
/// the same part of the rest. One under the other when even that doesn't fit (long words, large text).
struct ButtonPair: Layout {
    private let spacing: CGFloat = 12

    /// The buttons' widths in a row of `width`; nil = they don't fit in one.
    private func row(_ width: CGFloat, _ subviews: Subviews) -> [CGFloat]? {
        let needed = subviews.map { $0.sizeThatFits(.unspecified).width.rounded(.up) }
        let room = width - spacing * CGFloat(subviews.count - 1)
        let half = room / CGFloat(subviews.count)
        if needed.allSatisfy({ $0 <= half }) { return needed.map { _ in half } }
        let rest = room - needed.reduce(0, +)
        return rest >= 0 ? needed.map { $0 + rest / CGFloat(subviews.count) } : nil
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard !subviews.isEmpty else { return .zero }
        let gaps = spacing * CGFloat(subviews.count - 1)
        guard let width = proposal.width else {
            let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
            return CGSize(width: sizes.map(\.width).reduce(gaps, +), height: sizes.map(\.height).max() ?? 0)
        }
        if let row = row(width, subviews) {
            return CGSize(width: width, height: zip(subviews, row).map { height($0, $1) }.max() ?? 0)
        }
        return CGSize(width: width, height: subviews.map { height($0, width) }.reduce(gaps, +))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard !subviews.isEmpty else { return }
        let row = row(bounds.width, subviews)
        var at = bounds.origin
        for (index, subview) in subviews.enumerated() {
            let width = row?[index] ?? bounds.width
            subview.place(at: at, proposal: ProposedViewSize(width: width, height: nil))
            if row != nil { at.x += width + spacing } else { at.y += height(subview, width) + spacing }
        }
    }

    private func height(_ subview: LayoutSubview, _ width: CGFloat) -> CGFloat {
        subview.sizeThatFits(ProposedViewSize(width: width, height: nil)).height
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
