// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The Live Activity's card as it stands when iOS draws it. `isOld`: iOS says that the value has turned old.
struct ActivityLook {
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

    /// nil = it has ended.
    init?(_ state: GlucoseActivity.ContentState, isOld: Bool) {
        guard let card = state.snapshot else { return nil }
        at = state.at
        self.isOld = isOld
        snapshot = isOld ? card.standing() : card
        // iOS may draw it a moment before the value turns old
        data = snapshot.timed(at: isOld ? max(.now, at + (card.data.latest?.stale ?? 300) + 1) : at)
        look = GlucoseCard.face(data, unit: snapshot.unit, surface: .widgetValue)
        // as it was when it was told: a reading of the sensor before doesn't come back when the warm-up is over
        let told = GlucoseCard.face(card.data(at: at), unit: card.unit, surface: .widgetValue)
        needsOpenApp = state.needsOpenApp && (isOld || card.data.latest == nil || told.state == .warmingUp)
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

    /// `ActivityAboutLine` has something to say.
    var hasLine: Bool { snapshot.name != nil || isOld }

    /// The round corner would cut the sensor's time left.
    var inIsland: ActivityLook {
        var s = self
        s.snapshot.config.sensorTime = false
        return s
    }
}

/// On the Lock Screen, and enlarged over the whole screen in StandBy. Always dark: iOS settles the ground and what stands on it
/// apart from each other, and the Lock Screen had a light ground under the picture for a dark one, its numbers white on white.
struct ActivityCardView: View {
    let shown: ActivityLook?
    let alertsGoOn: Bool

    var body: some View {
        if let shown {
            if shown.waits { WaitingText(shown: shown).padding() } else { LockScreenCard(shown: shown) }
        } else {
            EndedText(alertsGoOn: alertsGoOn).padding()
        }
    }
}

private struct LockScreenCard: View {
    let shown: ActivityLook

    var body: some View {
        VStack(spacing: 4) {
            ActivityAboutLine(shown: shown)
            CardPicture(snapshot: shown.snapshot, data: shown.data, surface: .widgetCombined, dark: true)
        }
        .frame(height: 128)
        .padding(12)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(shown.spoken)
    }
}

/// Whose glucose it is, for who follows somebody, and how long ago an old value was.
struct ActivityAboutLine: View {
    let shown: ActivityLook

    var body: some View {
        if shown.hasLine {
            HStack {
                if let name = shown.snapshot.name { Text(verbatim: name).fontWeight(.semibold) }
                if shown.isOld {
                    Text(
                        "Last reading \(Text(.currentDate, format: .reference(to: shown.at, allowedFields: [.day, .hour, .minute], maxFieldCount: 1, thresholdField: .month)))",
                        tableName: "Outside"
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
struct WaitingText: View {
    let shown: ActivityLook

    var body: some View {
        HStack(spacing: 14) {
            if let warmUp = shown.warmUp { WarmUpRing(warmUp: warmUp).frame(width: 40, height: 40) }
            VStack(alignment: .leading, spacing: 2) {
                if let name = shown.snapshot.name { Text(verbatim: name).font(.footnote).fontWeight(.semibold) }
                if shown.needsOpenApp {
                    Text("Looking for the sensor", tableName: "Outside").font(.headline)
                    Text(
                        "Open Sukrara and keep it open until the sensor is found. No glucose or alerts until then.",
                        tableName: "Outside"
                    )
                    .font(.subheadline).foregroundStyle(.secondary)
                } else if shown.warmUp != nil, let ready = shown.ready {
                    Text("Sensor warming up", tableName: "Outside").font(.headline)
                    Text(
                        "Ready at \(Text(ready, style: .time)). No glucose or alerts until then.", tableName: "Outside"
                    )
                    .font(.subheadline).foregroundStyle(.secondary)
                } else {
                    Text("Waiting for the first reading", tableName: "Outside").font(.headline)
                    if let ready = shown.ready {
                        Text("The warm-up ended at \(Text(ready, style: .time)).", tableName: "Outside")
                            .font(.subheadline).foregroundStyle(.secondary)
                    } else {
                        Text("No glucose or alerts until then.", tableName: "Outside")
                            .font(.subheadline).foregroundStyle(.secondary)
                    }
                }
            }
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// It fills until the sensor is ready, as the card's disc does; iOS moves it.
struct WarmUpRing: View {
    let warmUp: ClosedRange<Date>

    var body: some View {
        ProgressView(timerInterval: warmUp, countsDown: false) {
            Text("Sensor warming up", tableName: "Outside")
        } currentValueLabel: {
            EmptyView()
        }
        .progressViewStyle(.circular)
        .labelsHidden()
        .tint(.primary)
    }
}

struct EndedText: View {
    let alertsGoOn: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("Open Sukrara to show your glucose here again", tableName: "Outside").font(.headline)
            (alertsGoOn
                ? Text("iPhone ends this after 8 hours. Your alerts go on.", tableName: "Outside")
                : Text("iPhone ends this after 8 hours.", tableName: "Outside"))
                .font(.subheadline)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
