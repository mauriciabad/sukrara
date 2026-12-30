// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

nonisolated struct GlucoseEntry: TimelineEntry {
    let date: Date
    /// As this widget shows it; nil = nothing to show.
    let snapshot: WidgetSnapshot?
    var ground = GroundChoice.automatic
}

/// Reads the snapshot the app writes into the App Group and nothing else.
nonisolated struct GlucoseProvider<Choices: WidgetChoices>: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> GlucoseEntry {
        GlucoseEntry(date: .now, snapshot: nil)
    }

    func snapshot(for choices: Choices, in context: Context) async -> GlucoseEntry {
        GlucoseEntry(date: .now, snapshot: Self.read(choices), ground: choices.ground)
    }

    func timeline(for choices: Choices, in context: Context) async -> Timeline<GlucoseEntry> {
        let snapshot = Self.read(choices)
        let dates = WidgetTimeline.dates(snapshot, now: .now, most: Self.most(context.family))
        return Timeline(
            entries: dates.map { GlucoseEntry(date: $0, snapshot: snapshot, ground: choices.ground) },
            policy: WidgetTimeline.reloadAfter(dates).map { .after($0) } ?? .never)
    }

    private static func read(_ choices: Choices) -> WidgetSnapshot? {
        SukraraPaths.appGroupSnapshot().flatMap { try? Data(contentsOf: $0) }.flatMap(WidgetSnapshot.decode)?
            .with(choices.place)
    }

    /// iOS draws all of a timeline's pictures at once and gives a widget 30 MB: the larger they are, the fewer. After the last one
    /// it asks for more.
    private static func most(_ family: WidgetFamily) -> Int {
        switch family {
        case .systemSmall: 20
        case .systemMedium: 12
        case .accessoryCircular, .accessoryInline, .accessoryRectangular: WidgetTimeline.maxEntries
        default: 8
        }
    }
}

struct GlucoseAndGraphWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(
            kind: SukraraIDs.WidgetKind.combined, intent: GlucoseAndGraphChoices.self,
            provider: GlucoseProvider<GlucoseAndGraphChoices>()
        ) { GlucoseWidgetView(widget: .both, entry: $0) }
        .contentMarginsDisabled()
        .configurationDisplayName("Glucose and graph")
        .description("Your glucose, its trend, time in range and the last hours.")
        .supportedFamilies(
            [.systemSmall, .systemMedium, .systemLarge] + [WidgetFamily].wholePage + [.accessoryRectangular])
    }
}

struct GlucoseOnlyWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(
            kind: SukraraIDs.WidgetKind.value, intent: GlucoseOnlyChoices.self,
            provider: GlucoseProvider<GlucoseOnlyChoices>()
        ) { GlucoseWidgetView(widget: .value, entry: $0) }
        .contentMarginsDisabled()
        .configurationDisplayName("Glucose only")
        .description("Your glucose, its trend and time in range.")
        .supportedFamilies([
            .systemSmall, .systemMedium, .accessoryCircular, .accessoryRectangular, .accessoryInline,
        ])
    }
}

struct GraphOnlyWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(
            kind: SukraraIDs.WidgetKind.graph, intent: GraphOnlyChoices.self,
            provider: GlucoseProvider<GraphOnlyChoices>()
        ) { GlucoseWidgetView(widget: .graph, entry: $0) }
        .contentMarginsDisabled()
        .configurationDisplayName("Graph only")
        .description("The last hours, without your glucose value.")
        .supportedFamilies(
            [.systemSmall, .systemMedium, .systemLarge] + [WidgetFamily].wholePage + [.accessoryRectangular])
    }
}

extension [WidgetFamily] {
    /// iOS 27's widget over nearly the whole Home Screen.
    fileprivate static var wholePage: [WidgetFamily] {
        if #available(iOS 27.0, *) { [.systemExtraLargePortrait] } else { [] }
    }
}

struct GlucoseWidgetView: View {
    let widget: GlucoseWidget
    let entry: GlucoseEntry
    @Environment(\.widgetFamily) private var family
    @Environment(\.widgetRenderingMode) private var renderingMode
    @Environment(\.showsWidgetContainerBackground) private var hasGround
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var displayScale

    /// *Appearance* counts where the widget has its own ground: in StandBy, in the car and in one ink iOS decides.
    private var isDark: Bool {
        guard hasGround, renderingMode == .fullColor else { return scheme == .dark }
        return entry.ground.isDark ?? (scheme == .dark)
    }

    /// Leave room at the rounded corners without adding WidgetKit margins to the card's own.
    private var inset: CGFloat {
        switch family {
        case .accessoryInline, .accessoryCircular, .accessoryRectangular: 0
        default: hasGround ? 8 : 0
        }
    }

    var body: some View {
        Group {
            if let snapshot = entry.snapshot {
                WidgetPicture(
                    widget: widget, snapshot: snapshot, date: entry.date,
                    place: WidgetPlace(
                        family: family, isOneInk: renderingMode != .fullColor,
                        isBare: family == .systemSmall && !hasGround, isDark: isDark, scale: displayScale))
            } else {
                NoGlucose(family: family).environment(\.colorScheme, isDark ? .dark : .light)
            }
        }
        .padding(inset)
        .containerBackground(for: .widget) {
            if entry.ground == .automatic || renderingMode != .fullColor {
                Color(uiColor: .systemBackground)
            } else {
                Color(cgColor: GlucoseCard.widgetBackground(dark: isDark))
            }
        }
        // without a link the app hears nothing of the tap, and it answers a very low for the followers
        .widgetURL(URL(string: SukraraIDs.Link.panel))
    }
}
