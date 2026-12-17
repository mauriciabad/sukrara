// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the reservoir's or the battery's time left says (`pump.reservoirFormat`, `pump.batteryFormat`, options
/// `pumpBadges`; docs/50 "Badges and parts"): the amount and the time left (the amount first, the default), both with the
/// time first, the amount, or the time left. One with only one of them says that one whatever the format. Android
/// `BadgeFormat`.
public enum BadgeFormat: String, CaseIterable, Sendable, Codable {
    case both, timeFirst, units, time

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

/// Everything the pump's settings decide (contracts/settings/settings.json `pump.*`; Android `PumpLook`): the shape's
/// body, how the rate counts (automatic corrections, the time averaged), its scale, what the reservoir's and the battery's
/// time left say, her names for the modes, the statuses on the line and which of them shade the graph. `GraphConfig.pump`
/// carries it to every card's style and to the pump logic (`params`).
public struct PumpLook: Equatable, Sendable, Codable {
    public var shape: PumpShapeKind = .drop
    /// *Automatic corrections* counted in the rate and her usual (`pump.rateCorrections`).
    public var corrections = true
    /// *Time averaged*, minutes (`pump.rateWindow`).
    public var windowMin = 30
    /// *Scale*: what the darkest colour and the longest tip mean (`pump.scaleAuto` and its six values).
    public var scale = PumpScale()
    /// What the reservoir's and the battery's time left say (`pump.reservoirFormat`, `pump.batteryFormat`).
    public var reservoir: BadgeFormat = .both
    public var battery: BadgeFormat = .both
    /// Her names for the modes (`pump.modeNames`), by the slot's kind.
    public var modeNames: [OverrideKind: String] = [:]
    /// The statuses on the pump status line (`pump.lineKinds`); insulin stopped always is.
    public var line: Set<FloorKind> = PumpLook.lineDefaults
    /// Those that also shade the graph while they're on the line (`pump.bands`); insulin stopped always does.
    public var bands: Set<FloorKind> = PumpBands.defaults
    /// The statuses that show beside the glucose while they last (`pump.statusMetrics`); insulin stopped always does.
    public var statuses = Set(PumpLook.statuses)

    public init() {}

    /// The pump logic's settings: the rate's window, corrections, the scale; the day starts at `dayStartMin`.
    public func params(dayStartMin: Int, zone: TimeZone = .current) -> PumpParams {
        PumpParams(
            windowMin: windowMin, corrections: corrections, scale: scale, dayStartMin: dayStartMin, zone: zone)
    }

    /// The line's statuses in the page's order (schema options `pumpLine`).
    public static let lineOptions: [FloorKind] = [.paused, .limited, .manual, .less, .more, .sleep, .holding]
    /// The line as it starts: all but *Basal at 0*, which an automatic pump does all day.
    public static let lineDefaults = Set(lineOptions).subtracting([.holding]).union([.stopped])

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

    /// A stored list (`holding,paused`) as the line's kinds, insulin stopped always among them; an unknown id is left out.
    public static func kinds(_ text: String) -> Set<FloorKind> {
        let ids = text.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }
        return Set(lineOptions.filter { ids.contains($0.rawValue) }).union([.stopped])
    }

    /// The bands as stored (schema options `pumpBand`).
    public static let bandOptions: [FloorKind] = [.less, .more, .paused, .limited, .manual, .sleep, .holding]

    /// The line's kinds as stored, in the options' order (insulin stopped isn't stored).
    public static func kindsText(_ kinds: Set<FloorKind>) -> String {
        lineOptions.filter(kinds.contains).map(\.rawValue).joined(separator: ",")
    }

    /// The renderer's bands as stored.
    public static func bandsText(_ bands: Set<FloorKind>) -> String {
        bandOptions.filter(bands.contains).map(\.rawValue).joined(separator: ",")
    }

    /// Whether `text` can be a mode's name: it has a letter. "120" or "5.5" beside the glucose reads as a glucose, a goal or
    /// insulin (Android's `PumpLook.isModeName`).
    public static func isModeName(_ text: String) -> Bool { text.contains(where: \.isLetter) }

    /// `pump.modeNames` (`{"less":"Gym"}`) as names by kind; what is no name (`isModeName`) and unknown modes are left out.
    public static func modeNames(_ text: String) -> [OverrideKind: String] {
        guard let data = text.data(using: .utf8),
            let o = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any]
        else { return [:] }
        var out: [OverrideKind: String] = [:]
        for (id, kind) in modes {
            if let name = (o[id] as? String)?.trimmingCharacters(in: .whitespaces), isModeName(name) {
                out[kind] = name
            }
        }
        return out
    }

    /// Names by kind as stored, in the options' order; "" = none.
    public static func modeNamesText(_ names: [OverrideKind: String]) -> String {
        var o: [String: String] = [:]
        for (id, kind) in modes {
            if let n = names[kind]?.trimmingCharacters(in: .whitespaces), isModeName(n) { o[id] = n }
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
