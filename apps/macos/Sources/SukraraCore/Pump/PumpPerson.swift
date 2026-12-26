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
    /// A separate account that follows someone: shown once somebody says it is the person shown (`WhosePump`).
    case account
    /// Import history: your own.
    case `import`
}

/// The answer to *Is this Lucía's pump?* (`PumpPerson`): `same` = it is the pump of the person shown then (`shown`), else
/// someone else's. It holds for that person alone.
public struct WhosePump: Hashable, Codable, Sendable {
    public var shown: String
    public var same: Bool

    public init(shown: String, same: Bool) {
        self.shown = shown
        self.same = same
    }
}

/// Whose glucose shows now, as the pump rule reads it: the person (nil on the Mac, which doesn't ask), where it comes
/// from, the pump id of the Nightscout site read now (nil = none), the id of the person shown (on the Mac the source's own:
/// the wearer's, the account's; nil = it can't tell one person from the next, so nothing said of a pump holds) and the
/// answers given, by pump source id.
public struct PumpGlucose: Hashable, Sendable {
    public var person: Person?
    public var source: SourceKind
    public var site: String?
    public var shown: String?
    public var answers: [String: WhosePump]

    public init(
        person: Person? = nil, source: SourceKind, site: String? = nil, shown: String? = nil,
        answers: [String: WhosePump] = [:]
    ) {
        self.person = person
        self.source = source
        self.site = site
        self.shown = shown
        self.answers = answers
    }
}

extension PumpGlucose {
    /// As the hub is told it with `chosen` as the pump used (`PumpSystem`'s stored answer, "" = not answered): nothing said of an
    /// account's pump counts while another one is chosen, or none. So what the stores replay of it stays hidden too.
    public func heeding(_ chosen: String) -> PumpGlucose {
        guard !chosen.isEmpty, chosen != PumpSystem.medtrum.rawValue else { return self }
        var g = self
        g.answers = answers.filter { PumpPerson.of($0.key) != .account }
        return g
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
        case .import: return glucose.person == .yours
        case .device: return glucose.answers[pump] == nil ? glucose.person == .yours : said(pump, glucose) == true
        case .account: return keyed(pump) && said(pump, glucose) == true
        case nil: return false
        }
    }

    /// What was said of `pump` about the person shown now: theirs (true), someone else's (false); nil = nothing.
    public static func said(_ pump: String, _ glucose: PumpGlucose) -> Bool? {
        guard let a = glucose.answers[pump], !a.shown.isEmpty, a.shown == glucose.shown else { return nil }
        return a.same
    }

    /// Whether Sukrara asks whose pump source `pump` is (sources.json `pumpKeying` `asks`): an account's until someone
    /// answers for the person shown; a pump app's of the phone only when it was said to be another person's than its
    /// owner's and somebody else shows now. It stays hidden meanwhile.
    public static func asks(_ pump: String, _ glucose: PumpGlucose?) -> Bool {
        guard let glucose, glucose.shown != nil, said(pump, glucose) == nil else { return false }
        switch of(pump) {
        case .account: return keyed(pump)
        case .device: return glucose.answers[pump] != nil
        default: return false
        }
    }

    /// `answers` once somebody says pump source `pump` is the one's shown (`same`) or someone else's. A pump app of the
    /// phone that is its owner's keeps no answer: that is what it is until somebody says otherwise.
    public static func answered(
        _ answers: [String: WhosePump], _ pump: String, person: Person?, shown: String, same: Bool
    ) -> [String: WhosePump] {
        var answers = answers
        let usual = of(pump) == .device && same == (person == .yours)
        answers[pump] = usual ? nil : WhosePump(shown: shown, same: same)
        return answers
    }

    /// A source id that names what it reads (`medtrum:1a2b3c4d`): the bare id could be anyone's.
    private static func keyed(_ pump: String) -> Bool { pump.contains(":") && !pump.hasSuffix(":") }

    /// Source `base`'s id for what it reads (`what`: a site's root, an account and whom it follows): one per person, so
    /// another's rows never mix into this one's. `base:` + FNV-1a 32 of `what`, hex.
    public static func id(_ base: String, _ what: String) -> String {
        var h: UInt32 = 0x811c_9dc5
        for b in what.utf8 {
            h ^= UInt32(b)
            h = h &* 0x0100_0193
        }
        let hex = String(h, radix: 16)
        return base + ":" + String(repeating: "0", count: 8 - hex.count) + hex
    }

    /// Whether a follower takes the wearer's pump of source `src` (sources.json `relayed`): an account's only by the id
    /// that says the wearer answered for it (an older version shares the bare one, unasked).
    public static func relayed(_ src: String) -> Bool { of(src) != .account || keyed(src) }
}
