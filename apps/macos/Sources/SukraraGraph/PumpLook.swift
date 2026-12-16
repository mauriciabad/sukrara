// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the insulin and battery badges say (`pump.badgeFormat`, options `pumpBadges`; docs/50 "Badges and parts"): the
/// amount and the time left (units first, the default), the amount, the time left, or both with the time first. A badge
/// with only one of them says that one whatever the format. Android `BadgeFormat`.
public enum BadgeFormat: String, CaseIterable, Sendable, Codable {
    case both, units, time, timeFirst

    /// The badge's text from its `amount` and `time` (either may be missing).
    func text(_ amount: String?, _ time: String?) -> String {
        let parts: [String?] =
            switch self {
            case .both: [amount, time]
            case .units: [amount ?? time]
            case .time: [time ?? amount]
            case .timeFirst: [time, amount]
            }
        return parts.compactMap { $0 }.joined(separator: " · ")
    }

    /// A stored name; unknown = `.both`.
    public init(stored: String) { self = BadgeFormat(rawValue: stored) ?? .both }
}

/// Everything Settings › Pump decides (contracts/settings/settings.json section `pump`; Android `PumpLook`): the shape's
/// body, how the rate counts (automatic corrections, the time counted, *Full at*), what the badges say, her names for
/// the modes, the floor line's icons, the bands and insulin flowing. `GraphConfig.pump` carries it to every card's style
/// and to the pump logic (`params`).
public struct PumpLook: Equatable, Sendable, Codable {
    public var shape: PumpShapeKind = .drop
    /// *Automatic corrections* counted in the rate and her usual (`pump.rateCorrections`).
    public var corrections = true
    /// *Time counted*, minutes (`pump.rateWindow`).
    public var windowMin = 30
    /// *Full at*: a fixed rate (u/h) while `pump.rateFull` is fixed; nil = twice her usual.
    public var fullFixed: Double? = nil
    public var badges: BadgeFormat = .both
    /// Her names for the modes (`pump.modeNames`), by the slot's kind.
    public var modeNames: [OverrideKind: String] = [:]
    /// The floor line's states that show their icon (`pump.lineIcons` off = none).
    public var icons: Set<FloorKind> = PumpLook.icons
    public var bands: Set<FloorKind> = PumpBands.defaults
    public var flow = false
    /// The statuses that show beside the glucose while they last (`pump.statusMetrics`); insulin stopped always does.
    public var statuses = Set(PumpLook.statuses)

    public init() {}

    /// The pump logic's settings: the rate's window, corrections, *Full at*; the day starts at `dayStartMin`.
    public func params(dayStartMin: Int, zone: TimeZone = .current) -> PumpParams {
        PumpParams(
            windowMin: windowMin, corrections: corrections, fixedFull: fullFixed, dayStartMin: dayStartMin, zone: zone)
    }

    /// Every state the floor line marks with an icon (flowing has none).
    public static let icons = Set(FloorKind.allCases).subtracting([.flowing])

    /// The statuses she can show or hide beside the glucose, in the page's order (schema options `pumpMetric`).
    public static let statuses: [OverrideKind] = [
        .paused, .limited, .manual, .less, .bolus, .extended, .more, .sleep,
    ]

    /// `pump.statusMetrics` as kinds; an unknown id is left out.
    public static func statuses(_ text: String) -> Set<OverrideKind> {
        let ids = text.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
        return Set(statuses.filter { ids.contains($0.rawValue) })
    }

    public static func statusesText(_ on: Set<OverrideKind>) -> String {
        statuses.filter(on.contains).map(\.rawValue).joined(separator: ",")
    }

    /// The modes she can rename (schema options `pumpMode`), by their stored id, in order.
    public static let modes: [(id: String, kind: OverrideKind)] = [("less", .less), ("more", .more), ("sleep", .sleep)]

    /// A stored icon / band list (`holding,paused`) as floor kinds; an unknown id is left out.
    public static func kinds(_ text: String) -> Set<FloorKind> {
        Set(text.split(separator: ",").compactMap { FloorKind(rawValue: $0.trimmingCharacters(in: .whitespaces)) })
    }

    /// The floor line's icons in the page's order (schema options `pumpIcon`).
    public static let iconOptions: [FloorKind] = [.holding, .paused, .stopped, .limited, .manual, .less, .more, .sleep]
    /// The bands in the page's order (schema options `pumpBand`; paused stands for stopped too).
    public static let bandOptions: [FloorKind] = [.less, .more, .paused, .limited, .manual, .sleep, .holding]

    /// The icons as stored, in the options' order.
    public static func kindsText(_ kinds: Set<FloorKind>) -> String {
        iconOptions.filter(kinds.contains).map(\.rawValue).joined(separator: ",")
    }

    /// The stored bands (`pump.bands`, options `pumpBand`) as the renderer's: *paused* is the pause's and the pump
    /// stopping's (one switch: both fade and hatch the ranges).
    public static func bands(_ text: String) -> Set<FloorKind> {
        let k = kinds(text)
        return k.contains(.paused) ? k.union([.stopped]) : k.subtracting([.stopped])
    }

    /// The renderer's bands as stored (stopped rides on paused).
    public static func bandsText(_ bands: Set<FloorKind>) -> String {
        bandOptions.filter(bands.contains).map(\.rawValue).joined(separator: ",")
    }

    /// `pump.modeNames` (`{"less":"Gym"}`) as names by kind; blank names and unknown modes are left out.
    public static func modeNames(_ text: String) -> [OverrideKind: String] {
        guard let data = text.data(using: .utf8),
            let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
        else { return [:] }
        var out: [OverrideKind: String] = [:]
        for (id, kind) in modes {
            if let name = (o[id] as? String)?.trimmingCharacters(in: .whitespaces), !name.isEmpty { out[kind] = name }
        }
        return out
    }

    /// Names by kind as stored, in the options' order; "" = none.
    public static func modeNamesText(_ names: [OverrideKind: String]) -> String {
        var o: [String: String] = [:]
        for (id, kind) in modes {
            if let n = names[kind]?.trimmingCharacters(in: .whitespaces), !n.isEmpty { o[id] = n }
        }
        guard !o.isEmpty, let data = try? JSONSerialization.data(withJSONObject: o, options: [.sortedKeys]) else {
            return ""
        }
        return String(decoding: data, as: UTF8.self)
    }

    /// Whether `m` draws any kind's mute line (Settings › Pump's *Mute lines*).
    public static func muteLines(_ m: MarkShow) -> Bool { MarkShow.kinds.contains { m.has($0, MarkShow.line) } }

    /// `m` with every kind's mute line as a pump user's (`pump`: off) or as Sukrara starts them: the pump defaults
    /// (*Do you use an insulin pump?*, the Pump pane's switch). Android `GraphSettings.pumpMarks`.
    public static func marks(_ m: MarkShow, pump: Bool) -> MarkShow {
        MarkShow.kinds.filter { MarkShow.parts($0).contains(MarkShow.line) }.reduce(m) {
            $0.with($1, MarkShow.line, !pump && MarkShow.defaults.has($1, MarkShow.line))
        }
    }
}
