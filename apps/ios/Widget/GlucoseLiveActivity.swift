// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SukraraGraph
import SwiftUI
import WidgetKit

/// The glucose on the Lock Screen and in the Dynamic Island. iOS draws it again by itself once, when the value turns old
/// (`isStale`): the renderer then strikes it through and says its time, and the small forms show the time in its place.
struct GlucoseLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: GlucoseActivity.self) { context in
            Group {
                if let card = Shown(context) {
                    CardPicture(shown: card, surface: .widgetCombined).frame(height: 128).padding(12)
                } else {
                    EndedText(alertsGoOn: context.state.alertsGoOn).padding()
                }
            }
            .activityBackgroundTint(nil)
            .privacySensitive()
        } dynamicIsland: { context in
            let card = Shown(context)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    if let card { ValueText(shown: card).font(.system(.title, design: .rounded, weight: .bold)) }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    if card != nil { Text(context.state.at, style: .time).foregroundStyle(.secondary) }
                }
                DynamicIslandExpandedRegion(.bottom) {
                    if let card {
                        CardPicture(shown: card, surface: .widgetGraph).frame(height: 84)
                    } else {
                        EndedText(alertsGoOn: context.state.alertsGoOn)
                    }
                }
            } compactLeading: {
                if let card, let value = card.now { Text(verbatim: value).bold().monospacedDigit() }
            } compactTrailing: {
                if let card, card.now != nil {
                    Text(verbatim: card.look.arrowText ?? "").bold()
                } else {
                    Text(context.state.at, style: .time).foregroundStyle(.secondary).font(.caption)
                }
            } minimal: {
                if let value = card?.now {
                    Text(verbatim: value).bold().monospacedDigit().minimumScaleFactor(0.7)
                } else {
                    Text(verbatim: GlucoseCard.noValueText)
                }
            }
        }
    }
}

/// The card as it stands when iOS draws it.
private struct Shown {
    let snapshot: WidgetSnapshot
    let data: CardData
    let look: GlucoseLook

    init?(_ context: ActivityViewContext<GlucoseActivity>) {
        guard let snapshot = context.state.snapshot else { return nil }
        self.snapshot = snapshot
        // drawn with the reading, or at the moment it turned old
        let age = context.isStale ? (snapshot.data.latest?.stale ?? 300) + 1 : 0
        data = snapshot.data(at: max(context.state.at.addingTimeInterval(age), .distantPast))
        look = GlucoseCard.face(data, unit: snapshot.unit, surface: .widgetValue)
    }

    /// The value while it is now's; the small forms have no room to say that it is old.
    var now: String? { look.shown && !look.strike ? look.text : nil }
}

private struct ValueText: View {
    let shown: Shown

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 4) {
            Text(verbatim: shown.look.text ?? GlucoseCard.noValueText).strikethrough(shown.look.strike)
            Text(verbatim: shown.look.arrowText ?? "")
        }
        .foregroundStyle(shown.look.strike ? .secondary : .primary)
    }
}

/// The renderer's picture.
private struct CardPicture: View {
    let shown: Shown
    let surface: CardSurface
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        GeometryReader { geo in
            let room = GlucoseCard.overflowRoom
            // the state is small: at three times the size the picture stays sharp without weighing on iOS's own limit
            if let image = GlucoseCard.widgetImage(
                surface: surface, size: geo.size, config: shown.snapshot.config, data: shown.data,
                unit: shown.snapshot.unit, dark: scheme == .dark || surface == .widgetGraph, tinted: false, scale: 3,
                overflow: room)
            {
                Image(decorative: image, scale: 3).offset(x: -room, y: -room)
            }
        }
        .accessibilityElement()
        .accessibilityLabel(
            GlucoseCard.accessibilityLabel(
                shown.data, unit: shown.snapshot.unit, surface: surface, config: shown.snapshot.config))
    }
}

private struct EndedText: View {
    let alertsGoOn: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("Open Sukrara to show your glucose here again").font(.headline)
            (alertsGoOn
                ? Text("iPhone ends this after 8 hours. Your alerts go on.") : Text("iPhone ends this after 8 hours."))
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
