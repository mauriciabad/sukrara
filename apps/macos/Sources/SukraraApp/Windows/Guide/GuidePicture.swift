// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

// The iPhone's app is built from this file too.

/// The rewards of a time in range ring (70 » 90 » 95 » 100 %), as the guide shows them: under the *Rewards* switch.
struct RewardExamples: View {
    let config: GraphConfig
    let unit: GlucoseUnit

    var body: some View {
        if let item = Guide.items.first(where: { $0.id == "metric-rewards" }) {
            GuidePicture(item: item, config: config, unit: unit, animate: false)
                .frame(maxWidth: .infinity)
        }
    }
}

/// `item`'s example as the card draws it (the registered `guide` surface) on the card's ground, rounded. It settles in
/// the first time it shows (a short fade and scale; a fade alone with Reduce Motion). Decorative: its row says it.
struct GuidePicture: View {
    let item: Guide.Item
    let config: GraphConfig
    let unit: GlucoseUnit
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Smaller than drawn on the Mac, for a page that is narrower than the graph's pictures.
    private let shrink: CGFloat
    @State private var shown: Bool

    init(item: Guide.Item, config: GraphConfig, unit: GlucoseUnit, animate: Bool, shrink: CGFloat = 1) {
        self.shrink = shrink
        self.item = item
        self.config = config
        self.unit = unit
        _shown = State(initialValue: !animate)
    }

    static let pad: CGFloat = 8

    var body: some View {
        let dark = scheme == .dark
        let size = Guide.size(item)
        // as many pixels as it has, however small
        let px = max(scale, 2)
        let image = Guide.image(item, config: config, unit: unit, dark: dark, surface: .guide, scale: px * shrink)
        ZStack {
            Color(cgColor: Guide.ground(dark: dark))
            if let image {
                Image(decorative: image, scale: px)
            }
        }
        .frame(width: size.width * shrink + 2 * Self.pad, height: size.height * shrink + 2 * Self.pad)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        .opacity(shown ? 1 : 0)
        .scaleEffect(shown || reduceMotion ? 1 : 0.96)
        .onAppear {
            guard !shown else { return }
            withAnimation(reduceMotion ? .easeOut(duration: 0.2) : .spring(duration: 0.35)) { shown = true }
        }
        .accessibilityHidden(true)
    }
}
