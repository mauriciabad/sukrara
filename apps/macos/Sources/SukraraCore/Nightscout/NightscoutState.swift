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
    /// The person's site moved here (`NightscoutSource.move`): its first read deletes nothing on this Mac.
    public var moved: Bool?
    /// Entries of the address before that the site doesn't have: they stay here, neither sent nor deleted.
    public var kept: Set<String>?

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

    /// The person's site has another address now, `site`: what came from it stays the site's, what was logged here goes up
    /// again, and everything it has is read back once.
    ///
    /// `there`: this Mac's own log of that address, when it read it before (*Someone Else* first, then *Same Person*). The
    /// two become one, each entry still what it was: what either took from a site is never this Mac's to send, so no
    /// insulin or carbs go up a second time.
    public mutating func move(to site: String, joining there: NightscoutState? = nil) {
        self.site = site
        fill = nil
        ledger.pushed = there?.ledger.pushed ?? [:]
        moved = true
        guard let there else { return }
        device = there.device
        join(there)
    }

    /// `there`'s entries and what it took from a site, added to this log of the same person: each entry still what it was,
    /// the newer version of one both have.
    private mutating func join(_ there: NightscoutState) {
        sensor = sensor ?? there.sensor
        entries.merge(there.entries) { $0.u >= $1.u ? $0 : $1 }
        ledger.pulled.formUnion(there.ledger.pulled)
        if let more = there.kept { kept = (kept ?? []).union(more) }
        // two logs of one site: what one log sent, the other took back as the site's. One entry, this Mac's own.
        for own in entries.keys where !ledger.pulled.contains(own) && kept?.contains(own) != true {
            for field in ["insulin", "carbs", "note"] {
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
    public func plan(_ site: [[String: Any]], window: ClosedRange<Int64>) -> NightscoutTreatments.Plan {
        NightscoutTreatments.plan(
            site: site, local: entries.values.filter { kept?.contains($0.id) != true }, ledger: ledger, device: device,
            window: window)
    }

    /// This Mac's entries the site should have as they are and `site` doesn't show: deleted there, or given a time outside
    /// the read. `NightscoutSource` asks for each by its identifier, so that only a deleted one is deleted here.
    public func unseen(in site: [[String: Any]], window: ClosedRange<Int64>) -> [String] {
        let there = Set(site.compactMap { $0["identifier"] as? String })
        return entries.values.filter { t in
            window.contains(t.t) && !t.del && !there.contains(t.id) && !ledger.pulled.contains(t.id)
                && kept?.contains(t.id) != true && (ledger.pushed[t.id] ?? .min) >= t.u
        }.map(\.id).sorted()
    }

    /// The live entries, oldest first.
    public var live: [Treatment] { entries.values.filter { !$0.del }.sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// Entries written here that haven't reached the site as they are now (they go up when the site is read again).
    public var unsent: Int {
        entries.values.filter { t in
            !ledger.pulled.contains(t.id) && kept?.contains(t.id) != true
                && (t.del ? ledger.pushed[t.id] != nil : (ledger.pushed[t.id] ?? -1) < t.u)
        }.count
    }
}
