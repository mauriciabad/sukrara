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

/// The glucose card, drawn by the one renderer at this view's size. It is one element for VoiceOver, with the pill, *Mute*
/// and *Unmute* as its actions and the graph as an audio graph. `.test` until the iPhone's places have their own cases in
/// `CardSurface` and contracts/graph/surfaces/surfaces.json.
struct CardView: View {
    let data: CardData
    let look: LookFacts
    let actions: [CardAction]
    /// Whether a touch of this pill does something; nil = this phone can't.
    let answer: (CardPill) -> (() -> Void)?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale

    /// The card alone keeps its size with large text: VoiceOver reads it.
    private var height: CGFloat {
        // without a graph (warm-up, nothing read yet) it is a line
        data.readings.isEmpty ? 90 : 330
    }

    var body: some View {
        let answer = asks.flatMap(answer)
        GeometryReader { geometry in
            let picture = GlucoseCard.picture(
                surface: .test, size: geometry.size, config: look.config, data: data, unit: look.unit,
                dark: scheme == .dark, scale: scale, contrast: contrast == .increased)
            if let image = picture.image {
                Image(decorative: image, scale: scale)
                    .offset(x: -picture.overflow, y: -picture.overflow)
            }
            if let answer, let pill = picture.pill {
                // drawn 24 pt high, touched on 44
                Button(action: answer) { Color.clear.contentShape(.rect) }
                    .buttonStyle(.plain)
                    .frame(width: max(44, pill.width + 16), height: 44)
                    .position(x: pill.midX, y: pill.midY)
            }
        }
        .frame(height: height)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            GlucoseCard.accessibilityLabel(data, unit: look.unit, surface: .test, config: look.config)
        )
        .accessibilityChartDescriptor(CardChart(data: data, look: look))
        .accessibilityActions {
            if let answer {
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
