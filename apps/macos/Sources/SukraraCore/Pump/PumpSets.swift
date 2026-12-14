// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// *A new set is* (`pump.setNew`): the same type as last time, or always the default.
public enum SetNew: String, CaseIterable, Sendable, Codable {
    case last, `default`

    public static func of(_ id: String?) -> SetNew { id.flatMap(SetNew.init(rawValue:)) ?? .last }
}

/// The reservoir-jump prompt's first button (`first` in contracts/pump/cases/sets.json).
public enum RefillFirst: String, CaseIterable, Sendable {
    case site, reservoir
}

/// Her set settings (`pump.sets`, `pump.setNew`, `pump.setDefault`, `pump.setOwnDays`): `chosen` = the types she
/// ticked (empty = the maker's first), `default` = "" for her first.
public struct SetConfig: Hashable, Sendable {
    public var chosen: [String]
    public var rule: SetNew
    public var `default`: String
    public var ownDays: Int

    public init(chosen: [String] = [], rule: SetNew = .last, default: String = "", ownDays: Int = 3) {
        self.chosen = chosen
        self.rule = rule
        self.default = `default`
        self.ownDays = ownDays
    }
}

/// A *Set changed* entry as the set's rules read it: `t` epoch s, its type and length (nil = not said).
public struct SiteEntry: Hashable, Sendable {
    public var t: Int64
    public var type: String?
    public var days: Int?
    public var by: PartBy
    public var deleted: Bool

    public init(t: Int64, type: String? = nil, days: Int? = nil, by: PartBy = .person, deleted: Bool = false) {
        self.t = t
        self.type = type
        self.days = days
        self.by = by
        self.deleted = deleted
    }

    /// A site treatment as an entry (`o` follower = a follower's tap); nil for any other kind.
    public init?(_ t: Treatment) {
        guard t.k == .site else { return nil }
        self.init(t: t.t, type: t.st, days: t.sd, by: t.o == .follower ? .follower : .person, deleted: t.del)
    }
}

/// The set's rules (contracts/pump/sets.json, cases/sets.json; docs/50 "The infusion set"): the types Sets I use offers
/// per maker, the type a change records, the set the card counts from, and when to ask *New reservoir: new set too?*.
public enum PumpSets {
    public struct SetType: Hashable, Sendable {
        public let id: String
        public let look: SiteLook
        /// nil = her own length (`pump.setOwnDays`).
        public let days: Int?
    }

    public static let own = "own"

    public static let types: [SetType] = [
        .init(id: "set3", look: .set, days: 3),
        .init(id: "set2", look: .set, days: 2),
        .init(id: "extended", look: .set, days: 7),
        .init(id: "tubeless", look: .set, days: 7),
        .init(id: "pod", look: .pod, days: 3),
        .init(id: "patch", look: .pod, days: 3),
        .init(id: "patch7", look: .pod, days: 7),
        .init(id: own, look: .set, days: nil),
    ]

    /// The maker's types by the model id's prefix, the first match (MiniMed Fit before MiniMed).
    public static let makers: [(model: String, types: [String])] = [
        ("minimed_fit", ["patch7"]),
        ("minimed", ["set3", "extended", "set2"]),
        ("omnipod", ["pod"]),
        ("tandem_mobi", ["set3", "tubeless", "set2"]),
        ("tandem", ["set3", "set2"]),
        ("medtrum", ["patch"]),
        ("accu_chek_solo", ["set3"]),
        ("accu_chek", ["set3", "set2"]),
    ]

    /// 6 h either side of a part the pump reported makes a tap the same change.
    public static let sameChangeS: Int64 = 6 * 3600
    /// A set started from the hour before a refill on went in with it.
    public static let withRefillS: Int64 = 3600
    /// A refill this old is no longer asked about.
    public static let askWithinS: Int64 = 12 * 3600
    /// Units rising this much between two statuses are a refill (a source with no refill event).
    public static let jumpU = 10.0

    public static func type(_ id: String?) -> SetType? { types.first { $0.id == id } }

    /// Sets I use's row: the maker's types, then her own; no maker known: every type.
    public static func offered(model: String?) -> [String] {
        if let model, let maker = makers.first(where: { model.hasPrefix($0.model) }) { return maker.types + [own] }
        return types.map(\.id)
    }

    /// The types she uses: `chosen` (unknown ids dropped, the catalog's order), or with none the maker's first.
    public static func mine(chosen: [String], model: String?) -> [String] {
        let picked = types.map(\.id).filter { chosen.contains($0) }
        return picked.isEmpty ? [offered(model: model)[0]] : picked
    }

