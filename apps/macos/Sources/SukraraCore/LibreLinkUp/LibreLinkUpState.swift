// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// What the LibreLinkUp source keeps of one person beside their readings (`state.json` in their folder, `KeptHistory`):
/// their name, the sensor LibreLinkUp last said, and this Mac's own treatment log (LibreLinkUp brings none; nothing is
/// uploaded).
public struct LibreLinkUpState: Codable, Equatable, Sendable {
    public static let formatVersion = 1

    public var v: Int
    /// Whose it is: the patient id.
    public var patient: String
    /// Their name as LibreLinkUp says it ("" = not known yet).
    public var name: String
    /// The first name alone, for what is said aloud; nil = not known yet.
    public var firstName: String?
    /// The sensor LibreLinkUp last said (nil = none known).
    public var sensor: LluSensor?
    /// This Mac's treatment log, by id, tombstones included.
    public var entries: [String: Treatment]

    public init(
        patient: String = "", name: String = "", sensor: LluSensor? = nil, entries: [String: Treatment] = [:]
    ) {
        v = Self.formatVersion
        self.patient = patient
        self.name = name
        self.sensor = sensor
        self.entries = entries
    }

    /// Whether it holds anything of the person worth keeping (`KeptHistory`).
    public var holds: Bool { !entries.isEmpty }

    /// The live entries, oldest first.
    public var live: [Treatment] { entries.values.filter { !$0.del }.sorted { ($0.t, $0.id) < ($1.t, $1.id) } }

    /// The deleted ones, oldest first.
    public var deleted: [Treatment] { entries.values.filter(\.del).sorted { ($0.t, $0.id) < ($1.t, $1.id) } }
}
