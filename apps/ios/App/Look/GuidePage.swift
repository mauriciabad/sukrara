// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// *Graph and Metrics*: what every mark on the card and the graph means (contracts/guide), each a made-up example drawn by the
/// renderer in the person's unit, ranges, arrow and pump shape.
struct GuidePage: View {
    @Environment(AppModel.self) private var model
    @State private var width: CGFloat = 350

    /// A picture's own room in a row, on each side.
    private static let inset: CGFloat = 12
    private static let widest = Guide.items.map { Guide.size($0).width }.max() ?? 1

    var body: some View {
        // the graph's is the widest: what it needs to fit is right for all, so they keep to one size
        let room = width - 2 * (Self.inset + GuidePicture.pad)
        let shrink = min(1, room / Self.widest)
        List {
            ForEach(Guide.sections(pump: model.pump.source != nil)) { section in
                Section {
                    ForEach(section.items) { GuideRow(item: $0, look: model.look, shrink: shrink) }
                        .listRowInsets(
                            EdgeInsets(top: 12, leading: Self.inset, bottom: 12, trailing: Self.inset))
                } header: {
                    Text(verbatim: GuideText.section(section.id))
                } footer: {
                    if section.id == Guide.sections.first?.id { Text(verbatim: GuideText.intro) }
                }
            }
        }
        .onGeometryChange(for: CGFloat.self) {
            // an inset grouped list's rows
            $0.size.width - 2 * 20 - $0.safeAreaInsets.leading - $0.safeAreaInsets.trailing
        } action: {
            width = max($0, 200)
        }
        .navigationTitle(Text(verbatim: GuideText.title))
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// An example with its sentence, or a symbol with its name and what it means; VoiceOver reads the words.
private struct GuideRow: View {
    let item: Guide.Item
    let look: LookFacts
    let shrink: CGFloat
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let name = GuideText.name(item.id)
        let sentence = GuideText.sentence(item.id) ?? ""
        // only a symbol leaves room for words beside it
        let isBeside = item.part.symbol && !item.row && !typeSize.isAccessibilitySize
        Group {
            if isBeside {
                HStack(spacing: 14) {
                    picture
                    words(name, sentence)
                }
            } else {
                VStack(alignment: .leading, spacing: 10) {
                    picture
                    words(name, sentence)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            Text(
                verbatim: [name, sentence].compactMap(\.self).filter { !$0.isEmpty }.joined(separator: ". ")
            ))
    }

    private var picture: some View {
        GuidePicture(item: item, config: look.config, unit: look.unit, animate: true, shrink: shrink)
    }

    private func words(_ name: String?, _ sentence: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            if let name { Text(verbatim: name) }
            if !sentence.isEmpty {
                Text(verbatim: sentence)
                    .font(name == nil ? .body : .subheadline)
                    .foregroundStyle(name == nil ? .primary : .secondary)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
    }
}
