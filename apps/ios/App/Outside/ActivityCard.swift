// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraGraph

/// The card as the Live Activity carries it: iOS draws it outside the app and takes 4 KB for everything, so what isn't
/// drawn there stays out, and the graph has a reading every 5 or 10 minutes.
nonisolated enum ActivityCard {
    /// The most bytes it may have; the rest is iOS's own.
    static let most = 2_700
    /// The hours its graph can have at most: with more, its share of the last day would be counted from a reading every
    /// ten minutes, and say another number than home.
    static let mostHours = 12
    /// What is offered for its *Time Shown*.
    static let hours = [3, 6, 12]

    /// The hours it shows for what was chosen (`place`), else for the app's.
    static func hours(_ config: GraphConfig, _ place: PlaceOverrides) -> Int {
        min(place.hours ?? config.hours, mostHours)
    }

    /// `snapshot` as `place` shows it, compressed; fewer hours only when it doesn't fit otherwise.
    static func packed(_ snapshot: WidgetSnapshot, _ place: PlaceOverrides = PlaceOverrides(), most: Int = most)
        -> Data?
    {
        // the rings count the days before too
        var whole = snapshot.light().with(place)
        // no room for the pump's own graph
        whole.data.pump?.chart = nil
        let readings = snapshot.data.readings
        let wanted = hours(snapshot.config, place)
        var tries: [(hours: Int, every: TimeInterval)] = [(wanted, 300), (wanted, 600)]
        tries += [6, 3, 1].filter { $0 < wanted }.map { ($0, 600) }
        for (hours, every) in tries {
            var card = whole
            let from = whole.data.now - Double(hours) * 3600
            card.config.hours = hours
            card.data.readings = thinned(readings, from: from, every: every)
            (card.data.marks, card.data.alerts.muteEnds) = light(
                snapshot.data.marks.filter { $0.t >= from }, snapshot.data.alerts.muteEnds)
            guard let bytes = try? card.encoded(),
                let small = try? (bytes as NSData).compressed(using: .lzfse) as Data
            else { return nil }
            if small.count <= most { return small }
        }
        return nil
    }

    /// Counted back from the newest, which stays as it is: it is the value. Of the others only the line is drawn.
    static func thinned(_ readings: [GraphReading], from: TimeInterval, every: TimeInterval) -> [GraphReading] {
        var kept: [GraphReading] = []
        for r in readings.sorted(by: { $0.t > $1.t }) where r.t >= from || kept.isEmpty {
            guard let last = kept.last else {
                kept.append(r)
                continue
            }
            if last.t - r.t >= every - 30 { kept.append(GraphReading(t: r.t.rounded(), v: r.v.rounded())) }
        }
        return kept.reversed()
    }

    /// A note's words and long ids that nobody asks for take room and aren't drawn.
    private static func light(_ marks: [GraphMark], _ ends: [String: TimeInterval])
        -> (marks: [GraphMark], ends: [String: TimeInterval])
    {
        var kept: [String: TimeInterval] = [:]
        let light = marks.enumerated().map { n, mark in
            var mark = mark
            kept["\(n)"] = ends[mark.id]
            (mark.n, mark.id) = ("", "\(n)")
            return mark
        }
        return (light, kept)
    }
}
