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

    /// The pump in use: the one that comes with the glucose (`glucose`: MiniMed's, a followed Sukrara's), the one chosen
    /// (`chosen`, the stored answer), or with none chosen the one that shows (`read`, the hub's source). nil = none, or not
    /// answered. One that brings its own glucose stays in use beside another source's, and doesn't show then (`apart`).
    /// Android's the same.
    public static func inUse(chosen: String, glucose: SourceKind?, read: String?) -> PumpSystem? {
        let speaking = read.flatMap { of(pump: $0) }
        let stored = PumpSystem(rawValue: chosen).flatMap { $0 == .sukrara ? nil : $0 }
        switch glucose {
        case .miniMed: return .miniMed
        case .sukrara where speaking == .sukrara: return .sukrara
        default: return stored ?? speaking
        }
    }

    /// Sukrara can't read it: nothing of it arrives live, its infusion set counts.
    public var unread: Bool { self == .tandem || self == .tandemMobi || self == .other }

    /// Only a phone can read it: its app's notifications, or its broadcast (sources.json `pumps`: an app of the phone).
    public var phoneOnly: Bool { self == .omnipod5 || self == .aaps }

    /// It brings its own glucose and `glucose` comes from elsewhere: Sukrara reads it only as the glucose's source.
    public func apart(_ glucose: SourceKind?) -> Bool { source != nil && source != glucose }
}
