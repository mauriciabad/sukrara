// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

struct HomeView: View {
    let model: PhoneModel

    var body: some View {
        NavigationStack {
            Group {
                if let snapshot = model.snapshot {
                    CardView(snapshot: snapshot)
                        .frame(height: 340)
                        .padding()
                        .frame(maxHeight: .infinity, alignment: .top)
                } else {
                    ContentUnavailableView("No readings yet", systemImage: GlucoseCard.noReadingsSymbol)
                }
            }
            .navigationTitle("Sukrara")
        }
    }
}

/// The card, drawn by the one renderer at this view's size. `.test` until the iPhone's places have their own cases in
/// `CardSurface` and contracts/graph/surfaces/surfaces.json.
struct CardView: View {
    let snapshot: WidgetSnapshot
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        GeometryReader { geo in
            let room = GlucoseCard.overflowRoom
            if let image = GlucoseCard.image(
                surface: .test, size: geo.size, config: snapshot.config, data: snapshot.data, unit: snapshot.unit,
                dark: scheme == .dark, scale: displayScale, overflow: room)
            {
                Image(decorative: image, scale: displayScale)
                    .offset(x: -room, y: -room)
            }
        }
        .accessibilityElement()
        .accessibilityLabel(
            GlucoseCard.accessibilityLabel(
                snapshot.data, unit: snapshot.unit, surface: .test, config: snapshot.config))
    }
}
