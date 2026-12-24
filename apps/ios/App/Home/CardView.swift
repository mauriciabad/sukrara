// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraAlerts
import SukraraCore
import SukraraGraph
import SwiftUI

/// The glucose card, drawn by the one renderer at this view's size. It is one element for VoiceOver, with the pill as its
/// action. `.test` until the iPhone's places have their own cases in `CardSurface` and
/// contracts/graph/surfaces/surfaces.json.
struct CardView: View {
    let data: CardData
    let look: LookFacts
    /// *Eat carbs* / *Take insulin* under the value; nil = this phone can't log.
    let answer: ((Treatment.Kind) -> Void)?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.displayScale) private var scale

    /// The card alone keeps its size with large text: VoiceOver reads it.
    private var height: CGFloat {
        // without a graph (warm-up, nothing read yet) it is a line
        data.readings.isEmpty ? 90 : 330
    }

    var body: some View {
        GeometryReader { geometry in
            let picture = GlucoseCard.picture(
                surface: .test, size: geometry.size, config: look.config, data: data, unit: look.unit,
                dark: scheme == .dark, scale: scale, contrast: contrast == .increased)
            if let image = picture.image {
                Image(decorative: image, scale: scale)
                    .offset(x: -picture.overflow, y: -picture.overflow)
            }
            if let answer, let helps, let pill = picture.pill {
                // drawn 24 pt high, touched on 44
                Button {
                    answer(helps)
                } label: {
                    Color.clear.contentShape(.rect)
                }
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
        .accessibilityActions {
            if let answer, let helps {
                Button("Add Treatment") { answer(helps) }
            }
        }
    }

    /// What the pill asks for, when it asks.
    private var helps: Treatment.Kind? {
        guard case .needed(let side) = data.alerts.status else { return nil }
        return side == .low ? .carbs : .rapid
    }
}
