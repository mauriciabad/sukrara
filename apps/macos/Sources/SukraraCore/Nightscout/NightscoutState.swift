// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// This Mac's treatment log with a Nightscout site (`state.json` in the site's folder, `KeptHistory`): this install's name
/// there, every entry (tombstones included) and the ledger of what came from the site and what went up. Another site has a
/// folder of its own (two people's treatments never mix).
public struct NightscoutState: Codable, Equatable, Sendable {
    public static let formatVersion = 1

    public var v: Int
    /// The site root this log belongs to (`NightscoutSite.root`).
    public var site: String
    /// This install's name on the site (`Sukrara-<6 hex>`), made once per site.
    public var device: String
    /// Every entry by id, tombstones included.
    public var entries: [String: Treatment]
    public var ledger: NightscoutTreatments.Ledger
    /// The sensor the site's newest Sensor Start / Sensor Change started (nil = none known).
    public var sensor: NightscoutSensorLife.Life?
    /// The automatic history fill's memory (#299; nil = none yet).
    public var fill: FillMemory?
    /// The person's site moved here (`NightscoutSource.move`) and hasn't been read yet: `arrive` comes first.
    public var moved: Bool?
    /// Entries of the address before that the site doesn't have: they stay here, neither sent nor deleted.
    public var kept: Set<String>?
    /// Entries from before the day that the new address's first answer spoke for (this Mac's clock can have been ahead): a later
    /// answer says what that address has of them (`arrive`). Most are only old, and wait here for good.
    public var unsettled: Set<String>?
    /// The document (`_id`) of each of the last entries, by the address that showed it (`saw`): how one tells a copy.
    public var documents: [String: [String: String]]?
    /// Who deleted each of this Mac's entries: the person here, which goes to every address, or a site, which counts there only.
    /// Kept as long as the entry: a deletion must hold at any later address, whatever the clock says or said.
    public var deletions: [String: Deletion]?
    /// The versions of this Mac's entries that a newer one replaced, kept as long: a copy of the site made earlier has them.
    public var past: [String: [Treatment]]?

    /// The deletion that left the tombstone of `u` here.
    public struct Deletion: Codable, Equatable, Sendable {
        /// The site it was deleted on (nil = the person deleted it on this Mac).
        public var site: String?
        public var u: Int64
    }

    public init(
        site: String, device: String = NightscoutTreatments.newDevice(), entries: [String: Treatment] = [:],
        ledger: NightscoutTreatments.Ledger = .init()
    ) {
        v = Self.formatVersion
        self.site = site
        self.device = device
        self.entries = entries
        self.ledger = ledger
    }

    /// The person's site has another address now, `site`: this log goes on there, everything it has is read back once, and its
    /// first read settles what it knows of each entry (`arrive`).
    ///
    /// `there`: this Mac's own log of that address, when it read it before (*Someone Else* first, then *Same Person*). The
    /// two become one, each entry still what it was: what either took from a site is never this Mac's to send, so no
    /// insulin or carbs go up a second time.
    public mutating func move(to site: String, joining there: NightscoutState? = nil) {
        self.site = site
        fill = nil
        moved = true
        guard let there else { return }
        device = there.device
        // what went up there, that address has; the rest went up elsewhere
        ledger.pushed.merge(there.ledger.pushed) { $1 }
        join(there)
    }

