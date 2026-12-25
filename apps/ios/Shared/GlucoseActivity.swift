// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import ActivityKit
import Foundation
import SukraraCore
import SukraraGraph

/// The Live Activity (Lock Screen and Dynamic Island): the card's own data, as the widgets have it, so that the renderer
/// draws and decides here too. It is drawn outside the app, which may be asleep: everything it needs is in the state.
nonisolated struct GlucoseActivity: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        /// A `WidgetSnapshot`, compressed; nil = it has ended and says how to have it back.
        var card: Data?
        /// The reading's time.
        var at: Date
        /// The sensor was scanned and isn't found yet: that needs Sukrara on the screen.
        var needsOpenApp = false
        /// The alerts don't need Sukrara open: said when it has ended. An account or a followed phone can't promise it.
        var alertsGoOn = false

        var snapshot: WidgetSnapshot? {
            card.flatMap { try? ($0 as NSData).decompressed(using: .lzfse) as Data }.flatMap(
                WidgetSnapshot.decode)
        }
    }

    /// iOS takes 4 KB for everything; this leaves room for its own part.
    static let most = 2_700

    /// The state for `snapshot`: the last hours at one reading each five minutes, fewer until it fits.
    static func state(_ snapshot: WidgetSnapshot, at: Date, needsOpenApp: Bool = false) -> ContentState? {
        // the rings count the days before too
        let whole = snapshot.light()
        for (hours, every) in [(6.0, 300.0), (3, 300), (3, 600), (1, 600)] {
            var s = whole
            s.data.readings = thinned(
                snapshot.data.readings, from: s.data.now - hours * 3600, every: every)
            s.data.marks = snapshot.data.marks.filter { $0.t >= s.data.now - hours * 3600 }
            s.config.hours = Int(hours)
            guard let bytes = try? s.encoded(),
                let small = try? (bytes as NSData).compressed(using: .lzfse) as Data
            else { return nil }
            if small.count <= most { return ContentState(card: small, at: at, needsOpenApp: needsOpenApp) }
        }
        return nil
    }

    /// Counted back from the newest, which stays: it is the value.
    static func thinned(_ readings: [GraphReading], from: TimeInterval, every: TimeInterval)
        -> [GraphReading]
    {
        var kept: [GraphReading] = []
        for r in readings.sorted(by: { $0.t > $1.t }) where r.t >= from || kept.isEmpty {
            if let last = kept.last, last.t - r.t < every - 30 { continue }
            kept.append(r)
        }
        return kept.reversed()
    }
}
