// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CryptoKit
import Foundation

/// THE pump stores (contracts/pump/README.md "The stores", cases/store.json; Android's PumpStore the same): per source
/// its status and info, and the rows of every `PumpUpdate` it sent, kept as readings are (no age limit). `PumpFileStore`
/// implements it in files of its own. `AppModel` stores each update and replays the stores when it starts and when a
/// source attaches.
public protocol PumpStoring: Sendable {
    /// `u` from `info`'s source, as the hub keeps it (`PumpFeed.accept`): its rows upserted by their keys.
    func store(_ info: PumpSourceInfo, _ u: PumpUpdate) async throws
    /// `info`'s source feeds the hub: it replays at the next start.
    func attach(_ info: PumpSourceInfo) async throws
    /// Source `id` left the hub (turned off, removed): its rows stay as history, it no longer replays at start.
    func detach(_ id: String) async throws
    /// The sources attached when the app last ran, as they said who they are: the hub replays them at start.
    func attached() async throws -> [PumpSourceInfo]
    /// What the hub keeps of source `id` at `now` (`PumpFeed.window`) as one update; nil = nothing stored.
    func replay(_ id: String, now: Int64) async throws -> PumpUpdate?
    /// Every row of source `id`, no age limit (history, export); nil = nothing stored.
    func rows(_ id: String) async throws -> PumpUpdate?
    /// A change of whose glucose: every pump row and bolus detail goes, no source stays attached.
    func removeAll() async throws
    /// Source `id`'s rows taken out of the stores (a change of person keeps them with that person's history,
    /// `KeptHistory`): who it was and every row, nil = nothing stored.
    func take(_ id: String) async throws -> (info: PumpSourceInfo, rows: PumpUpdate)?
    /// Source `id` and every row of it go (another person's come next), also from a file that can't be read now.
    func forget(_ id: String) async throws
    /// Rows taken out earlier (`take`) back in, under `info`'s source, not attached.
    func put(_ info: PumpSourceInfo, _ rows: PumpUpdate) async throws
    /// A file was unreadable and moved aside (shown to the person).
    var issue: StoreIssue? { get async }
}

/// What a pump says about one bolus beyond a treatment's units (docs/53 §4.3 "Boluses stay treatments"): a hub row keyed
/// by its `record` (`PumpRecord.id`), so a bolus she gave keeps its marks beside its `treatment` (delivered of programmed,
/// the extended part, how it ended) and a bolus the pump can't say she gave (CareLink's `UNDETERMINED`) is drawn as
/// `unconfirmed` without ever being a treatment (nil `treatment`: never stored as one, never given to an alert).
public struct PumpBolusDetail: Hashable, Sendable, Codable {
    public var record: String
    public var t: Int64
    /// The read-only treatment it is (a bolus she gave), nil = none (the pump's unconfirmed bolus).
    public var treatment: String?
    public var delivered: Double?
    public var programmed: Double?
    public var extUnits: Double?
    public var extMinutes: Int?
    public var ended: BolusEnd?
    /// Neither delivered nor known not to be: never shown as delivered.
    public var unconfirmed: Bool

    public init(
        record: String, t: Int64, treatment: String? = nil, delivered: Double? = nil, programmed: Double? = nil,
        extUnits: Double? = nil, extMinutes: Int? = nil, ended: BolusEnd? = nil, unconfirmed: Bool = false
    ) {
        self.record = record
        self.t = t
        self.treatment = treatment
        self.delivered = delivered
        self.programmed = programmed
        self.extUnits = extUnits
        self.extMinutes = extMinutes
        self.ended = ended
        self.unconfirmed = unconfirmed
    }
}

/// A pump record's id as stored and synced: hashed with its source, never the pump's own id (or a serial).
public enum PumpRecord {
    /// Lowercase hex of the first 16 bytes of SHA-256(`<source>:<record>`).
    public static func id(source: String, record: String) -> String {
        SHA256.hash(data: Data("\(source):\(record)".utf8)).prefix(16).map { String(format: "%02x", $0) }.joined()
    }
}
