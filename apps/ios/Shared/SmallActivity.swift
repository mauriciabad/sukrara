// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import SukraraCore
import SukraraGraph
import SwiftUI

/// The small form, which CarPlay's Dashboard and the Apple Watch's Smart Stack share (iOS has one for both, without saying which it
/// is): the value and its arrow, the reading's time, the line of the last hours. What a driver can't act on isn't there
/// (`WidgetSnapshot.small`). Where each stands: `SmallCard`.
///
/// It comes late to a wrist and may stand there for long, the iPhone out of reach: so the time is always there, under the value, and an
/// old value is struck through by the picture iOS keeps for then. Black and opaque: others' could be seen through, and not read.
struct SmallActivityView: View {
    /// nil = it has ended.
    let shown: ActivityLook?

    var body: some View {
        GeometryReader { geo in
            let margins = SmallCard.margins(geo.size)
            let size = CGSize(
                width: max(geo.size.width - 2 * margins.width, 1), height: max(geo.size.height - 2 * margins.height, 1))
            Group {
                if let shown, !shown.waits { SmallCardView(shown: shown, size: size) } else { SmallWords(shown: shown) }
            }
            .frame(width: size.width, height: size.height, alignment: .leading)
            .padding(.horizontal, margins.width)
            .padding(.vertical, margins.height)
        }
        .background(.black)
    }
}

private struct SmallCardView: View {
    let shown: ActivityLook
    let size: CGSize

    var body: some View {
        let card = shown.snapshot.small()
        let hasValue = shown.look.shown
        let place = SmallCard(size, hasValue: hasValue, hasName: card.name != nil, hasTime: hasValue && !shown.isOld)
        // the renderer writes a time once it is late, and beside the range's word it has no room
        let data =
            place.time == nil ? card.data(at: Date(timeIntervalSince1970: shown.data.now)) : card.data(at: shown.at)
        ZStack(alignment: .topLeading) {
            if let name = card.name, let box = place.name {
                Text(verbatim: name).fontWeight(.semibold).at(box)
            }
            picture(card, data, .value, place.value)
            if let box = place.time {
                Text(shown.at, style: .time).foregroundStyle(.secondary).at(box)
            }
            if let graph = place.graph { picture(card, data, .graph, graph) }
        }
        // the boxes don't grow, and neither do the card's own texts beside it
        .font(.system(size: 13, weight: .medium))
        .lineLimit(1)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(spoken(card, data))
    }

    /// With the reading's time: "2 min ago" would stand there unchanged for as long as the picture does.
    private func spoken(_ card: WidgetSnapshot, _ data: CardData) -> String {
        guard shown.look.shown, let latest = data.latest else { return card.spoken(data, .activitySmall) }
        let time = GlucoseCard.spokenTime(latest.t, now: data.now)
        let reading = GlucoseCard.spokenReading(
            sgv: latest.sgv, band: shown.isOld ? nil : latest.trendBand, unit: card.unit)
        let said = "\(reading), \(shown.isOld ? String(localized: "Last reading \(time)", table: "Outside") : time)"
        return card.name.map { "\($0): \(said)" } ?? said
    }

    private func picture(_ card: WidgetSnapshot, _ data: CardData, _ part: CardPart, _ place: SmallCard.Part)
        -> some View
    {
        CardPicture(snapshot: card, data: data, surface: .activitySmall, part: part, dark: true)
            .frame(width: place.drawn.width, height: place.drawn.height)
            .scaleEffect(place.zoom, anchor: .topLeading)
            .at(place.box, .topLeading)
    }
}

extension View {
    fileprivate func at(_ box: CGRect, _ alignment: Alignment = .leading) -> some View {
        frame(width: box.width, height: box.height, alignment: alignment).offset(x: box.minX, y: box.minY)
    }
}

/// Without a card: a new sensor before its first value, or the Live Activity has ended.
private struct SmallWords: View {
    let shown: ActivityLook?

    var body: some View {
        HStack(spacing: 10) {
            if let warmUp = shown?.warmUp {
                WarmUpRing(warmUp: warmUp).frame(width: 30, height: 30)
            } else if shown?.needsOpenApp ?? true {
                Image(systemName: "iphone").font(.system(size: 26)).foregroundStyle(.secondary).accessibilityHidden(
                    true)
            }
            VStack(alignment: .leading, spacing: 1) {
                if let name = shown?.snapshot.name {
                    Text(verbatim: name).font(.system(size: 13, weight: .semibold)).foregroundStyle(.secondary)
                        .lineLimit(1)
                }
                title.font(.system(size: 15, weight: .semibold))
                line.font(.system(size: 13)).foregroundStyle(.secondary)
            }
            .minimumScaleFactor(0.7)
        }
        .accessibilityElement(children: .combine)
    }

    private var title: Text {
        guard let shown else { return Text("Open Sukrara on your iPhone to see your glucose here", tableName: "Watch") }
        if shown.needsOpenApp { return Text("Looking for the sensor", tableName: "Outside") }
        if shown.warmUp != nil { return Text("Sensor warming up", tableName: "Outside") }
        return Text("Waiting for the first reading", tableName: "Outside")
    }

    @ViewBuilder private var line: some View {
        if let shown {
            if shown.needsOpenApp {
                Text("Open Sukrara on your iPhone", tableName: "Watch")
            } else if shown.warmUp != nil, let ready = shown.ready {
                Text("Ready at \(Text(ready, style: .time))", tableName: "Outside")
            } else {
                Text("No glucose or alerts until then.", tableName: "Outside")
            }
        }
    }
}
