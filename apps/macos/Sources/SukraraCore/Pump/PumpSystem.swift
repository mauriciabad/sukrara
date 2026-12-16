// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// How a pump's glucose arrives (contracts/sources/sources.json `pumpSystems` `glucose`).
public enum PumpWith: String, Sendable {
    /// With the pump: one source brings both.
    case with
    /// On its own way: another source, chosen apart.
    case separate
}

/// A pump as a person chooses it (schema `source.pump`; contracts/sources/sources.json `pumpSystems`, in the lists' order;
/// Android's the same): what it does to the glucose, the source that brings both, the pump sources it feeds.
public enum PumpSystem: String, CaseIterable, Sendable {
    case miniMed, nightscout, sukrara, omnipod5, aaps, medtrum, tandem, tandemMobi, other

    /// The stored answer *No pump* (nil = not answered).
    public static let none = "none"

    public var glucose: PumpWith {
        switch self {
        case .miniMed, .nightscout, .sukrara: .with
        case .omnipod5, .aaps, .medtrum, .tandem, .tandemMobi, .other: .separate
        }
    }

    /// The glucose source that brings this pump too; nil = the glucose comes separately.
    public var source: SourceKind? {
        switch self {
        case .miniMed: .miniMed
        case .nightscout: .nightscout
        case .sukrara: .sukrara
        default: nil
        }
    }

    /// The pump sources that are this system's (`PumpPerson`'s ids, before the `:`).
    public var pumps: [String] {
        switch self {
        case .miniMed: ["minimed", "carelink"]
        case .nightscout: ["nightscout"]
        case .sukrara: ["sukrara"]
        case .omnipod5: ["omnipod5"]
        case .aaps: ["aaps"]
        case .medtrum: ["medtrum"]
        case .tandem, .tandemMobi: ["tandem-source"]
        case .other: ["tidepool"]
        }
    }

    /// The system pump source `pump` belongs to.
    public static func of(pump: String) -> PumpSystem? {
        let base = String(pump.prefix { $0 != ":" })
        return allCases.first { $0.pumps.contains(base) }
    }
}
