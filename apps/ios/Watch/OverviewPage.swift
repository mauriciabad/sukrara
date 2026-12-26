// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// *Am I all right, and why*: the whole card, always at now. A tap on its graph opens the one that goes back.
struct OverviewPage: View {
    let card: WidgetSnapshot
    @Environment(WatchModel.self) private var model
    @Environment(\.isLuminanceReduced) private var isDimmed
    @Environment(\.redactionReasons) private var redaction

    var body: some View {
        TimelineView(.periodic(from: PageClock.began, by: isDimmed ? 60 : 5)) { time in
            VStack(alignment: .leading, spacing: 4) {
                if redaction.contains(.privacy) {
                    Text("Glucose hidden").font(.headline).foregroundStyle(.secondary)
                    Text("Raise your wrist").font(.footnote).foregroundStyle(.secondary)
                    Spacer()
                } else {
                    // the watch draws a lowered wrist about once a minute: the value has its time then
                    WholeCard(
                        card: card, data: isDimmed ? card.said(at: time.date) : card.data(at: time.date),
                        isDimmed: isDimmed
                    ) {
                        model.looksBack = true
                    }
                    if !isDimmed, let note = note(time.date) {
                        Text(note).font(.footnote).foregroundStyle(.secondary).fixedSize(
                            horizontal: false, vertical: true)
                    }
                    if !isDimmed { WaitsHere(model: model) }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        // without a name the title's line is free
        .padding(.top, card.name == nil ? -18 : 0)
        .scenePadding(.horizontal)
        .pageName(Text(verbatim: card.name ?? ""))
        .containerBackground(.black, for: .tabView)
        .toolbar { if !isDimmed { OverviewFoot(card: card, model: model) } }
    }

    /// Why an old value isn't newer, when that is known.
    private func note(_ now: Date) -> LocalizedStringKey? {
        guard card.data.latest.map({ now.timeIntervalSince1970 - $0.t > 300 }) ?? true else { return nil }
        switch model.phone {
        case .fine: return nil
        case .away: return "Your iPhone isn't near"
        case .locked: return "Unlock your iPhone once"
        }
    }
}

/// The card by the one renderer. On a lowered wrist it is calm: no metric and nothing that was logged, the graph dimmed.
private struct WholeCard: View {
    let card: WidgetSnapshot
    let data: CardData
    let isDimmed: Bool
    let openGraph: () -> Void
    @Environment(\.displayScale) private var scale

    var body: some View {
        GeometryReader { place in
            let picture = GlucoseCard.picture(
                surface: .watchApp, size: place.size, config: isDimmed ? card.config.calm() : card.config, data: data,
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
                if !isDimmed, let plot = picture.plot {
                    Button(action: openGraph) { Color.clear.contentShape(.rect) }
                        .buttonStyle(.plain)
                        .frame(width: place.size.width, height: place.size.height - plot.minY)
                        .offset(y: plot.minY)
                        .accessibilityHidden(true)
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(card.spoken(data, .watchApp))
            .accessibilityAction(named: "Go Back in Time", openGraph)
        }
    }
}
