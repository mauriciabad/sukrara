// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What the Dexcom Share source keeps of one account beside its readings (`state.json` in its folder, `KeptHistory`): whose
/// it is and this Mac's treatment log (Dexcom Share carries none). How to sign in to it lives only in the Keychain.
public struct DexcomShareState: Codable, Equatable, Sendable {
    public static let formatVersion = 1

    public var v: Int
    /// The account the readings and the log belong to, `<region>:<account id>` ("" = none yet).
    public var identity: String
    /// That account's name as it was typed: Dexcom Share says no person's, and a history kept apart is told by it.
    public var name: String
    /// This Mac's treatment log, by id, tombstones included.
    public var entries: [String: Treatment]

    public init(identity: String = "", name: String = "", entries: [String: Treatment] = [:]) {
        v = Self.formatVersion
        self.identity = identity
        self.name = name
        self.entries = entries
    }

    /// Whether it holds anything of the person worth keeping (`KeptHistory`).
    public var holds: Bool { !entries.isEmpty }

    /// The live entries, oldest first.
    public var live: [Treatment] { entries.values.filter { !$0.del }.sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// The deleted ones, oldest first.
    public var deleted: [Treatment] { entries.values.filter(\.del).sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// `other`'s log put into this one: the newer edit of an entry wins.
    public mutating func add(_ other: [String: Treatment]) { entries.merge(other) { $0.u >= $1.u ? $0 : $1 } }
}