    /// The first read (`site`, its documents) of the address the person's site moved to, at `ms`. It may be the same database,
    /// a copy of it (whole or in part, older, still being made), a new site, or by mistake another person's.
    ///
    /// A read speaks for every entry from its `window`'s start on, later ones too (it has no end), and for any other that it
    /// shows. Each entry is settled once, by the first read that speaks for it (`unsettled`).
    ///
    /// What the person did on this Mac goes there. What someone did on a site counts on that site. A dose is taken for deleted
    /// there only when that is certain (`deletedThere`): in doubt it stays, since one too many can be seen and deleted, and one
    /// missing can't.
    /// - Another app's entry that it lacks stays here (`kept`).
    /// - One of this Mac's that it lacks goes up, also one that another site had deleted: not when it is that site's copy.
    /// - One it has in a version this Mac knows was replaced since: the newer one goes there. In any other version, or deleted
    ///   on another site only: the site's counts (`plan`).
    /// - One the person deleted here is deleted there, whether or not the read shows it: only when it is known that they did
    ///   (`deletedHere`).
    public mutating func arrive(_ site: [[String: Any]], window: ClosedRange<Int64>, at ms: Int64) {
        let waiting = moved == true ? Set(entries.keys) : unsettled ?? []
        moved = nil
        unsettled = nil
        guard !waiting.isEmpty else { return }
        let others = ledger.pulled.union(kept ?? [])
        let having = Set(site.compactMap { $0["_id"] as? String })
        // what it has a document of, also one that says it's deleted or that no longer stands for it
        let named = Set(site.flatMap(NightscoutTreatments.names))
        let read = NightscoutTreatments.read(site, own: Set(entries.keys).subtracting(others), device: device)
        var later = Set<String>()
        for t in entries.values where waiting.contains(t.id) {
            // however old: that may only be what a clock that is weeks ahead says
            guard t.t >= window.lowerBound || named.contains(t.id) else {
                later.insert(t.id)
                continue
            }
            let missing = !named.contains(t.id) && !deletedThere(t, having: having)
            if others.contains(t.id) {
                ledger.pulled.remove(t.id)
                kept?.remove(t.id)
                if missing { kept = (kept ?? []).union([t.id]) } else { ledger.pulled.insert(t.id) }
            } else if deletedHere(t) {
                ledger.pushed[t.id] = ledger.pushed[t.id] ?? 0
            } else {
                let older = read.own[t.id].map { its in past?[t.id]?.contains(where: its.same(as:)) == true } ?? false
                let known = t.del && isCopy(having, of: deletion(of: t)?.site)
                guard older || (missing && !known) else { continue }
                // this Mac's goes there, also one that another site had deleted
                ledger.pushed[t.id] = nil
                guard t.del else { continue }
                entries[t.id]?.del = false
                entries[t.id]?.u = ms
            }
        }
        if !later.isEmpty { unsettled = later }
    }

    /// Whether `t`, which the address now read lacks, was there and someone deleted it: it is a gap. The address has (`having`,
    /// its documents) one of this Mac's entries made before it and one made after it, each still the same document as at an
    /// address read before. A database makes that id once, so both came from there, and what was made between them came too.
    /// Missing at either end, it can be from before the copy's start or after its end. An address that was read before is no
    /// copy of a later one: only what it had itself can be deleted there.
    ///
    /// Not one that reached the site minutes after its own time: a copy that goes by date may have passed it by.
    private func deletedThere(_ t: Treatment, having: Set<String>) -> Bool {
        let lists = documents?[site].map { [$0] } ?? Array((documents ?? [:]).values)
        return lists.contains { had in
            guard let made = had[t.id].flatMap(Self.made), made - t.t <= 120 else { return false }
            let copied = had.filter { isOwn($0.key) && having.contains($0.value) }.values.compactMap(Self.made)
            return copied.contains { $0 < made } && copied.contains { $0 > made }
        }
    }

    /// Whether the address read now is `site`, or has (`having`, its documents) any that `site` had (nil = that any address had):
    /// then it is a copy, not another person's.
    private func isCopy(_ having: Set<String>, of site: String?) -> Bool {
        site == self.site
            || (documents ?? [:]).contains {
                (site ?? $0.key) == $0.key && $0.value.values.contains(where: having.contains)
            }
    }

    /// When the document `id` was made (epoch s): MongoDB starts an ObjectId with it. nil for an id of another kind.
    static func made(_ id: String) -> Int64? { id.count == 24 ? Int64(id.prefix(8), radix: 16) : nil }

    /// Logged on this Mac, not taken from a site.
    private func isOwn(_ id: String) -> Bool { !ledger.pulled.contains(id) && kept?.contains(id) != true }

    /// The deletion that `t` is under (nil = it isn't deleted, or nobody knows who did it).
    private func deletion(of t: Treatment) -> Deletion? {
        t.del ? deletions?[t.id].flatMap { $0.u == t.u ? $0 : nil } : nil
    }

