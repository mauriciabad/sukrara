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
    public mutating func move(to site: String) {
        self.site = site
        fill = nil
        ledger.pushed = [:]
        moved = true
    }

    /// Whether it holds anything of the person worth keeping (`KeptHistory`).
    public var holds: Bool { !entries.isEmpty || sensor != nil }

    /// The live entries, oldest first.
    public var live: [Treatment] { entries.values.filter { !$0.del }.sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// Entries written here that haven't reached the site as they are now (they go up when the site is read again).
    public var unsent: Int {
        entries.values.filter { t in
            !ledger.pulled.contains(t.id) && (t.del ? ledger.pushed[t.id] != nil : (ledger.pushed[t.id] ?? -1) < t.u)
        }.count
    }
}
