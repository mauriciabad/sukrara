// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the app hands the widget through the App Group (`SukraraPaths.appGroupSnapshot()`): the card's whole input,
/// so the widget draws exactly what the app's card shows. Versioned: a snapshot of another version reads as none
/// (the widget then shows its "open Sukrara" state, never a guessed value), and the app rewrites it on its next
/// reading. It lives with the renderer (not SukraraCore) because it carries the card's types.
public struct WidgetSnapshot: Sendable, Codable, Equatable {
    /// The format this build writes and reads (2: with the no-data reason; 4: the wearer's reason says which side is
    /// quiet, #265; 5: the metrics, #315).
    public static let version = 5

    public var v: Int
    /// When the app wrote it (epoch s): the widget's "updated" time, never the reading's.
    public var writtenAt: TimeInterval
    public var data: CardData
    public var config: GraphConfig
    public var unit: GlucoseUnit
    /// Why the app has no value to show (`AppModel.noDataReason`): the widget says it instead of a bare "No readings
    /// yet" (#72). Nil while a value can be shown.
    public var reason: NoDataReason?
    /// The name of the person followed, where the place says it (the iPhone); nil = the glucose is one's own, or the
    /// place says nothing.
    public var name: String?

    public init(
        writtenAt: TimeInterval, data: CardData, config: GraphConfig, unit: GlucoseUnit, reason: NoDataReason? = nil,
        name: String? = nil
    ) {
        self.v = Self.version
        self.writtenAt = writtenAt
        self.data = data
        self.config = config
        self.unit = unit
        self.reason = reason
        self.name = name
    }

    public func encoded() throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        return try encoder.encode(self)
    }

    /// The snapshot in `data`, or nil when it is unreadable or of another version.
    public static func decode(_ data: Data) -> WidgetSnapshot? {
        guard let s = try? JSONDecoder().decode(WidgetSnapshot.self, from: data), s.v == version else { return nil }
        return s
    }
}

extension [GraphReading] {
    /// One each `every` seconds from `from` on, counted back from the newest, which stays: it is the value.
    public func thinned(from: TimeInterval, every: TimeInterval) -> [GraphReading] {
        var kept: [GraphReading] = []
        for r in sorted(by: { $0.t > $1.t }) where r.t >= from || kept.isEmpty {
            if let last = kept.last, last.t - r.t < every - 30 { continue }
            kept.append(r)
        }
        return kept.reversed()
    }
}

extension WidgetSnapshot {
    /// The same card with the readings and the treatments it draws: the last day, or the graph's hours. The longer rings are
    /// counted over all of them first. An iPhone gives a widget 30 MB, and a month of a reading a minute takes more only to be
    /// read; so do years of treatments, which an import brings.
    public func light() -> WidgetSnapshot {
        var s = self
        if s.data.slots == nil { s.data.slots = SlotNumbers.of(data.readings, now: data.now, configs: [config]) }
        let from = data.now - TimeInterval(max(config.hours, 24) + 1) * 3600
        let latest = data.latest
        s.data.readings = data.readings.filter { $0.t >= from || $0 == latest }
        s.data.marks = data.marks.filter { $0.t >= from }
        return s
    }

    /// The same card for a picture that may stand for hours without being drawn again (a Live Activity whose value has
    /// turned old): nothing on it that goes on counting, or that was only true then.
    public func standing() -> WidgetSnapshot {
        var s = self
        s.data.alerts = .none
        s.data.pump = nil
        s.config.lastOn = false
        s.config.sensorTime = false
        s.config.marks = config.marks.withoutTimes()
        return s
    }
}

extension GraphConfig {
    /// For a screen that stays on while nobody looks at it (a watch with the wrist down): the value and the line, no metric
    /// and nothing that was logged.
    public func calm() -> GraphConfig {
        var c = self
        c.metricsShown = 0
        c.lastOn = false
        c.sensorTime = false
        for kind in MarkShow.kinds { for part in MarkShow.parts(kind) { c.marks = c.marks.with(kind, part, false) } }
        return c
    }
}