    /// A type's length in days (`own` = `ownDays`); nil for an unknown type.
    public static func days(type id: String?, ownDays: Int) -> Int? { type(id).map { $0.days ?? ownDays } }

    /// The type a new change records: her only type; else the rule; her first when nothing fits.
    public static func next(mine: [String], rule: SetNew, default def: String, last: String?) -> String {
        if mine.count == 1 { return mine[0] }
        let fallback = mine.contains(def) ? def : mine[0]
        switch rule {
        case .default: return fallback
        case .last: return last.flatMap { mine.contains($0) ? $0 : nil } ?? fallback
        }
    }

    /// `next` for `config` on a pump of `model`, after the newest of `entries`.
    public static func next(config: SetConfig, model: String?, entries: [SiteEntry]) -> String {
        next(
            mine: mine(chosen: config.chosen, model: model), rule: config.rule, default: config.default,
            last: entries.filter { !$0.deleted }.max { $0.t < $1.t }?.type)
    }

    /// The set the card counts from at `now`: the newest of the source's site `parts` and her `entries`; an entry within
    /// `sameChangeS` of a part the pump reported is that change (the pump's time; her type and length when the entry
    /// says a type). No type: `fallback`; no length: the type's (`ownDays` for her own).
    public static func site(
        parts: [PumpPart], entries: [SiteEntry], now: Int64, fallback: String, ownDays: Int
    ) -> PumpPart? {
        let sites = parts.filter { $0.kind == .site && $0.start <= now }
        let mine = entries.filter { !$0.deleted && $0.t <= now }
        let part = sites.max { $0.start < $1.start }
        let entry = mine.max { $0.t < $1.t }
        func pumpNear(_ t: Int64) -> PumpPart? {
            sites.filter { $0.by == .pump && abs($0.start - t) <= sameChangeS }.max { $0.start < $1.start }
        }
        func entryNear(_ t: Int64) -> SiteEntry? {
            mine.filter { abs($0.t - t) <= sameChangeS }.max { $0.t < $1.t }
        }
        let start: Int64, by: PartBy, said: Said
        if let entry, part.map({ entry.t > $0.start }) ?? true {
            if let p = pumpNear(entry.t) {
                (start, by, said) = (p.start, p.by, merge(p, entry))
            } else {
                (start, by, said) = (entry.t, entry.by, Said(type: entry.type, days: entry.days, look: nil))
            }
        } else if let p = part {
            let e = p.by == .pump ? entryNear(p.start) : nil
            (start, by, said) = (
                p.start, p.by, e.map { merge(p, $0) } ?? Said(type: p.type, days: p.lifeDays, look: p.look)
            )
        } else {
            return nil
        }
        let type = said.type ?? fallback
        let days = said.days ?? days(type: type, ownDays: ownDays) ?? days(type: fallback, ownDays: ownDays) ?? ownDays
        // a type it said gives the look; else the part's own (a pod with no type stays a pod), else the fallback's
        let look = Self.type(said.type)?.look ?? said.look ?? Self.type(type)?.look ?? .set
        return PumpPart(kind: .site, look: look, type: type, lifeDays: days, start: start, by: by)
    }

    private struct Said {
        var type: String?
        var days: Int?
        var look: SiteLook?
    }

    private static func merge(_ p: PumpPart, _ e: SiteEntry) -> Said {
        e.type != nil
            ? Said(type: e.type, days: e.days, look: p.look) : Said(type: p.type, days: p.lifeDays, look: p.look)
    }

    /// Ask *New reservoir: new set too?* about the `refill` (epoch s) at `now`: newer than the one `asked` about, no set
    /// started from the hour before it on (`site` = the set's start), and under 12 h old.
    public static func refillAsk(now: Int64, refill: Int64, site: Int64?, asked: Int64?) -> Bool {
        (asked.map { refill > $0 } ?? true) && (site.map { $0 < refill - withRefillS } ?? true)
            && now - refill < askWithinS
    }

    /// The prompt's first button: *Set changed too* on a set of 3 days or less, or with a day or less `left`.
    public static func first(typeDays: Int?, left: Int?) -> RefillFirst {
        guard let typeDays, let left else { return .site }
        return typeDays <= 3 || left <= 1 ? .site : .reservoir
    }

    /// A source with no refill event: units rising by `jumpU` or more between two statuses.
    public static func jumped(before: Double?, after: Double?) -> Bool {
        guard let before, let after else { return false }
        return after - before >= jumpU
    }
}
