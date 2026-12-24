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
    func placeholder(in context: Context) -> SnapshotEntry { SnapshotEntry(date: .now, snapshot: nil) }

    func getSnapshot(in context: Context, completion: @escaping (SnapshotEntry) -> Void) {
        completion(SnapshotEntry(date: .now, snapshot: Self.read()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<SnapshotEntry>) -> Void) {
        let snapshot = Self.read()
        let dates = WidgetTimeline.dates(snapshot, now: .now)
        let policy: TimelineReloadPolicy = WidgetTimeline.reloadAfter(dates).map { .after($0) } ?? .never
        completion(Timeline(entries: dates.map { SnapshotEntry(date: $0, snapshot: snapshot) }, policy: policy))
    }

    private static func read() -> WidgetSnapshot? {
        SukraraPaths.appGroupSnapshot().flatMap { try? Data(contentsOf: $0) }.flatMap(WidgetSnapshot.decode)
    }
}

/// The card on the Home Screen (the renderer's picture) and its value on the Lock Screen (text the system draws).
struct CardWidget: Widget {
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: SukraraIDs.WidgetKind.combined, provider: SnapshotProvider()) { entry in
            CardWidgetView(entry: entry)
        }
        .configurationDisplayName("Glucose and graph")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryRectangular])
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
                let data = snapshot.data(at: entry.date)
                if family == .accessoryRectangular {
                    lockScreen(GlucoseCard.face(data, unit: snapshot.unit, surface: .widgetValue), snapshot.unit)
                } else {
                    card(snapshot, data)
                }
            } else {
                Text("Open Sukrara")
            }
        }
        .containerBackground(for: .widget) { Color(cgColor: GlucoseCard.widgetBackground(dark: scheme == .dark)) }
    }

    private func lockScreen(_ look: GlucoseLook, _ unit: GlucoseUnit) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 4) {
            Text(look.text ?? GlucoseCard.noValueText)
                .font(.system(.largeTitle, design: .rounded, weight: .bold))
                .strikethrough(look.strike)
            Text(look.arrowText ?? "")
                .font(.title2)
            Spacer(minLength: 0)
        }
    }

    private func card(_ snapshot: WidgetSnapshot, _ data: CardData) -> some View {
        GeometryReader { geo in
            let room = GlucoseCard.overflowRoom
            let tinted = renderingMode != .fullColor
            if let image = GlucoseCard.widgetImage(
                surface: .widgetCombined, size: geo.size, config: snapshot.config, data: data, unit: snapshot.unit,
                dark: scheme == .dark, tinted: tinted, scale: displayScale, overflow: room)
            {
                Image(decorative: image, scale: displayScale)
                    .renderingMode(tinted ? .template : .original)
                    .offset(x: -room, y: -room)
            }
        }
        .accessibilityElement()
        .accessibilityLabel(
            GlucoseCard.accessibilityLabel(
                data, unit: snapshot.unit, surface: .widgetCombined, config: snapshot.config))
    }
}
