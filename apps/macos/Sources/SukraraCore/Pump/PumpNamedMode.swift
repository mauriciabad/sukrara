// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A mode of one of the pumps Sukrara reads, by the pump's own name (contracts/pump/words.json `modes`; Android
/// `PumpModes`). A name the person gives belongs to the `kind` (`pump.modeNames`), so it stays when another pump comes.
public enum PumpNamedMode: String, CaseIterable, Sendable {
    case tempTarget = "temp_target"
    case activity, exercise, hypo
    case eatingSoon = "eating_soon"
    case sleep

    /// AAPS's modes are AAPS's, whatever pump it drives.
    static let aaps = "aaps"

    public var kind: OverrideKind {
        switch self {
        case .tempTarget, .activity, .exercise, .hypo: .less
        case .eatingSoon: .more
        case .sleep: .sleep
        }
    }

    /// The models (or their family's start) and sources that have it.
    public var on: [String] {
        switch self {
        case .tempTarget: ["minimed_780g"]
        case .activity: ["omnipod_5", Self.aaps]
        case .exercise, .sleep: ["tandem"]
        case .hypo, .eatingSoon: [Self.aaps]
        }
    }

    /// The modes of the pump `source` reads, a `model` when it says it; empty = not known (its modes' names arrive).
    public static func of(_ source: PumpSourceInfo, model: String?) -> [PumpNamedMode] {
        if reads(aaps: source) { return allCases.filter { $0.on.contains(aaps) } }
        return allCases.filter { m in m.on.contains { $0 != aaps && model?.hasPrefix($0) == true } }
    }

    /// `source` reads AAPS: its broadcast, or a site it feeds.
    public static func reads(aaps source: PumpSourceInfo) -> Bool {
        source.id == Self.aaps || source.system == Self.aaps
    }

    /// The kinds a name can be given to, in the page's order.
    public static let kinds: [OverrideKind] = [.less, .more, .sleep]

    /// What source `id` can say is left of (words.json `sources[].parts`); every part when the table doesn't say.
    public static func parts(_ id: String) -> Set<PartKind> { id == "omnipod5" ? [] : Set(PartKind.allCases) }
}
