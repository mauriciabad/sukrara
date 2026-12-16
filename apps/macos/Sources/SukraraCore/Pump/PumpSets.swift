// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// The reservoir-jump prompt's first button (`first` in contracts/pump/cases/sets.json).
public enum RefillFirst: String, CaseIterable, Sendable {
    case site, reservoir
}

/// How a set sits on the body, in the lists' words (contracts/pump/sets.json `kind`); `look` = its badge on the card.
public enum SetKind: String, CaseIterable, Sendable {
    case straight, angled
    /// A steel needle that stays in.
    case steel
    /// A 12 cm tube, for a Mobi worn on the body.
    case short
    /// A patch pump beside its set (Kaleido).
    case shortPatch
    /// No tube: the pump clips onto it and stays.
    case tubeless
    /// No tube, thrown away whole.
    case pod
    /// No tube, a part of it is used again.
    case patch

    public var look: SiteLook { self == .pod || self == .patch ? .pod : .set }
}

/// `ended`: no longer sold, only the search finds it; `upcoming`: announced, in no list.
public enum SetStatus: String, CaseIterable, Sendable {
    case current, ended, upcoming
}

/// A set of the catalogue (`SetCatalog`): `days` as its maker says, `look` = its drawing, `pumps` = the model ids it fits.
public struct CatalogSet: Hashable, Sendable, Identifiable {
    public let id: String
    public let brand: String
    public let name: String
    public let days: Int
    public let kind: SetKind
    public let look: String
    public let pumps: [String]
    public let status: SetStatus

    public init(
        id: String, brand: String, name: String, days: Int, kind: SetKind, look: String, pumps: [String],
        status: SetStatus
    ) {
        self.id = id
        self.brand = brand
        self.name = name
        self.days = days
        self.kind = kind
        self.look = look
        self.pumps = pumps
        self.status = status
    }
}

/// A set she uses (*My infusion sets*, `pump.sets`): `id` = the catalogue's, or a custom one's (`own-…`), what a *Set
/// changed* entry keeps as its `st`; `days` it lasts her. `name` and `look` only for a custom one.
public struct MySet: Hashable, Sendable, Codable, Identifiable {
    public var id: String
    public var days: Int
    public var name: String?
    public var look: String?

    public init(id: String, days: Int, name: String? = nil, look: String? = nil) {
        self.id = id
        self.days = days
        self.name = name
        self.look = look
    }
}

/// Her set settings: `sets` in her order; empty = none added yet.
public struct SetConfig: Hashable, Sendable {
    public var sets: [MySet]

    public init(_ sets: [MySet] = []) { self.sets = sets }

    /// A custom set's name, at most.
    public static let nameMax = 40

    /// `pump.sets` as stored. What isn't a set is left out, one by one: an id nobody knows, a custom one without a name,
    /// the same one twice.
    public init(json: String) {
        struct Wire: Decodable {
            var id: String
            var days: Int?
            var name: String?
            var look: String?
        }
        let wire = (try? JSONDecoder().decode([Wire].self, from: Data(json.utf8))) ?? []
        var seen = Set<String>()
        sets = wire.compactMap { w in
            let known = PumpSets.set(w.id)
            let range = Int(SettingsSpec.setDays.min)...Int(SettingsSpec.setDays.max)
            guard let days = w.days.flatMap({ range.contains($0) ? $0 : nil }) ?? known?.days else { return nil }
            if let known { return MySet(id: known.id, days: days) }
            let name = String((w.name ?? "").trimmingCharacters(in: .whitespacesAndNewlines).prefix(Self.nameMax))
            guard !name.isEmpty, PumpSets.isCustom(w.id) else { return nil }
            let look = w.look.flatMap { SetCatalog.customLooks.contains($0) ? $0 : nil }
            return MySet(id: w.id, days: days, name: name, look: look ?? SetCatalog.customLooks[0])
        }.filter { seen.insert($0.id).inserted }
    }