    /// The person deleted `t`, this Mac's, here: known so, or it still waits to go to the site. Any other deletion counts as a
    /// site's, also one from a version that didn't remember whose it was (up to 0.23.0): in doubt no site loses a dose for it.
    private func deletedHere(_ t: Treatment) -> Bool {
        t.del && deletion(of: t).map { $0.site == nil } ?? (ledger.pushed[t.id] != nil)
    }

    /// So many of the last entries keep their documents whatever the clock says: by the clock alone, one that is ahead for a
    /// moment makes them all old.
    static let newest = 300

    /// The site's documents as this round read them: which one each entry has there. One that the site had and lacks now counts
    /// as had only while it is deleted here: kept or sent again, it isn't deleted there, and must not look so at a later return.
    /// One from before the `window` is as the site last showed it: this read says nothing of it.
    ///
    /// The documents are of use for a day, and stay for the `newest` entries at least.
    public mutating func saw(_ site: [[String: Any]], window: ClosedRange<Int64>) {
        var has = (documents?[self.site] ?? [:]).filter { id, _ in
            entries[id].map { $0.del || $0.t < window.lowerBound } ?? false
        }
        for doc in site {
            guard let id = doc["_id"] as? String else { continue }
            if let own = doc["identifier"] as? String, entries[own] != nil {
                has[own] = id
            } else {
                for e in NightscoutTreatments.entries(of: doc) { has[e.id] = id }
            }
        }
        func last(_ t: Treatment) -> Int64 { max(t.t, t.u / 1000) }
        let recent = Set(entries.values.filter { last($0) >= window.lowerBound }.map(\.id))
            .union(entries.values.sorted { last($0) > last($1) }.prefix(Self.newest).map(\.id))
        documents = (documents ?? [:]).merging([self.site: has]) { $1 }.mapValues {
            $0.filter { recent.contains($0.key) }
        }
        .filter { !$0.value.isEmpty }
    }

    /// `t`, which the person logged, changed or deleted here, into the log.
    public mutating func write(_ t: Treatment) {
        if let old = entries[t.id] { replace(old) }
        entries[t.id] = t
        if t.del { deletions = (deletions ?? [:]).merging([t.id: Deletion(site: nil, u: t.u)]) { $1 } }
    }

    /// The site's changes in `plan` into the log, at `ms`.
    public mutating func apply(_ plan: NightscoutTreatments.Plan, at ms: Int64) {
        for e in plan.upsert {
            if isOwn(e.id), var own = entries[e.id] {
                // ours, changed on the site or back from it: its version, known from now on (nothing to send back)
                replace(own)
                own.del = false
                own.k = e.k
                own.a = e.a
                own.t = e.t
                own.n = e.n
                own.u = max(ms, own.u)
                entries[e.id] = own
                ledger.pushed[e.id] = own.u
                continue
            }
            // kept from the address before and on this site after all: the site's again, once also when it has another id here
            // (the one given up stays a site's too, never this Mac's to send)
            for id in kept ?? [] where id == e.id || entries[id].map({ e.same(as: $0) }) == true {
                kept?.remove(id)
                ledger.pulled.insert(id)
                entries[id]?.del = true
                entries[id]?.u = ms
            }
            entries[e.id] = Treatment(id: e.id, k: e.k, a: e.a, t: e.t, n: e.n, u: ms, o: .phone)
            ledger.pulled.insert(e.id)
        }
        for id in plan.delete {
            entries[id]?.del = true
            entries[id]?.u = ms
            ledger.pushed[id] = nil
            if isOwn(id) { deletions = (deletions ?? [:]).merging([id: Deletion(site: site, u: ms)]) { $1 } }
        }
    }

    /// `old`, a version of an entry of this Mac's, gives way to a newer one.
    private mutating func replace(_ old: Treatment) {
        var versions = past?[old.id] ?? []
        guard !versions.contains(where: { ($0.k, $0.a, $0.t, $0.n) == (old.k, old.a, old.t, old.n) }) else { return }
        versions.append(old)
        past = (past ?? [:]).merging([old.id: versions]) { $1 }
    }

