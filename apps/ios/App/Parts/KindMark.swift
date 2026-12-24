// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// A treatment's mark, bare and in its colour: the shapes the card draws on its graph.
struct KindMark: View {
    let kind: Treatment.Kind

    var body: some View {
        Image(systemName: symbol)
            .foregroundStyle(colour)
            .imageScale(kind == .note ? .small : .medium)
            .accessibilityHidden(true)
    }

    private var symbol: String {
        switch kind {
        case .rapid: "arrowtriangle.down.fill"
        case .long: "arrowtriangle.down"
        case .carbs: "circle.fill"
        case .note: "diamond.fill"
        case .site: "arrow.triangle.2.circlepath"
        }
    }

    private var colour: Color {
        switch kind {
        case .rapid: .rapid
        case .long: .longActing
        case .carbs: .carbs
        case .note, .site: .noteMark
        }
    }
}

/// The glucose when something was logged, as the card writes it (LO / HI, the unit), with the card's arrow for it.
struct GlucoseThen: View {
    let reading: GraphReading
    let unit: GlucoseUnit
    let arrows: ArrowStyle
    @ScaledMetric(relativeTo: .subheadline) private var arrow: CGFloat = 14
    @Environment(\.displayScale) private var scale

    var body: some View {
        HStack(spacing: 4) {
            Text(Freshness.valueText(reading.sgv, unit: unit)).monospacedDigit()
            if let picture = GlucoseCard.trendImage(
                rate: reading.rate, band: reading.trendBand, arrows: arrows, size: arrow, scale: scale,
                color: CGColor(gray: 0, alpha: 1))
            {
                Image(decorative: picture, scale: scale).renderingMode(.template)
            }
        }
        .font(.subheadline)
        .foregroundStyle(.secondary)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            "Glucose then \(GlucoseCard.spokenReading(sgv: reading.sgv, band: reading.trendBand, unit: unit))")
    }
}