    /// What `pump.sets` keeps ("" = none).
    public var json: String {
        guard !sets.isEmpty, let data = try? JSONEncoder().encode(sets) else { return "" }
        return String(decoding: data, as: UTF8.self)
    }
}

/// What a new set change records for her now: the `sets` to pick from (hers; with none, the ones the log says, newest
/// first) and the one it starts with, `next` (nil = no set known: the change has no length).
public struct SetChoice: Hashable, Sendable {
    public var sets: [MySet]
    public var next: String?

    public init(sets: [MySet] = [], next: String? = nil) {
        self.sets = sets
        self.next = next
    }

    /// The length a change of `type` records; nil = not known.
    public func days(_ type: String?) -> Int? { sets.first { $0.id == type }?.days ?? PumpSets.set(type)?.days }
}

/// What the quick actions window's switch calls the set: *Set*, *Pod* or *Patch* (`PumpSets.word`).
public enum SetWord: String, CaseIterable, Sendable {
    case set, pod, patch
}

/// The quick actions window's two sides (docs/FEATURES.md "Treatments").
public enum QuickSide: String, CaseIterable, Sendable {
    case treatment, set
}

/// A *Set changed* entry as the set's rules read it: `t` epoch s, its type and length (nil = not said), `logged` = when
/// its version was written (epoch s; 0 = not said).
public struct SiteEntry: Hashable, Sendable {
    public var t: Int64
    public var type: String?
    public var days: Int?
    public var by: PartBy
    public var deleted: Bool
    public var logged: Int64

    public init(
        t: Int64, type: String? = nil, days: Int? = nil, by: PartBy = .person, deleted: Bool = false, logged: Int64 = 0
    ) {
        self.t = t
        self.type = type
        self.days = days
        self.by = by
        self.deleted = deleted
        self.logged = logged
    }

    /// A site treatment as an entry (`o` follower = a follower's tap); nil for any other kind.
    public init?(_ t: Treatment) {
        guard t.k == .site else { return nil }
        self.init(
            t: t.t, type: t.st, days: t.sd, by: t.o == .follower ? .follower : .person, deleted: t.del,
            logged: t.u / 1000)
    }
}

/// The set's rules (contracts/pump/sets.json, cases/sets.json; docs/50 "The infusion set"): the catalogue, the set a
/// change records, the set the card counts from, and when to ask *New reservoir: new set too?*.
public enum PumpSets {
    /// A custom set's id starts with it; the rest tells her custom sets apart.
    public static let own = "own"

    /// 6 h either side of a part the pump reported makes a tap the same change.
    public static let sameChangeS: Int64 = 6 * 3600
    /// A set started from the hour before a refill on went in with it.
    public static let withRefillS: Int64 = 3600
    /// A refill this old is no longer asked about.
    public static let askWithinS: Int64 = 12 * 3600
    /// Units rising this much between two statuses are a refill (a source with no refill event).
    public static let jumpU = 10.0

    private static let byId = Dictionary(uniqueKeysWithValues: SetCatalog.sets.map { ($0.id, $0) })

    /// The catalogue's set; nil for a custom one or an id this version doesn't know.
    public static func set(_ id: String?) -> CatalogSet? { id.flatMap { byId[$0] } }

    public static func isCustom(_ id: String) -> Bool { id == own || id.hasPrefix(own + "-") }

    /// A new custom set's id (contracts/treatments SPEC `st`): it says nothing of the set, and no two are the same.
    public static func newCustomId() -> String { "\(own)-\(UUID().uuidString.lowercased().prefix(8))" }

    /// The sets on sale for a pump of `model`, a model id or a family's (`omnipod`: a source that can't tell which); none
    /// = the pump isn't known.
    public static func forPump(model: String?) -> [CatalogSet] {
        guard let model else { return [] }
        return SetCatalog.sets.filter { s in
            s.status == .current && s.pumps.contains { $0 == model || $0.hasPrefix(model + "_") }
        }
    }

