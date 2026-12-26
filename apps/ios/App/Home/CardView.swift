// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SwiftUI

/// What the pill under the value asks for.
enum CardPill: Equatable {
    /// *Eat carbs*, *Take insulin*.
    case treatment(Treatment.Kind)
    /// *Replace sensor*, when this phone is where a new one starts.
    case newSensor
}

/// One of VoiceOver's actions on the card.
struct CardAction: Identifiable {
    let title: String
    let run: () -> Void

    var id: String { title }
}

/// The glucose card, drawn by the one renderer at this view's size. For VoiceOver it is one element, with the pill, *Mute*
/// and *Unmute* as its actions; with `graph` its chart is a second one, to go through (`GraphSpoken`).
struct CardView: View {
    let data: CardData
    let look: LookFacts
    /// Where the chart looks, when fingers may move it and read it (`MovingCard`); nil = it stands still at now.
    var graph: GraphLook?
    let actions: [CardAction]
    /// Whether a touch of this pill does something; nil = this phone can't.
    let answer: (CardPill) -> (() -> Void)?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var spots = CardSpots()

    static let surface = CardSurface.appPanel

    /// The place's own *Time shown* (s).
    static func usual(_ config: GraphConfig) -> TimeInterval {
        GlucoseCard.chartSpan(surface: surface, config: config) ?? 12 * 3600
    }

    /// The card alone keeps its size with large text: VoiceOver reads it.
    private var height: CGFloat {
        // without a graph (warm-up, nothing read yet) it is a line
        data.readings.isEmpty ? 90 : 330
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            GeometryReader { geometry in
                if let graph, !data.readings.isEmpty {
                    let place = GraphStand(
                        graph: graph, spots: spots, now: data.now,
                        usual: Self.usual(look.config),
                        size: geometry.size)
                    // with its numbers counted already: they are said, too
                    let told = graph.card(data, from: data.now - place.usual, to: data.now, config: look.config)
                    ZStack(alignment: .topLeading) {
                        spoken(told, MovingCard(place: place, data: data, look: look).equatable())
                        GraphFingers(place: place, data: data, look: look)
                        if let answer = asks.flatMap(answer) { MovingSpot(spots: spots, action: answer) }
                    }
                } else {
                    let picture = GlucoseCard.picture(
                        surface: Self.surface, size: geometry.size, config: look.config, data: data, unit: look.unit,
                        dark: scheme == .dark, scale: scale, contrast: contrast == .increased)
                    spoken(data, CardImage(picture: picture, scale: scale))
                        .modifier(StillChart(chart: graph == nil ? CardChart(data: data, look: look) : nil))
                    if let pill = picture.pill, let answer = asks.flatMap(answer) {
                        CardSpot(rect: pill, action: answer)
                    }
                }
            }
            .frame(height: height)
            .accessibilityElement(children: .contain)
            // the card's own words don't grow so far: what is read stands under it too
            if typeSize.isAccessibilitySize, let graph {
                MomentInWords(graph: graph, now: data.now, look: look)
            }
        }
    }

    /// `picture` as VoiceOver has it: the whole card in a sentence, and what can be done from it.
    private func spoken(_ data: CardData, _ picture: some View) -> some View {
        picture
            .accessibilityElement()
            .accessibilityLabel(
                GlucoseCard.accessibilityLabel(data, unit: look.unit, surface: Self.surface, config: look.config)
            )
            .accessibilityActions {
                if let answer = asks.flatMap(answer) {
                    switch asks {
                    case .newSensor: Button("Scan New Sensor", action: answer)
                    case .treatment, nil: Button("Add Treatment", action: answer)
                    }
                }
                ForEach(actions) { action in
                    Button(action: action.run) { Text(verbatim: action.title) }
                }
            }
    }

    /// What the pill asks for, when it asks.
    private var asks: CardPill? {
        switch data.alerts.status {
        case .needed(.low): .treatment(.carbs)
        case .needed(.high): .treatment(.rapid)
        case .none, .taken, .paused, .muted:
            if let sensor = data.sensor, sensor.renew == .here, min(sensor.endedAt ?? .infinity, sensor.end) <= data.now
            {
                .newSensor
            } else {
                nil
            }
        }
    }
}

/// What the renderer drew. The picture is larger than the card on every side.
struct CardImage: View {
    let picture: GlucoseCard.Picture
    let scale: CGFloat

    var body: some View {
        if let image = picture.image {
            Image(decorative: image, scale: scale).offset(x: -picture.overflow, y: -picture.overflow)
                // the page's animation (a block that comes with an alert) would lay the new value over the old one: 52 over
                // 106 is read as 526
                .transaction { $0.animation = nil }
        } else {
            Color.clear
        }
    }
}

/// A button over what the renderer drew at `rect`: drawn 24 pt high, touched on 44. VoiceOver has it as the card's action.
private struct CardSpot: View {
    let rect: CGRect
    let action: () -> Void

    var body: some View {
        Button(action: action) { Color.clear.contentShape(.rect) }
            .buttonStyle(.plain)
            .frame(width: max(44, rect.width + 16), height: 44)
            .position(x: rect.midX, y: rect.midY)
            .accessibilityHidden(true)
    }
}

/// The same over a card that moves.
private struct MovingSpot: View {
    let spots: CardSpots
    let action: () -> Void

    var body: some View {
        if let rect = spots.pill { CardSpot(rect: rect, action: action) }
    }
}

private struct MomentInWords: View {
    let graph: GraphLook
    let now: TimeInterval
    let look: LookFacts

    var body: some View {
        if let moment = graph.moment {
            Text(verbatim: moment.written(now: now, unit: look.unit, bands: look.config.bands))
                .font(.headline)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityHidden(true)
        }
    }
}

private struct StillChart: ViewModifier {
    let chart: CardChart?

    func body(content: Content) -> some View {
        if let chart { content.accessibilityChartDescriptor(chart) } else { content }
    }
}
