// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import SukraraCore
import SukraraGraph
import SwiftUI
import WidgetKit

/// The glucose on the Lock Screen and in the Dynamic Island. With Sukrara asleep iOS draws it again just once, when the
/// value turns old (`isStale`), and that picture may stand for hours: so the value is struck through, how long ago it
/// was goes on by itself (`Text` with a date), and what would be wrong later is left out (`WidgetSnapshot.standing`).
struct GlucoseLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: GlucoseActivity.self) { context in
            Group {
                if let shown = Shown(context) {
                    if shown.waits { WaitingText(shown: shown).padding() } else { LockScreenCard(shown: shown) }
                } else {
                    EndedText(alertsGoOn: context.state.alertsGoOn).padding()
                }
            }
            // Always dark. iOS settles the ground and what stands on it apart from each other: the Lock Screen had a light
            // ground under the picture for a dark one, its numbers and rings white on white.
            .environment(\.colorScheme, .dark)
            .activityBackgroundTint(Color(cgColor: GlucoseCard.widgetBackground(dark: true)))
            .activitySystemActionForegroundColor(.white)
            .privacySensitive()
            // a tap says that somebody is there (as on `CardWidget`)
            .widgetURL(URL(string: SukraraIDs.Link.panel))
        } dynamicIsland: { context in
            let shown = Shown(context)
            return DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    if let shown, !shown.waits { CardPicture(shown, .value).frame(height: 44) }
                }
                DynamicIslandExpandedRegion(.trailing) {
                    if let shown, !shown.waits { CardPicture(shown, .slots).frame(height: 44) }
                }
                DynamicIslandExpandedRegion(.bottom) {
                    if let shown, shown.waits {
                        WaitingText(shown: shown)
                    } else if let shown {
                        VStack(spacing: 4) {
                            AboutLine(shown: shown)
                            CardPicture(shown.inIsland, .graph).frame(height: shown.hasLine ? 58 : 76)
                        }
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(shown.spoken)
                    } else {
                        EndedText(alertsGoOn: context.state.alertsGoOn)
                    }
                }
            } compactLeading: {
                // each small part has the link itself: with only the whole island's, a tap opened Sukrara and brought it no word of it
                // (simulator, iOS 27.0), so it answered nothing
                Group {
                    if let warmUp = shown?.warmUp {
                        WarmUpRing(warmUp: warmUp)
                    } else {
                        Text(verbatim: shown?.now ?? GlucoseCard.noValueText).bold().monospacedDigit()
                            .foregroundStyle(shown?.colour ?? .secondary)
                    }
                }
                .widgetURL(URL(string: SukraraIDs.Link.panel))
            } compactTrailing: {
                Group {
                    if let warmUp = shown?.warmUp {
                        Self.time(to: warmUp.upperBound).foregroundStyle(.secondary)
                    } else if let shown, shown.now != nil {
                        Text(verbatim: shown.look.arrowText ?? "").bold().foregroundStyle(shown.colour)
                    } else if let shown, !shown.waits {
                        // how long ago the reading was
                        Self.time(to: shown.at).foregroundStyle(.secondary)
                    }
                }
                .widgetURL(URL(string: SukraraIDs.Link.panel))
            } minimal: {
                Group {
                    if let warmUp = shown?.warmUp {
                        WarmUpRing(warmUp: warmUp)
                    } else {
                        Text(verbatim: shown?.now ?? GlucoseCard.noValueText).bold().monospacedDigit()
                            .minimumScaleFactor(0.7)
                            .foregroundStyle(shown?.colour ?? .secondary)
                    }
                }
                .widgetURL(URL(string: SukraraIDs.Link.panel))
            }
            .widgetURL(URL(string: SukraraIDs.Link.panel))
        }
    }

    /// "42 min", since `date` or until it; it goes on without anybody drawing it again.
    private static func time(to date: Date) -> some View {
        Text(
            .currentDate,
            format: .offset(
                to: date, allowedFields: [.day, .hour, .minute], maxFieldCount: 1, sign: .never)
        )
        .textVariant(.sizeDependent)
        // with more room it says "42 minutes", and the Island goes over half the screen's top
        .frame(maxWidth: 48)
        .lineLimit(1)
    }
}

/// The card as it stands when iOS draws it.
private struct Shown {
    var snapshot: WidgetSnapshot
    let data: CardData
    let look: GlucoseLook
    /// The reading's time.
    let at: Date
    let isOld: Bool
    /// The sensor has said no value yet: it warms up, or its first reading is on its way.
    let waits: Bool
    /// The sensor isn't found yet, and won't be without Sukrara on the screen.
    let needsOpenApp: Bool
    /// The one that warms up, or whose first reading is still on its way.
    private let sensor: SensorInfo?

