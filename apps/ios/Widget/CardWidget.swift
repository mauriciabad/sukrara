// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

struct SnapshotEntry: TimelineEntry {
    let date: Date
    let snapshot: WidgetSnapshot?
}

/// Reads the snapshot the app writes into the App Group and nothing else.
struct SnapshotProvider: TimelineProvider {
    func placeholder(in context: Context) -> SnapshotEntry {
        SnapshotEntry(date: .now, snapshot: nil)
    }

    func getSnapshot(in context: Context, completion: @escaping (SnapshotEntry) -> Void) {
        completion(SnapshotEntry(date: .now, snapshot: Self.read()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SnapshotEntry>) -> Void) {
        let snapshot = Self.read()
        let dates = WidgetTimeline.dates(snapshot, now: .now)
        let policy: TimelineReloadPolicy =
            WidgetTimeline.reloadAfter(dates).map { .after($0) } ?? .never
        completion(
            Timeline(entries: dates.map { SnapshotEntry(date: $0, snapshot: snapshot) }, policy: policy))
    }

    private static func read() -> WidgetSnapshot? {
        SukraraPaths.appGroupSnapshot().flatMap { try? Data(contentsOf: $0) }.flatMap(
            WidgetSnapshot.decode)
    }
}

/// The card on the Home Screen and, in one ink, on the Lock Screen; round, only its value.
struct CardWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: SukraraIDs.WidgetKind.combined, provider: SnapshotProvider()) {
            entry in
            CardWidgetView(entry: entry)
        }
        .configurationDisplayName("Glucose and graph")
        .description("Value, time-in-range rings and the graph.")
        .supportedFamilies([
            .systemSmall, .systemMedium, .systemLarge, .accessoryRectangular, .accessoryCircular,
        ])
    }
}

struct CardWidgetView: View {
    let entry: SnapshotEntry
    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var renderingMode
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        Group {
            if let snapshot = entry.snapshot {
                let data = snapshot.timed(at: entry.date)
                Group {
                    if family == .accessoryCircular { round(snapshot, data) } else { card(snapshot, data) }
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(snapshot.spoken(data, .widgetCombined))
            } else {
                Text("Open Sukrara")
            }
        }
        .containerBackground(for: .widget) {
            Color(cgColor: GlucoseCard.widgetBackground(dark: scheme == .dark))
        }
        // without a link the app hears nothing of the tap, and it answers a very low for the followers
        .widgetURL(URL(string: SukraraIDs.Link.panel))
    }

    private func round(_ snapshot: WidgetSnapshot, _ data: CardData) -> some View {
        let look = GlucoseCard.face(data, unit: snapshot.unit, surface: .widgetValue)
        return ZStack {
            AccessoryWidgetBackground()
            // the value in the middle, where the circle is widest; the time keeps off its edge ("3:48 PM" ran over it)
            VStack(spacing: -1) {
                if look.shown, !look.strike {
                    Text(verbatim: look.arrowText ?? "").font(.system(size: 11, weight: .bold))
                }
                Text(verbatim: look.text ?? GlucoseCard.noValueText)
                    .font(.system(size: 24, weight: .bold, design: .rounded))
                    .strikethrough(look.strike)
                    .padding(.horizontal, 4)
                if let at = data.latest?.t {
                    Text(Date(timeIntervalSince1970: at), style: .time)
                        .font(.system(size: 11, weight: .medium))
                        .padding(.horizontal, 11)
                }
            }
            .lineLimit(1)
            .minimumScaleFactor(0.6)
        }
    }

    private func card(_ snapshot: WidgetSnapshot, _ data: CardData) -> some View {
        GeometryReader { geo in
            let room = GlucoseCard.overflowRoom
            let tinted = renderingMode != .fullColor
            if let image = GlucoseCard.widgetImage(
                surface: .widgetCombined, size: geo.size, config: snapshot.config, data: data,
                unit: snapshot.unit,
                dark: scheme == .dark, tinted: tinted, scale: displayScale, overflow: room)
            {
                Image(decorative: image, scale: displayScale)
                    .renderingMode(tinted ? .template : .original)
                    .offset(x: -room, y: -room)
            }
        }
    }
}
