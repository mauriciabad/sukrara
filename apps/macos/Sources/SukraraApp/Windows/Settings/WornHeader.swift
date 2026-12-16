// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import AppKit
import SukraraGraph
import SwiftUI

/// THE top of a pane about something she wears or carries (#315; the owner: what a settings page is about first, how it is
/// doing now second): its drawing, what it is in large, its `state` under it (`WornState`), the date or the data's age
/// smallest, and the one action at the trailing edge. The infusion set's and the insulin pump's alike.
struct WornHeader<Status: View, Action: View>: View {
    let picture: NSImage?
    let headline: String
    var detail: String? = nil
    @ViewBuilder var state: () -> Status
    @ViewBuilder var action: () -> Action

    var body: some View {
        HStack(spacing: 14) {
            WornPicture(image: picture, side: 64)
            VStack(alignment: .leading, spacing: 3) {
                Text(headline).font(.title2.weight(.semibold))
                state()
                if let detail { Text(detail).font(.callout).foregroundStyle(.secondary) }
            }
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            action()
        }
        .padding(.vertical, 4)
    }
}

/// How it is doing now, as everywhere else: the card's own icon of it, then its name in words, both in the card's colour
/// when it needs her. Nothing to point out: no icon, the words quiet.
struct WornState<Icon: View>: View {
    let text: String
    var color: Color? = nil
    @ViewBuilder var icon: () -> Icon

    var body: some View {
        HStack(spacing: 6) {
            icon().accessibilityHidden(true)
            Text(text)
        }
        .foregroundStyle(
            color.map(AnyShapeStyle.init)
                ?? (Icon.self == EmptyView.self ? AnyShapeStyle(.secondary) : AnyShapeStyle(.primary)))
    }
}

extension WornState where Icon == EmptyView {
    init(_ text: String) { self.init(text: text) { EmptyView() } }
}

/// The infusion set's own icon (the card's), `side` points square, in the colour of the words beside it.
struct SetGlyph: View {
    let side: CGFloat
    var pod = false

    var body: some View {
        if let image = Self.image(side, pod: pod) { Image(nsImage: image) }
    }

    /// As a template image (the toolbar's too).
    static func image(_ side: CGFloat, pod: Bool = false) -> NSImage? {
        guard let cg = PumpPartLine.setIcon(pod: pod, size: side, scale: 3) else { return nil }
        let image = NSImage(cgImage: cg, size: NSSize(width: side, height: side))
        image.isTemplate = true
        return image
    }
}

/// A drawing, decorative: the name beside it says what it is. An unknown one leaves its place empty.
struct WornPicture: View {
    let image: NSImage?
    let side: CGFloat

    var body: some View {
        ZStack {
            if let image { Image(nsImage: image).resizable().interpolation(.high).scaledToFit() }
        }
        .frame(width: side, height: side)
        .accessibilityHidden(true)
    }
}
