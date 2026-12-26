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

    /// The same card as one place shows it: what was chosen there, over the app's settings.
    public func with(_ place: PlaceOverrides) -> WidgetSnapshot {
        var s = self
        s.config.hours = place.hours ?? config.hours
        s.config.metricsShown = place.slots ?? config.metricsShown
        s.config.ringRange = place.ringRange ?? config.ringRange
        s.config.side = place.side ?? config.side
        s.config.sensorTime = place.sensor ?? config.sensorTime
        return s
    }

    /// The same card for a glance from the driver's seat or from the bed (CarPlay, StandBy, the Live Activity where it is small):
    /// the value, its arrow, its time, the graph's line and two metrics at most. What can't be read from there, or acted on
    /// while driving, isn't on it: as on Android Auto's cover (`GlucoseCover.style`). The range's word stays: at night StandBy
    /// is all red.
    public func atAGlance() -> WidgetSnapshot {
        var s = self
        s.data.marks = []
        s.data.alerts = .none
        s.config.metricsShown = min(config.metricsShown, 2)
        s.config.lines = []
        (s.config.side, s.config.sensorTime, s.config.lastOn, s.config.ringMarks) = (false, false, false, false)
        (s.config.iobGraph, s.config.pumpLine) = (false, false)
        (s.config.setTime, s.config.reservoir, s.config.battery) = (false, false, false)
        return s
    }

    /// The same card for a graph with only a thumb's width beside the value (the Lock Screen's wide widget): the line alone, for
    /// treatments lay over each other there and the % column took a fifth of it.
    public func besideValue() -> WidgetSnapshot {
        var s = self
        s.data.marks = []
        (s.config.side, s.config.sensorTime) = (false, false)
        return s
    }

    /// The same card without its rings while there is no value: on a small one the words that say so, beside a ring, were too
    /// small to read. `data` = the card's at that moment.
    public func ringless(if isSmall: Bool, at data: CardData) -> WidgetSnapshot {
        guard isSmall, !GlucoseCard.face(data, unit: unit, surface: .widgetValue).shown else { return self }
        var s = self
        s.config.metricsShown = 0
        return s
    }

    /// What one line of plain text says at `date` (`GlanceLine`).
    public func line(at date: Date) -> GlanceLine { GlanceLine(data(at: date), unit: unit) }
}

/// The glucose where a place takes one line of plain text and nothing can be struck through (the iPhone's line over the
/// clock): an old value says that it was. `at` = the reading's time, which goes with every value.
public enum GlanceLine: Equatable, Sendable {
    case now(value: String, arrow: String?, at: Date)
    case was(value: String, at: Date)
    /// `since` nil: none ever came.
    case noReading(since: Date?)
    case warmingUp, ended

    init(_ data: CardData, unit: GlucoseUnit) {
        let look = GlucoseCard.face(data, unit: unit, surface: .widgetValue)
        let at = data.latest.map { Date(timeIntervalSince1970: $0.t) }
        switch look.state {
        case .value:
            guard let value = look.text, let at else { self = .noReading(since: at); return }
            self = look.strike ? .was(value: value, at: at) : .now(value: value, arrow: look.arrowText, at: at)
        case .noReadings: self = .noReading(since: at)
        case .none: self = .noReading(since: nil)
        case .warmingUp: self = .warmingUp
        case .ended: self = .ended
        }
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