    /// `there`'s entries and what it took from a site, added to this log of the same person: each entry still what it was,
    /// the newer version of one both have.
    private mutating func join(_ there: NightscoutState) {
        sensor = sensor ?? there.sensor
        entries.merge(there.entries) { $0.u >= $1.u ? $0 : $1 }
        documents = (documents ?? [:]).merging(there.documents ?? [:]) { $0.merging($1) { $1 } }
        deletions = (deletions ?? [:]).merging(there.deletions ?? [:]) { $0.u >= $1.u ? $0 : $1 }
        past = (past ?? [:]).merging(there.past ?? [:]) { $0 + $1 }
        ledger.pulled.formUnion(there.ledger.pulled)
        if let more = there.kept { kept = (kept ?? []).union(more) }
        if let more = there.unsettled { unsettled = (unsettled ?? []).union(more) }
        // two logs of one site: what one log sent, the other took back as the site's. One entry, this Mac's own.
        for own in entries.keys where !ledger.pulled.contains(own) && kept?.contains(own) != true {
            for field in NightscoutTreatments.fields {
                let copy = NightscoutTreatments.id(own, field)
                guard entries.removeValue(forKey: copy) != nil else { continue }
                ledger.pulled.remove(copy)
                kept?.remove(copy)
            }
        }
    }

    /// `newer`, a log this Mac started for the same site while it couldn't open this one, joined to it (or this one goes on
    /// later: an older version ran for some days): what either sent stays sent, and the missing days are looked for again.
    public mutating func join(newer: NightscoutState) {
        sensor = [sensor, newer.sensor].compactMap { $0 }.max { $0.start < $1.start }
        fill = nil
        ledger.pushed.merge(newer.ledger.pushed, uniquingKeysWith: max)
        join(newer)
    }

    /// Whether it holds anything of the person worth keeping (`KeptHistory`).
    public var holds: Bool { !entries.isEmpty || sensor != nil }

    /// What to change here and there after `site`, a read of its documents from `window`'s start (`NightscoutTreatments.plan`).
    /// One of this Mac's that the person here didn't delete and this site has is back, as it is there.
    public func plan(_ site: [[String: Any]], window: ClosedRange<Int64>) -> NightscoutTreatments.Plan {
        var plan = NightscoutTreatments.plan(
            site: site, local: entries.values.filter { kept?.contains($0.id) != true }, ledger: ledger, device: device,
            window: window)
        let deleted = Set(entries.values.filter { $0.del && isOwn($0.id) && !deletedHere($0) }.map(\.id))
        plan.upsert += NightscoutTreatments.read(site, own: deleted, device: device).own.values
        return plan
    }

    /// This Mac's entries the site should have as they are and `site` doesn't show: deleted there, or given a time outside
    /// the read. `NightscoutSource` asks for each by its identifier, so that only a deleted one is deleted here. One dated ahead
    /// of the day is asked for too while it is still to be settled (`arrive`).
    public func unseen(in site: [[String: Any]], window: ClosedRange<Int64>) -> [String] {
        let there = Set(site.compactMap { $0["identifier"] as? String })
        return entries.values.filter { t in
            let settles = moved == true || unsettled?.contains(t.id) == true
            let asked = window.contains(t.t) || (settles && t.t > window.upperBound)
            return asked && !t.del && isOwn(t.id) && !there.contains(t.id) && (ledger.pushed[t.id] ?? .min) >= t.u
        }.map(\.id).sorted()
    }

    /// The live entries, oldest first.
    public var live: [Treatment] { entries.values.filter { !$0.del }.sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// The deleted ones, oldest first.
    public var deleted: [Treatment] { entries.values.filter(\.del).sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// Entries written here that haven't reached the site as they are now (they go up when the site is read again).
    public var unsent: Int {
        entries.values.filter { t in
            !ledger.pulled.contains(t.id) && kept?.contains(t.id) != true
                && (t.del ? ledger.pushed[t.id] != nil : (ledger.pushed[t.id] ?? -1) < t.u)
        }.count
    }
}