    /// The one set a pump of `model` can have (an Omnipod 5: its pod); nil = several, or not known.
    public static func only(model: String?) -> CatalogSet? {
        let sets = forPump(model: model)
        return sets.count == 1 ? sets[0] : nil
    }

    /// The sets on sale that aren't `forPump`'s, by brand in the catalogue's order (*Other brands*).
    public static func brands(model: String?) -> [(brand: String, sets: [CatalogSet])] {
        let hers = Set(forPump(model: model))
        var out: [(brand: String, sets: [CatalogSet])] = []
        for s in SetCatalog.sets where s.status == .current && !hers.contains(s) {
            if let i = out.firstIndex(where: { $0.brand == s.brand }) {
                out[i].sets.append(s)
            } else {
                out.append((s.brand, [s]))
            }
        }
        return out
    }

    /// The search: every word of `text` in a set's brand or name ("quickset" finds *Quick-set*); ended ones last.
    public static func search(_ text: String) -> [CatalogSet] {
        func squash(_ s: String) -> String { String(s.lowercased().filter { $0.isLetter || $0.isNumber }) }
        let words = text.split(separator: " ").map { squash(String($0)) }.filter { !$0.isEmpty }
        guard !words.isEmpty else { return [] }
        let found = SetCatalog.sets.filter { s in
            let names = squash(s.brand) + " " + squash(s.name)
            return s.status != .upcoming && words.allSatisfy(names.contains)
        }
        return found.filter { $0.status == .current } + found.filter { $0.status == .ended }
    }

    /// The badge's icon for a set `id`, a custom one by its drawing (`MySet.look`); nil = an id nobody knows here.
    public static func look(_ id: String?, config: SetConfig = SetConfig()) -> SiteLook? {
        if let set = set(id) { return set.kind.look }
        guard let drawing = config.sets.first(where: { $0.id == id })?.look else { return nil }
        return SetCatalog.sets.first { $0.look == drawing }?.kind.look
    }

    /// The sets her log says, newest first, each with the days it had last.
    private static func logged(_ entries: [SiteEntry]) -> [MySet] {
        var seen = Set<String>()
        return entries.filter { !$0.deleted }.sorted { $0.t > $1.t }.compactMap { e in
            guard let type = e.type, let days = e.days, seen.insert(type).inserted else { return nil }
            return MySet(id: type, days: days)
        }
    }

    /// What a change records now for `config`, after `entries`: the set used last if it's one of them, else the first.
    public static func choice(config: SetConfig, entries: [SiteEntry]) -> SetChoice {
        let sets = config.sets.isEmpty ? logged(entries) : config.sets
        let last = entries.filter { !$0.deleted }.max { $0.t < $1.t }?.type
        return SetChoice(sets: sets, next: (sets.first { $0.id == last } ?? sets.first)?.id)
    }

