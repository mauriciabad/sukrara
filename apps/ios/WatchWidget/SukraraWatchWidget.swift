// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

@main
struct SukraraWatchWidget: WidgetBundle {
    var body: some Widget {
        BothFace()
        GraphFace()
        ValueFace()
        DoseFace()
    }
}

struct FaceEntry: TimelineEntry {
    let date: Date
    let read: WatchMessage.Read?
}

/// Reads the last message and nothing else, and ages it by the shared steps.
struct FaceProvider: TimelineProvider {
    func placeholder(in context: Context) -> FaceEntry { FaceEntry(date: .now, read: nil) }

    func getSnapshot(in context: Context, completion: @escaping (FaceEntry) -> Void) {
        completion(FaceEntry(date: .now, read: WatchBox.shared.read()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<FaceEntry>) -> Void) {
        let read = WatchBox.shared.read()
        var card: WidgetSnapshot?
        if case .message(let m) = read { card = m.card }
        AgeNote.face().add(.face, reading: card?.data.latest?.t)
        let dates = WidgetTimeline.dates(card, now: .now)
        completion(
            Timeline(
                entries: dates.map { FaceEntry(date: $0, read: read) },
                policy: WidgetTimeline.reloadAfter(dates).map { .after($0) } ?? .never))
    }
}

private struct Face: View {
    let look: FaceView.Look
    let entry: FaceEntry
    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var mode

    var body: some View {
        FaceView(look: look, family: family, read: entry.read, now: entry.date, isTinted: mode != .fullColor)
            .containerBackground(.black, for: .widget)
            .widgetURL(URL(string: look == .dose ? WatchPage.treatmentsLink : SukraraIDs.Link.panel))
    }
}

private func configuration(_ look: FaceView.Look) -> StaticConfiguration<Face> {
    StaticConfiguration(kind: "app.mauri.sukrara.watch.\(look.rawValue)", provider: FaceProvider()) {
        Face(look: look, entry: $0)
    }
}

struct BothFace: Widget {
    var body: some WidgetConfiguration {
        configuration(.both)
            .configurationDisplayName("Glucose and graph")
            .description("Your glucose with its time, and the last 3 hours.")
            .supportedFamilies([.accessoryRectangular, .accessoryCircular, .accessoryCorner, .accessoryInline])
    }
}

struct GraphFace: Widget {
    var body: some WidgetConfiguration {
        configuration(.graph)
            .configurationDisplayName("Graph")
            .description("The last 3 hours, large.")
            .supportedFamilies([.accessoryRectangular])
    }
}

struct ValueFace: Widget {
    var body: some WidgetConfiguration {
        configuration(.value)
            .configurationDisplayName("Glucose")
            .description("The largest number, with your last dose.")
            .supportedFamilies([.accessoryRectangular])
    }
}

struct DoseFace: Widget {
    var body: some WidgetConfiguration {
        configuration(.dose)
            .configurationDisplayName("Last Dose")
            .description("Your last rapid insulin, and how long ago.")
            .supportedFamilies([.accessoryCircular])
    }
}
