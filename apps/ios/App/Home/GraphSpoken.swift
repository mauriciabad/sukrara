// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraGraph
import SwiftUI

/// Home's graph without seeing it: up and down go through its readings, the actions through time, and VoiceOver's audio
/// graph plays the window it shows. Voice Control and Switch Control have the actions too.
struct GraphSpoken: View {
    let graph: GraphLook
    let reach: GraphReach
    let data: CardData
    let look: LookFacts

    var body: some View {
        let end = graph.scroll.end ?? data.now
        let span = graph.scroll.span(reach.usual)
        let shown = graph.card(data, from: end - span, to: end, config: look.config)
        Color.clear
            .allowsHitTesting(false)
            .accessibilityElement()
            .accessibilityLabel("Graph")
            .accessibilityValue(Text(verbatim: value(shown, from: end - span, to: end)))
            .accessibilityChartDescriptor(CardChart(data: shown, look: look, window: (end - span)...end))
            .accessibilityAdjustableAction { direction in
                switch direction {
                case .increment: graph.step(later: true, data.marks, reach)
                case .decrement: graph.step(later: false, data.marks, reach)
                @unknown default: break
                }
            }
            // three fingers sideways, as through any page
            .accessibilityScrollAction { edge in
                if edge == .leading { page(later: false) }
                if edge == .trailing { page(later: true) }
            }
            .accessibilityActions {
                if graph.isAway { Button("Back to Now") { graph.back(reach) } }
                if graph.canPage(later: false, reach) { Button("Earlier") { page(later: false) } }
                if graph.canPage(later: true, reach) { Button("Later") { page(later: true) } }
                if graph.canZoom(out: false, reach) { Button("Zoom In") { graph.zoom(out: false, reach) } }
                if graph.canZoom(out: true, reach) { Button("Zoom Out") { graph.zoom(out: true, reach) } }
            }
    }

    private func page(later: Bool) {
        guard graph.canPage(later: later, reach) else { return }
        graph.page(later: later, reach)
        let end = graph.scroll.end ?? data.now
        AccessibilityNotification.PageScrolled(window(end - graph.scroll.span(reach.usual), end)).post()
    }

    private func value(_ shown: CardData, from: TimeInterval, to end: TimeInterval) -> String {
        graph.moment?.spoken(now: data.now, unit: look.unit, bands: look.config.bands) ?? window(from, end)
    }

    /// "Yesterday, 5:40 AM to 5:40 PM. 82% in range, 3% below, 15% above."
    private func window(_ from: TimeInterval, _ end: TimeInterval) -> String {
        GlucoseCard.spokenWindow(
            graph.card(data, from: from, to: end, config: look.config).readings, from: from, to: end, now: data.now,
            bands: look.config.bands)
    }
}