    /// The set the card counts from at `now`: the newest of the source's site `parts` and her `entries`; an entry within
    /// `sameChangeS` of a part the pump reported is that change (the pump's time; her type and length when the entry
    /// says a type). Who says no type has the one a change would record now (`choice`), if it is of the part's look. Its
    /// days: the entry's own; a part's are hers for that set, else the part's, else the last ones logged or the maker's.
    /// No type and no days: nothing to count to (`PumpPart.lifeDays` nil).
    public static func site(
        parts: [PumpPart], entries: [SiteEntry], now: Int64, config: SetConfig = SetConfig()
    ) -> PumpPart? {
        let sites = parts.filter { $0.kind == .site && $0.start <= now }
        let mine = entries.filter { !$0.deleted && $0.t <= now }
        let part = sites.max { $0.start < $1.start }
        let entry = mine.max { $0.t < $1.t }
        func same(_ t: Int64) -> PumpPart? {
            sites.filter { $0.by == .pump && abs($0.start - t) <= sameChangeS }.max { $0.start < $1.start }
                ?? sites.first { $0.start == t }
        }
        func entryNear(_ t: Int64) -> SiteEntry? {
            mine.filter { abs($0.t - t) <= sameChangeS }.max { $0.t < $1.t }
        }
        let p: PumpPart?, e: SiteEntry?
        if let entry, part.map({ entry.t >= $0.start }) ?? true {
            (p, e) = (same(entry.t), entry)
        } else if let part {
            (p, e) = (part, part.by == .pump ? entryNear(part.start) : nil)
        } else {
            return nil
        }
        let choice = choice(config: config, entries: mine)
        let said = e?.type ?? p?.type
        let type = said ?? guess(p?.look, choice, config)
        let hers = config.sets.first { $0.id == type }?.days
        let partDays = e?.type == nil ? p?.lifeDays : nil
        let days = e?.days ?? hers ?? partDays ?? type.flatMap { choice.days($0) }
        // a pod that names no type keeps its look
        let look = look(said, config: config) ?? p?.look ?? look(type, config: config) ?? .set
        guard let start = p?.start ?? e?.t, let by = p?.by ?? e?.by else { return nil }
        return PumpPart(kind: .site, look: look, type: type, lifeDays: days, start: start, by: by)
    }

    /// The set that went in when nobody said which: the next one of `choice`, of the `look` the pump said.
    private static func guess(_ look: SiteLook?, _ choice: SetChoice, _ config: SetConfig) -> String? {
        ([choice.next].compactMap { $0 } + choice.sets.map(\.id)).first {
            look == nil || Self.look($0, config: config) == look
        }
    }

    /// `parts` as a follower gets them: the set she wears now with the type and days her own settings gave it (`site`),
    /// because a follower's device doesn't have them. Every device then counts to the same day.
    public static func told(
        parts: [PumpPart], entries: [SiteEntry], now: Int64, config: SetConfig
    ) -> [PumpPart] {
        guard let worn = site(parts: parts, entries: entries, now: now, config: config) else { return parts }
        return parts.map { $0.kind == .site && $0.start == worn.start && $0.by == worn.by ? worn : $0 }
    }

    /// Ask *New reservoir: new set too?* about the `refill` (epoch s) at `now`: newer than the one `asked` about, no set
    /// started from the hour before it on (`site` = the set's start), and under 12 h old.
    public static func refillAsk(now: Int64, refill: Int64, site: Int64?, asked: Int64?) -> Bool {
        (asked.map { refill > $0 } ?? true) && (site.map { $0 < refill - withRefillS } ?? true)
            && now - refill < askWithinS
    }

    /// Which of `entries` the quick actions window's *Set* side corrects at `now` instead of logging a second change by
    /// mistake: the newest one that went in by now, under `sameChangeS` after it went in or was logged; nil = a new one.
    public static func correct(_ entries: [SiteEntry], now: Int64) -> Int? {
        guard
            let i = entries.indices.filter({ !entries[$0].deleted && entries[$0].t <= now })
                .max(by: { entries[$0].t < entries[$1].t })
        else { return nil }
        return now - max(entries[i].t, entries[i].logged) < sameChangeS ? i : nil
    }

    /// The side the window opens on: *Set* only for a new reservoir nobody answered about (`refill`), with no change to
    /// correct, glucose not `low`, no alert `ringing`, and not opened for a `treatment`. A due set never opens it.
    public static func opens(refill: Bool, correcting: Bool, low: Bool, ringing: Bool, treatment: Bool) -> QuickSide {
        refill && !correcting && !low && !ringing && !treatment ? .set : .treatment
    }

    /// What the switch calls the set: by the pump's `model`, else by the `look` of what is on.
    public static func word(model: String?, look: SiteLook?) -> SetWord {
        guard let model else { return look == .pod ? .pod : .set }
        if model.hasPrefix("omnipod") { return .pod }
        return model.hasPrefix("medtrum") || model.hasPrefix("minimed_fit") ? .patch : .set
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
