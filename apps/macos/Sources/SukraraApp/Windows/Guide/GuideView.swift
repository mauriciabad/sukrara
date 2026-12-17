// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The *Graph and Metrics* window (#303, contracts/guide/guide.json): what every mark on the card and the graph means, the rules
/// first. Each item is a made-up example drawn by the renderer itself (surface `guide`: `Guide.image`) in the person's
/// unit, ranges, arrow style and pump shape, on the card's ground in the window's light or dark: a part of the card beside
/// its one sentence (the graph's above it), or a symbol beside its name and what it means; VoiceOver reads the item as
/// its words. The pump's only for a pump user. Reached from the Help menu, the menu bar value's right-click menu,
/// Settings › General and the panel's tip; ⌘W closes it. Android's Settings › Guides › Graph and metrics.
struct GuideView: View {
    let app: AppModel
    let settings: SettingsModel

    /// A pump user (Settings › Insulin pump's switch) or a pump linked, in a build that has the pump.
    private var pump: Bool {
        SettingsModel.pumpOffered && (settings.pumpUser || app.pump.source != nil)
    }

    var body: some View {
        ScrollView {
            GuideContent(pump: pump, config: app.graph, unit: app.unit)
        }
        .frame(minWidth: GuideContent.width, idealWidth: GuideContent.width, minHeight: 360, idealHeight: 640)
    }
}

/// The guide's sections and items (the window scrolls it; snapshots draw it whole).
struct GuideContent: View {
    let pump: Bool
    let config: GraphConfig
    let unit: GlucoseUnit
    /// The pictures settle in as they first show (false: drawn at once, the snapshots).
    var animate = true

    static let width: CGFloat = 540

    var body: some View {
        VStack(alignment: .leading, spacing: 22) {
            Text(GuideText.intro).foregroundStyle(.secondary)
            ForEach(Guide.sections(pump: pump)) { section in
                VStack(alignment: .leading, spacing: 12) {
                    Text(GuideText.section(section.id))
                        .font(.headline)
                        .accessibilityAddTraits(.isHeader)
                    ForEach(section.items) { item in
                        GuideItemRow(item: item, config: config, unit: unit, animate: animate)
                    }
                }
            }
        }
        .padding(20)
        .frame(width: Self.width, alignment: .leading)
    }
}

/// One item: its picture beside its sentence (under the picture when it is the graph) or a symbol's name and meaning,
/// read as those words.
private struct GuideItemRow: View {
    let item: Guide.Item
    let config: GraphConfig
    let unit: GlucoseUnit
    let animate: Bool

    /// The widest picture beside its sentence (three slots) with its margin.
    static let pictureColumn = Guide.slotsWidth(3) + 16

    var body: some View {
        let sentence = GuideText.sentence(item.id) ?? ""
        let name = GuideText.name(item.id)
        Group {
            if let name, item.row {
                VStack(alignment: .leading, spacing: 6) {
                    words(name, sentence)
                    GuidePicture(item: item, config: config, unit: unit, animate: animate)
                }
            } else if let name {
                HStack(spacing: 12) {
                    GuidePicture(item: item, config: config, unit: unit, animate: animate)
                    words(name, sentence)
                }
            } else if item.part == .graph {
                VStack(alignment: .leading, spacing: 8) {
                    GuidePicture(item: item, config: config, unit: unit, animate: animate)
                    Text(sentence).fixedSize(horizontal: false, vertical: true)
                }
            } else {
                HStack(spacing: 16) {
                    // one column for the small pictures, so every sentence starts at the same place
                    GuidePicture(item: item, config: config, unit: unit, animate: animate)
                        .frame(width: Self.pictureColumn, alignment: .leading)
                    Text(sentence).fixedSize(horizontal: false, vertical: true)
                    Spacer(minLength: 0)
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([name, sentence].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: ". "))
    }

    private func words(_ name: String, _ sentence: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name)
            if !sentence.isEmpty {
                Text(sentence).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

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
private struct GuidePicture: View {
    let item: Guide.Item
    let config: GraphConfig
    let unit: GlucoseUnit
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var scale
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var shown: Bool

    init(item: Guide.Item, config: GraphConfig, unit: GlucoseUnit, animate: Bool) {
        self.item = item
        self.config = config
        self.unit = unit
        _shown = State(initialValue: !animate)
    }

    private static let pad: CGFloat = 8

    var body: some View {
        let dark = scheme == .dark
        let size = Guide.size(item)
        let image = Guide.image(item, config: config, unit: unit, dark: dark, surface: .guide, scale: max(scale, 2))
        ZStack {
            Color(cgColor: Guide.ground(dark: dark))
            if let image {
                Image(decorative: image, scale: max(scale, 2))
            }
        }
        .frame(width: size.width + 2 * Self.pad, height: size.height + 2 * Self.pad)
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
