// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A source's rank, highest first: the hub reads one source at a time, the highest-ranked fresh one
/// (contracts/pump/README.md "The hub"; the readings' order, contracts/sources/dedup.json, without the home network).
/// Android's PumpRank the same.
public enum PumpRank: String, CaseIterable, Sendable, Codable, Comparable {
    /// The pump itself over Bluetooth.
    case pump
    /// An app on the phone: MiniMed Mobile's notification, AAPS's broadcast, an official app's notification.
    case phoneApp = "phone_app"
    /// A service over the internet: CareLink, Nightscout, Medtrum EasyView.
    case online
    /// A history-only service (Tandem Source): never live.
    case onlineHistory = "online_history"
    /// Another Sukrara (a follower's wearer, sharing version 4).
    case sukrara
    case imported

    var order: Int { Self.allCases.firstIndex(of: self)! }
    public static func < (a: Self, b: Self) -> Bool { a.order < b.order }
}

/// The pump link now: fresh, old (struck, with its age) or lost (contracts/pump/README.md "The hub").
public enum PumpLink: String, CaseIterable, Sendable, Codable {
    case fresh, old, lost
}

/// What a source can say (docs/54 A2). The hub keeps only that (`PumpFeed.apply`).
public struct PumpCaps: Hashable, Sendable, Codable {
    /// Sends the basal rate now (intervals with rates); false = dose-only (auto basal pulses in 5-min slots).
    public var liveRate: Bool
    /// Tells automatic boluses (corrections, SMBs) from auto basal; false = every automatic dose counts as basal.
    public var separatesAutoBoluses: Bool
    /// Sends the pump's active insulin.
    public var sendsIob: Bool
    /// Sends a negative active insulin (a loop's net IOB); false = a minus is never shown.
    public var sendsMinus: Bool
    /// Sends the pump's maximum basal rate.
    public var sendsMax: Bool
    /// Says a bolus while it goes in (starting, delivering x of y, extended).
    public var liveBolus: Bool

    public init(
        liveRate: Bool, separatesAutoBoluses: Bool, sendsIob: Bool, sendsMinus: Bool, sendsMax: Bool, liveBolus: Bool
    ) {
        self.liveRate = liveRate
        self.separatesAutoBoluses = separatesAutoBoluses
        self.sendsIob = sendsIob
        self.sendsMinus = sendsMinus
        self.sendsMax = sendsMax
        self.liveBolus = liveBolus
    }
}

/// Who a source is and how it speaks: fixed for the source's life.
public struct PumpSourceInfo: Hashable, Sendable, Codable {
    /// The source's id (contracts/sources: `minimed`, `nightscout`…; `synthetic` in debug builds).
    public var id: String
    /// The model family id (`minimed_780g`, `omnipod_5`…), nil = not said.
    public var model: String?
    public var algorithm: PumpAlgorithm
    public var caps: PumpCaps
    public var rank: PumpRank
    /// How often its status comes, in seconds (the pump's own cadence, not the glucose's).
    public var everyS: Int64
    /// How late its status reaches this device, in seconds.
    public var delayS: Int64
    /// The automatic boluses' own window for the rate (Control-IQ's 60 min), nil = the rate's window.
    public var bolusWindowMin: Int?
    /// The loop system it reads (`aaps`), nil = its own: two sources of one system are one pump (contracts/pump/README.md
    /// "One pump, two sources").
    public var system: String?

    public init(
        id: String, model: String?, algorithm: PumpAlgorithm, caps: PumpCaps, rank: PumpRank, everyS: Int64,
        delayS: Int64, bolusWindowMin: Int? = nil, system: String? = nil
    ) {
        self.id = id
        self.model = model
        self.algorithm = algorithm
        self.caps = caps
        self.rank = rank
        self.everyS = everyS
        self.delayS = delayS
        self.bolusWindowMin = bolusWindowMin
        self.system = system
    }
}

/// A span `[from, to]` (epoch s) an update mirrors: the records a source lists in full there (automatic doses, delivery
/// intervals, bolus details) that the update doesn't hold are gone. Active insulin, modes, alarms and parts are said as
/// the source sees them and never cleared by a span.
public struct PumpSpan: Hashable, Sendable, Codable {
    public var from: Int64
    public var to: Int64

    public init(from: Int64, to: Int64) {
        self.from = from
        self.to = to
    }
}

/// One batch from a source, the unit the hub merges (and A3 stores): the latest status (nil = unchanged) and series
/// rows, each upserted by its key: active insulin and automatic doses by time (and kind), intervals by start, modes by
/// id, parts by kind and start, alarms by kind and time, bolus details by record. `covers`: the span the batch mirrors
/// (CareLink's answer).
public struct PumpUpdate: Hashable, Sendable, Codable {
    public var status: PumpStatus?
    public var iob: [IobPoint]
    public var doses: [AutoDose]
    public var intervals: [DeliveryInterval]
    public var modes: [PumpMode]
    public var parts: [PumpPart]
    public var alarms: [PumpAlarm]
    /// The pump's maximum basal rate (u/h), nil = unchanged.
    public var maxBasal: Double?
    public var covers: PumpSpan?
    public var boluses: [PumpBolusDetail]

    public init(
        status: PumpStatus? = nil, iob: [IobPoint] = [], doses: [AutoDose] = [], intervals: [DeliveryInterval] = [],
        modes: [PumpMode] = [], parts: [PumpPart] = [], alarms: [PumpAlarm] = [], maxBasal: Double? = nil,
        covers: PumpSpan? = nil, boluses: [PumpBolusDetail] = []
    ) {
        self.status = status
        self.iob = iob
        self.doses = doses
        self.intervals = intervals
        self.modes = modes
        self.parts = parts
        self.alarms = alarms
        self.maxBasal = maxBasal
        self.covers = covers
        self.boluses = boluses
    }

    private enum CodingKeys: String, CodingKey {
        case status, iob, doses, intervals, modes, parts, alarms, maxBasal, covers, boluses
    }

    /// Files written before bolus details were rows read with none.
    public init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        status = try c.decodeIfPresent(PumpStatus.self, forKey: .status)
        iob = try c.decode([IobPoint].self, forKey: .iob)
        doses = try c.decode([AutoDose].self, forKey: .doses)
        intervals = try c.decode([DeliveryInterval].self, forKey: .intervals)
        modes = try c.decode([PumpMode].self, forKey: .modes)
        parts = try c.decode([PumpPart].self, forKey: .parts)
        alarms = try c.decode([PumpAlarm].self, forKey: .alarms)
        maxBasal = try c.decodeIfPresent(Double.self, forKey: .maxBasal)
        covers = try c.decodeIfPresent(PumpSpan.self, forKey: .covers)
        boluses = try c.decodeIfPresent([PumpBolusDetail].self, forKey: .boluses) ?? []
    }
}

/// A pump source: MiniMed (I2), Nightscout (I1)… and the debug builds' synthetic pump. Its `updates` run while
/// iterated; `AppModel.attachPump` iterates every attached source and reads the best one (`PumpHub`).
public protocol PumpSource: Sendable {
    var info: PumpSourceInfo { get }
    var updates: AsyncStream<PumpUpdate> { get }
}
