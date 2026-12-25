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
/// and *Unmute* as its actions; with `graph` its chart is a second one, to go through (`GraphSpoken`). `.test` until the
/// iPhone's places have their own cases in `CardSurface` and contracts/graph/surfaces/surfaces.json.
struct CardView: View {
    let data: CardData
    let look: LookFacts
    /// Where the chart looks, when fingers may move it and read it; nil = it stands still at now.
    var graph: GraphLook?
    /// The entry logged last on this phone.
    var logged: Treatment?
    let actions: [CardAction]
    /// Whether a touch of this pill does something; nil = this phone can't.
    let answer: (CardPill) -> (() -> Void)?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @ScaledMetric(relativeTo: .body) private var textScale: CGFloat = 1
    /// Where the last picture has what can be touched.
    @State private var spots = Spots()

    private struct Spots: Equatable {
        var plot, now, pill: CGRect?
    }

    private static let surface = CardSurface.test

    /// The card alone keeps its size with large text: VoiceOver reads it.
    private var height: CGFloat {
        // without a graph (warm-up, nothing read yet) it is a line
        data.readings.isEmpty ? 90 : 330
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            GeometryReader { geometry in
                if let graph, !data.readings.isEmpty {
                    touched(graph, reach(graph, geometry.size), geometry.size)
                } else {
                    let picture = picture(data, geometry.size, nil)
                    image(picture)
                    pill(picture.pill)
                }
            }
            .frame(height: height)
            .accessibilityElement(children: .contain)
            // the card's own words don't grow so far: what is read stands under it too
            if let moment = graph?.moment, typeSize.isAccessibilitySize {
                Text(verbatim: moment.written(now: data.now, unit: look.unit, bands: look.config.bands))
                    .font(.headline)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityHidden(true)
            }
        }
    }

    // MARK: with fingers

    private func reach(_ graph: GraphLook, _ size: CGSize) -> GraphReach {
        GraphReach(
            first: graph.first(now: data.now), now: data.now,
            usual: GlucoseCard.chartSpan(surface: Self.surface, config: look.config) ?? 12 * 3600,
            left: spots.plot?.minX ?? 0, width: spots.plot?.width ?? size.width)
    }

    /// The chart's part of the card, to its very edges: marks, hours and all.
    private var top: CGFloat { (spots.plot?.minY ?? 90) - 4 }

    @ViewBuilder private func touched(_ graph: GraphLook, _ reach: GraphReach, _ size: CGSize) -> some View {
        let end = graph.scroll.end ?? data.now
        let span = graph.scroll.span(reach.usual)
        let aim = GlucoseCard.yRange(
            surface: Self.surface, config: look.config,
            readings: graph.card(data, from: end - span, to: end, config: look.config).readings, end: end, span: span)
        ZStack(alignment: .topLeading) {
            TimelineView(.animation(paused: !graph.isGliding)) { frame in
                let view = graph.view(reach, textScale: textScale, at: frame.date.timeIntervalSince1970)
                let shown = view?.end ?? data.now
                let from = shown - (view?.span ?? reach.usual) - abs(view?.beyond ?? 0)
                let picture = picture(
                    graph.card(data, from: from, to: shown + abs(view?.beyond ?? 0), config: look.config), size, view)
                image(picture)
                    // the picture is larger than the card on every side, and what lies over it isn't
                    .frame(width: size.width, height: size.height, alignment: .topLeading)
                    .onChange(of: Spots(plot: picture.plot, now: picture.now, pill: picture.pill), initial: true) {
                        spots = $1
                    }
                    .onChange(of: Aim(y: aim, isAway: graph.isAway, bottom: picture.plotInset), initial: true) {
                        graph.aim(y: $1.y, inset: $1.bottom)
                    }
            }
            GraphTouch(graph: graph, reach: reach, scroll: graph.scroll, marks: data.marks, config: look.config)
                .frame(height: max(0, size.height - top))
                .offset(y: top)
            pill(spots.pill)
            if let now = spots.now, graph.isAway {
                spot(now) { graph.back(reach) }
                    .accessibilityHidden(true)
            }
            GraphSpoken(graph: graph, reach: reach, data: data, look: look)
                .frame(height: max(0, size.height - top))
                .offset(y: top)
        }
        // what this phone logs is seen, whichever day was looked at
        .onChange(of: logged) { if let logged { graph.show(TimeInterval(logged.t), reach) } }
        .onChange(of: reduceMotion, initial: true) { graph.isCalm = reduceMotion }
        .sensoryFeedback(trigger: graph.felt) { _, felt in
            switch felt.kind {
            case .notch(.reading): .selection
            case .notch(.edge): .impact(weight: .light, intensity: 0.8)
            case .notch(.treatment): .impact(weight: .medium)
            case .now: .impact(flexibility: .soft)
            }
        }
    }

    private struct Aim: Equatable {
        var y: ClosedRange<Double>?
        var isAway: Bool
        var bottom: CGFloat?
    }

    // MARK: its parts

    private func picture(_ data: CardData, _ size: CGSize, _ view: ChartView?) -> GlucoseCard.Picture {
        GlucoseCard.picture(
            surface: Self.surface, size: size, config: look.config, data: data, unit: look.unit, dark: scheme == .dark,
            scale: scale, view: view, contrast: contrast == .increased)
    }

    private func image(_ picture: GlucoseCard.Picture) -> some View {
        Group {
            if let image = picture.image {
                Image(decorative: image, scale: scale).offset(x: -picture.overflow, y: -picture.overflow)
            } else {
                Color.clear
            }
        }
        .accessibilityElement()
        .accessibilityLabel(
            GlucoseCard.accessibilityLabel(data, unit: look.unit, surface: Self.surface, config: look.config)
        )
        .modifier(StillChart(chart: graph == nil ? CardChart(data: data, look: look) : nil))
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

    @ViewBuilder private func pill(_ rect: CGRect?) -> some View {
        if let rect, let answer = asks.flatMap(answer) {
            spot(rect, action: answer).accessibilityHidden(true)
        }
    }

    /// A button over what the renderer drew at `rect`: drawn 24 pt high, touched on 44.
    private func spot(_ rect: CGRect, action: @escaping () -> Void) -> some View {
        Button(action: action) { Color.clear.contentShape(.rect) }
            .buttonStyle(.plain)
            .frame(width: max(44, rect.width + 16), height: 44)
            .position(x: rect.midX, y: rect.midY)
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

private struct StillChart: ViewModifier {
    let chart: CardChart?

    func body(content: Content) -> some View {
        if let chart { content.accessibilityChartDescriptor(chart) } else { content }
    }
}
