// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
#if DEBUG
    import CoreGraphics
    import Foundation
    import SukraraGraph

    /// The example day's card and widgets (`ShowcaseSnapshots`), each alone.
    enum ShowcaseCards {
        static func draw(data: CardData, config: GraphConfig, pump: Bool, dark: Bool) -> [(String, CGImage?)] {
            func widget(_ surface: CardSurface, _ width: CGFloat, _ height: CGFloat, _ data: CardData) -> CGImage? {
                GlucoseCard.widgetImage(
                    surface: surface, size: CGSize(width: width, height: height), config: config, data: data,
                    unit: .mgdl, dark: dark, tinted: false, scale: 2, overflow: 12)
            }
            // the value 12 minutes later without a new reading: struck through, with its time
            var old = data
            old.readings.removeAll { $0.t > old.now - 12 * 60 }
            return [
                // on clear, with room for what the card draws past its edges
                (
                    "card",
                    GlucoseCard.image(
                        surface: .menubarCard, size: CGSize(width: 380, height: pump ? 320 : 300), config: config,
                        data: data, unit: .mgdl, dark: dark, scale: 3, overflow: 12)
                ),
                ("widget", widget(.widgetCombined, 332, 138, data)),
                ("widget-large", widget(.widgetCombined, 714, 350, data)),
                ("widget-value", widget(.widgetValue, 138, 138, data)),
                ("widget-value-old", widget(.widgetValue, 138, 138, old)),
                ("widget-graph", widget(.widgetGraph, 332, 138, data)),
            ]
        }
    }
#endif
