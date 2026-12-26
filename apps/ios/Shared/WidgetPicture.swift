// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

/// The three widgets, as on Android and the Mac.
enum GlucoseWidget: CaseIterable {
    case both, value, graph

    var surface: CardSurface {
        switch self {
        case .both: .widgetCombined
        case .value: .widgetValue
        case .graph: .widgetGraph
        }
    }
}

/// How iOS shows a widget. The widget itself reads it from its environment; Settings' pictures and the tests name it.
struct WidgetPlace: Equatable {
    var family = WidgetFamily.systemSmall
    /// iOS fills it with one ink: a tinted or clear Home Screen, the Lock Screen, StandBy in the dark, where it is all red.
    var isOneInk = false
    /// Without its ground and larger: StandBy and CarPlay. iOS doesn't say which of the two, so both get what a driver may see.
    var isBare = false
    var isDark = false
    var scale: CGFloat = 3
}

/// One widget's picture, for `date`: the renderer's card, or on the Lock Screen's smallest places text that iOS draws. Every one
/// has its reading's time.
struct WidgetPicture: View {
    let widget: GlucoseWidget
    /// As this widget shows it (`WidgetSnapshot.with`).
    let snapshot: WidgetSnapshot
    let date: Date
    let place: WidgetPlace

    var body: some View {
        if place.family == .accessoryInline {
            // iOS takes a text and nothing around it
            LineText(line: snapshot.line(at: date))
        } else {
            let data = roomy.timed(at: date)
            let shown = roomy.ringless(if: widget == .both && place.family == .systemSmall, at: data)
            Group {
                if place.family == .accessoryCircular {
                    RoundGlucose(snapshot: shown, data: data)
                } else {
                    card(shown, data)
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(shown.spoken(data, widget.surface))
        }
    }

    /// As the place has room for it.
    private var roomy: WidgetSnapshot {
        if place.isBare { return snapshot.atAGlance() }
        return widget == .both && place.family == .accessoryRectangular ? snapshot.besideValue() : snapshot
    }

    /// A picture bigger than this takes too much of the 30 MB that iOS gives a widget: only the large ones are.
    private static let mostPixels: CGFloat = 900_000

    private func card(_ shown: WidgetSnapshot, _ data: CardData) -> some View {
        GeometryReader { geo in
            let room = GlucoseCard.overflowRoom
            let area = (geo.size.width + 2 * room) * (geo.size.height + 2 * room)
            let scale = min(place.scale, (Self.mostPixels / max(area, 1)).squareRoot())
            // on no ground of its own it stands on the car's or the screen's
            let image =
                place.isBare && !place.isOneInk
                ? GlucoseCard.image(
                    surface: widget.surface, size: geo.size, config: shown.config, data: data, unit: shown.unit,
                    dark: place.isDark, scale: scale, overflow: room)
                : GlucoseCard.widgetImage(
                    surface: widget.surface, size: geo.size, config: shown.config, data: data, unit: shown.unit,
                    dark: place.isDark, tinted: place.isOneInk, scale: scale, overflow: room)
            if let image {
                Image(decorative: image, scale: scale)
                    .renderingMode(place.isOneInk ? .template : .original)
                    .foregroundStyle(.primary)
                    .offset(x: -room, y: -room)
            }
        }
    }
}

/// The Lock Screen's round one: the value in the middle, where the circle is widest, between its arrow and its time, which keeps
/// off the edge ("3:48 PM" ran over it).
private struct RoundGlucose: View {
    let snapshot: WidgetSnapshot
    let data: CardData

    var body: some View {
        let look = GlucoseCard.face(data, unit: snapshot.unit, surface: .widgetValue)
        ZStack {
            AccessoryWidgetBackground()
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
}

/// The line over the Lock Screen's clock (`GlanceLine`).
struct LineText: View {
    let line: GlanceLine

    var body: some View {
        switch line {
        case .now(let value, let arrow, let at):
            Text(
                "\(Text(verbatim: [value, arrow].compactMap(\.self).joined(separator: " "))) · \(Text(at, style: .time))",
                tableName: "Outside")
        case .was(let value, let at):
            Text("Was \(Text(verbatim: value)) · \(Text(at, style: .time))", tableName: "Outside")
        case .noReading(let since?): Text("No reading since \(Text(since, style: .time))", tableName: "Outside")
        case .noReading(nil): Text("No readings yet", tableName: "Outside")
        case .warmingUp: Text("Sensor warming up", tableName: "Outside")
        case .ended: Text("Sensor ended", tableName: "Outside")
        }
    }
}

/// A widget without anything to show: there is no source yet, or nobody's glucose is followed.
struct NoGlucose: View {
    let family: WidgetFamily

    var body: some View {
        switch family {
        case .accessoryCircular:
            ZStack {
                AccessoryWidgetBackground()
                Text(verbatim: GlucoseCard.noValueText).font(.system(size: 24, weight: .bold, design: .rounded))
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text("Open Sukrara", tableName: "Outside"))
        case .accessoryInline: Text("Open Sukrara", tableName: "Outside")
        default:
            Text("Open Sukrara", tableName: "Outside")
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }
}
