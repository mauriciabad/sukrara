// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What says whose pump a pump source reads (contracts/sources/sources.json `pumps` `of`; Android's the same).
public enum PumpOf: String, CaseIterable, Sendable {
    /// It comes with the glucose source (the same account, site or stream): the same person's.
    case source
    /// An app on the phone: the person's whose phone it is.
    case device
    /// A separate account that follows someone: whether that is the person shown isn't known.
    case account
    /// Import history: your own.
    case `import`
}

/// Whose glucose shows now, as the pump rule reads it: the person (nil on the Mac, which doesn't ask), where it comes
/// from, and the pump id of the Nightscout site read now (nil = none).
public struct PumpGlucose: Hashable, Sendable {
    public var person: Person?
    public var source: SourceKind
    public var site: String?

    public init(person: Person? = nil, source: SourceKind, site: String? = nil) {
        self.person = person
        self.source = source
        self.site = site
    }
}

/// THE rule of whose pump shows (contracts/sources/sources.json `pumps`, `pumpKeying`; Android's the same): people act
/// on active insulin, so a pump shows only when it is known to be the person's whose glucose shows. Not known = not
/// shown. `PumpHub.state` asks it for every source, so no surface can show or alert on another person's.
public enum PumpPerson {
    private static let nightscout = "nightscout"
    /// The followed wearer's pump.
    public static let followed = "sukrara"
    private static let sources: [String: SourceKind] = [
        "minimed": .miniMed, nightscout: .nightscout, followed: .sukrara,
    ]
    private static let others: [String: PumpOf] = [
        "aaps": .device, "omnipod5": .device, "medtrum": .account, "tidepool": .import, "tandem-source": .import,
        "carelink": .import,
    ]

    private static func base(_ pump: String) -> String { String(pump.prefix { $0 != ":" }) }

    /// What says whose pump source `pump` reads; nil = an id the rule doesn't know (never shown).
    public static func of(_ pump: String) -> PumpOf? { sources[base(pump)] != nil ? .source : others[base(pump)] }

    /// The glucose source pump source `pump` comes with; nil = none.
    public static func source(_ pump: String) -> SourceKind? { sources[base(pump)] }

    /// Whether pump source `pump` is known to be the person's whose glucose shows (nil = nobody's).
    public static func shows(_ pump: String, _ glucose: PumpGlucose?) -> Bool {
        guard let glucose else { return false }
        switch of(pump) {
        case .source: return source(pump) == glucose.source && (base(pump) != nightscout || pump == glucose.site)
        case .device, .import: return glucose.person == .yours
        case .account, nil: return false
        }
    }

    /// Whether a follower takes the wearer's pump of source `src` (sources.json `relayed`).
    public static func relayed(_ src: String) -> Bool { of(src) != .account }
}