    init?(_ context: ActivityViewContext<GlucoseActivity>) {
        guard let card = context.state.snapshot else { return nil }
        at = context.state.at
        isOld = context.isStale
        snapshot = isOld ? card.standing() : card
        // iOS may draw it a moment before the value turns old
        data = snapshot.timed(at: isOld ? max(.now, at + (card.data.latest?.stale ?? 300) + 1) : at)
        look = GlucoseCard.face(data, unit: snapshot.unit, surface: .widgetValue)
        // as it was when it was told: a reading of the sensor before doesn't come back when the warm-up is over
        let told = GlucoseCard.face(card.data(at: at), unit: card.unit, surface: .widgetValue)
        needsOpenApp = context.state.needsOpenApp && (isOld || card.data.latest == nil || told.state == .warmingUp)
        waits = needsOpenApp || told.state == .warmingUp || card.data.latest == nil
        // one that this iPhone met long after its warm-up: a time of the day would be another day's
        let isNew = card.data.sensor.map { card.data.now - $0.warmupEnd < 12 * 3600 } ?? false
        // what counts down would say that all goes by itself
        sensor = !needsOpenApp && (told.state == .warmingUp || (waits && isNew)) ? card.data.sensor : nil
    }

    /// The end of the warm-up.
    var ready: Date? { sensor.map { Date(timeIntervalSince1970: $0.warmupEnd) } }

    /// The warm-up, while it goes on.
    var warmUp: ClosedRange<Date>? {
        guard waits, !isOld, let sensor, let ready, at < ready else { return nil }
        return min(at, Date(timeIntervalSince1970: sensor.start))...ready
    }

    /// The value while it is now's; the small forms have no room to say that it is old.
    var now: String? { look.shown && !look.strike ? look.text : nil }

    /// The value's colour, as on the card.
    var colour: Color {
        GlucoseCard.valueColor(data, config: snapshot.config, dark: true).map { Color(cgColor: $0) }
            ?? .secondary
    }

    var spoken: String { snapshot.spoken(data, .widgetCombined) }

    /// `AboutLine` has something to say.
    var hasLine: Bool { snapshot.name != nil || isOld }

    /// The round corner would cut the sensor's time left.
    var inIsland: Shown {
        var s = self
        s.snapshot.config.sensorTime = false
        return s
    }
}

extension CardPicture {
    /// A part of it in the Dynamic Island, which is always dark.
    fileprivate init(_ shown: Shown, _ part: CardPart) {
        self.init(snapshot: shown.snapshot, data: shown.data, surface: .island, part: part, dark: true)
    }
}

private struct LockScreenCard: View {
    let shown: Shown

    var body: some View {
        VStack(spacing: 4) {
            AboutLine(shown: shown)
            CardPicture(snapshot: shown.snapshot, data: shown.data, surface: .widgetCombined)
        }
        .frame(height: 128)
        .padding(12)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(shown.spoken)
    }
}

/// Whose glucose it is, for who follows somebody, and how long ago an old value was.
private struct AboutLine: View {
    let shown: Shown

    var body: some View {
        if shown.hasLine {
            HStack {
                if let name = shown.snapshot.name { Text(verbatim: name).fontWeight(.semibold) }
                if shown.isOld {
                    Text(
                        "Last reading \(Text(.currentDate, format: .reference(to: shown.at, allowedFields: [.day, .hour, .minute], maxFieldCount: 1, thresholdField: .month)))"
                    )
                    .foregroundStyle(.secondary)
                    // a text that goes on by itself takes all the room there is
                    .multilineTextAlignment(.trailing)
                    .frame(maxWidth: .infinity, alignment: .trailing)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .font(.footnote)
            .lineLimit(1)
        }
    }
}

/// A new sensor before its first value: when there will be one. The card's own warm-up counts minutes, which would stand
/// still here: with Sukrara asleep only iOS's own ring and times go on.
private struct WaitingText: View {
    let shown: Shown

    var body: some View {
        HStack(spacing: 14) {
            if let warmUp = shown.warmUp { WarmUpRing(warmUp: warmUp).frame(width: 40, height: 40) }
            VStack(alignment: .leading, spacing: 2) {
                if let name = shown.snapshot.name { Text(verbatim: name).font(.footnote).fontWeight(.semibold) }
                if shown.needsOpenApp {
                    Text("Looking for the sensor").font(.headline)
                    Text("Open Sukrara and keep it open until the sensor is found. No glucose or alerts until then.")
                        .font(.subheadline).foregroundStyle(.secondary)
                } else if shown.warmUp != nil, let ready = shown.ready {
                    Text("Sensor warming up").font(.headline)
                    Text("Ready at \(Text(ready, style: .time)). No glucose or alerts until then.")
                        .font(.subheadline).foregroundStyle(.secondary)
                } else {
                    Text("Waiting for the first reading").font(.headline)
                    if let ready = shown.ready {
                        Text("The warm-up ended at \(Text(ready, style: .time)).")
                            .font(.subheadline).foregroundStyle(.secondary)
                    } else {
                        Text("No glucose or alerts until then.").font(.subheadline).foregroundStyle(.secondary)
                    }
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// It fills until the sensor is ready, as the card's disc does; iOS moves it.
private struct WarmUpRing: View {
    let warmUp: ClosedRange<Date>

    var body: some View {
        ProgressView(timerInterval: warmUp, countsDown: false) {
            Text("Sensor warming up")
        } currentValueLabel: {
            EmptyView()
        }
        .progressViewStyle(.circular)
        .labelsHidden()
        .tint(.primary)
    }
}

private struct EndedText: View {
    let alertsGoOn: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("Open Sukrara to show your glucose here again").font(.headline)
            (alertsGoOn
                ? Text("iPhone ends this after 8 hours. Your alerts go on.")
                : Text("iPhone ends this after 8 hours."))
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
