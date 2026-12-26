// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The first page's card, as the person chose it: on the watch, and in the iPhone's choice between the two.
struct FirstCard: View {
    let opensOn: WatchOpensOn
    let card: WidgetSnapshot
    let data: CardData
    /// A lowered wrist.
    var isDimmed = false
    /// A tap on the graph; nil = a picture of it.
    var openGraph: (() -> Void)?

    var body: some View {
        switch opensOn {
        case .overview: WholeCard(card: card, data: data, isDimmed: isDimmed, openGraph: openGraph)
        case .number: NumberCard(card: card, data: data, isDimmed: isDimmed, openGraph: openGraph)
        }
    }
}

/// What the first page stands on: black, and under the number its range's colour. An old value has none, and a lowered wrist
/// shows no filled areas.
struct FirstGround: View {
    let opensOn: WatchOpensOn
    let card: WidgetSnapshot
    let data: CardData
    var isDimmed = false

    var body: some View {
        ZStack {
            Color.black
            if opensOn == .number, !isDimmed,
                let ink = GlucoseCard.valueColor(data, config: card.config, dark: true)
            {
                LinearGradient(
                    colors: [Color(cgColor: ink).opacity(0.36), .clear], startPoint: .top,
                    endPoint: UnitPoint(x: 0.5, y: 0.6))
            }
        }
        .accessibilityHidden(true)
    }
}

/// The card by the one renderer. On a lowered wrist it is calm: no metric and nothing that was logged, the graph dimmed.
private struct WholeCard: View {
    let card: WidgetSnapshot
    let data: CardData
    let isDimmed: Bool
    let openGraph: (() -> Void)?
    @Environment(\.displayScale) private var scale

    var body: some View {
        GeometryReader { place in
            let picture = GlucoseCard.picture(
                surface: .watchApp, size: place.size, config: isDimmed ? card.config.calm() : card.config,
                data: data,
                unit: card.unit, dark: true, scale: scale)
            ZStack(alignment: .topLeading) {
                if let image = picture.image {
                    Image(decorative: image, scale: scale)
                        .offset(x: -picture.overflow, y: -picture.overflow)
                        .overlay(alignment: .topLeading) {
                            // the graph's half: its colours stay, darker
                            if isDimmed, let plot = picture.plot {
                                Rectangle().fill(.black.opacity(0.45))
                                    .frame(width: place.size.width + 24, height: place.size.height - plot.minY + 20)
                                    .offset(x: -12, y: plot.minY - 6)
                            }
                        }
                }
                if !isDimmed, let openGraph, let plot = picture.plot {
                    Button(action: openGraph) { Color.clear.contentShape(.rect) }
                        .buttonStyle(.plain)
                        .frame(width: place.size.width, height: place.size.height - plot.minY)
                        .offset(y: plot.minY)
                        .accessibilityHidden(true)
                }
            }
            .modifier(SaysCard(says: card.spoken(data, .watchApp), openGraph: openGraph))
        }
    }
}

/// For who wants little data: the number as large as the watch is wide, its range and trend in words, three hours small.
private struct NumberCard: View {
    let card: WidgetSnapshot
    let data: CardData
    let isDimmed: Bool
    let openGraph: (() -> Void)?

    var body: some View {
        GeometryReader { place in
            VStack(alignment: .leading, spacing: 4) {
                FacePicture(card: card, data: data, part: .value, surface: .watchNumber)
                    .frame(height: min(place.size.height * 0.48, 92))
                if let words = GlucoseCard.rangeAndTrend(data, config: card.config) {
                    Text(verbatim: words).font(.headline).foregroundStyle(isDimmed ? .secondary : .primary)
                        .lineLimit(2).minimumScaleFactor(0.7)
                        .layoutPriority(1)
                }
                FacePicture(card: card, data: data, part: .graph, surface: .watchNumber)
                    .opacity(isDimmed ? 0.55 : 1)
                    .frame(maxHeight: 72)
                    .overlay {
                        if !isDimmed, let openGraph {
                            Button(action: openGraph) { Color.clear.contentShape(.rect) }.buttonStyle(.plain)
                                .accessibilityHidden(true)
                        }
                    }
            }
            .modifier(SaysCard(says: card.spoken(data, .watchNumber), openGraph: openGraph))
        }
    }
}

/// VoiceOver: the card in one sentence, and the graph's page as its action.
private struct SaysCard: ViewModifier {
    let says: String
    let openGraph: (() -> Void)?

    func body(content: Content) -> some View {
        let said = content.accessibilityElement(children: .ignore).accessibilityLabel(says)
        if let openGraph {
            said.accessibilityAction(named: "Go Back in Time", openGraph)
        } else {
            said
        }
    }
}
