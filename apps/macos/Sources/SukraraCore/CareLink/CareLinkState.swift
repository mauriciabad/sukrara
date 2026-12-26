// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What the MiniMed source keeps of one person beside their readings (`state.json` in their folder, `KeptHistory`): their
/// name, the sensor CareLink last said, the pump's manual boluses and meals (read-only, D4), what the pump hub's mapping
/// remembers (`pumpMemory`, `CareLinkPumpMap`), and this Mac's own treatment log beside them (nothing is uploaded).
public struct CareLinkState: Codable, Equatable, Sendable {
    public static let formatVersion = 1

    public var v: Int
    /// Whose it is: `<account username>/<patient username>`.
    public var whose: String
    /// Their name as CareLink says it ("" = not known yet, or the account's own glucose).
    public var name: String
    public var sensor: CareLinkSensor?
    public var pumpMemory: CareLinkPumpMemory?
    /// The pump's manual boluses and meals by id (a moving 24-hour window: never deleted when it leaves it; one an
    /// answer no longer lists inside its span goes, `CareLink.reconcile`).
    public var fromPump: [String: CareLinkTreatment]
    /// Where earlier answers placed each stamp, and their offsets (docs/51 "Clocks": travel, a clock set by hand).
    public var clocks: CareLinkClocks?
    /// This Mac's treatment log, by id, tombstones included.
    public var entries: [String: Treatment]

    public init(
        whose: String = "", name: String = "", sensor: CareLinkSensor? = nil,
        pumpMemory: CareLinkPumpMemory? = nil, fromPump: [String: CareLinkTreatment] = [:],
        clocks: CareLinkClocks? = nil,
        entries: [String: Treatment] = [:]
    ) {
        v = Self.formatVersion
        self.whose = whose
        self.name = name
        self.sensor = sensor
        self.pumpMemory = pumpMemory
        self.fromPump = fromPump
        self.clocks = clocks
        self.entries = entries
    }

    /// Whether it holds anything of the person worth keeping (`KeptHistory`).
    public var holds: Bool { !entries.isEmpty || !fromPump.isEmpty }

    /// This Mac's live entries, oldest first.
    public var live: [Treatment] { entries.values.filter { !$0.del }.sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// This Mac's deleted ones, oldest first.
    public var deleted: [Treatment] { entries.values.filter(\.del).sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// The pump's entries, oldest first.
    public var pumpEntries: [CareLinkTreatment] {
        fromPump.values.sorted { ($0.t, $0.kind.rawValue, $0.id) < ($1.t, $1.kind.rawValue, $1.id) }
    }

    /// The id the readings and logs are kept under: the account and whose glucose it reads (its own: the account).
    public static func whose(account: String, patient: String?) -> String {
        "\(account)/\(patient.flatMap { $0.isEmpty ? nil : $0 } ?? account)"
    }

    /// The account part of a `whose` ("" = none).
    public static func account(of whose: String) -> String { String(whose.prefix { $0 != "/" }) }
}
