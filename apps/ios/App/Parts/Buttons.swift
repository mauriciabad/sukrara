// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SwiftUI

/// Two choices of the same weight, side by side; one under the other when the text is large.
struct ButtonPair<Content: View>: View {
    @ViewBuilder let content: Content
    @Environment(\.dynamicTypeSize) private var size

    var body: some View {
        let layout =
            size.isAccessibilitySize
            ? AnyLayout(VStackLayout(spacing: 12)) : AnyLayout(HStackLayout(spacing: 12))
        layout { content }
    }
}

/// How the label of a block's button fills its half.
struct WideLabel: View {
    let title: Text
    var symbol: String?

    init(_ title: LocalizedStringKey, symbol: String? = nil) {
        self.title = Text(title)
        self.symbol = symbol
    }

    init(verbatim title: String, symbol: String? = nil) {
        self.title = Text(verbatim: title)
        self.symbol = symbol
    }

    var body: some View {
        HStack(spacing: 6) {
            if let symbol { Image(systemName: symbol).imageScale(.small).accessibilityHidden(true) }
            title.lineLimit(1).minimumScaleFactor(0.8)
        }
        .fontWeight(.semibold)
        .frame(maxWidth: .infinity)
    }
}

extension View {
    /// A button inside a block on home: bordered, 50 pt high, a capsule.
    func blockButton(_ tint: Color? = nil) -> some View {
        buttonStyle(.bordered).controlSize(.large).buttonBorderShape(.capsule).tint(tint ?? .primary)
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
