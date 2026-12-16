// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// What the follow tells the app's pump hub (PROTOCOL-v2 "Pump"): the wearer's pump as one source, `sukrara`.
public enum FollowerPump: Equatable, Sendable {
    /// Attach (again) the follow's source with this info, then apply this update: the first pump event, a new source
    /// on the wearer's side (its info changed), or the newest event kept across a restart.
    case source(PumpSourceInfo, PumpUpdate)
    /// One update for the attached source: a pump event's status and rows, or an hour chunk's rows.
    case update(PumpUpdate)
    /// The wearer has no pump source any more: the source leaves the hub (its rows stay as history).
    case detach
    /// Another person (a new follow, *Stop following*): the source leaves and its rows go.
    case forget
}

/// The pure mapping from the follow's pump events and chunk rows to `FollowerPump` messages: the source's info from
/// the wearer's `src`, an event as one update (the status replaced, its rows upserted), a chunk's `p` as one update
/// covering its hour. Chunk rows that come before any pump event are held until the first one gives the source.
public struct FollowerPumpFeed: Equatable, Sendable {
    /// The follow's pump source id in the hub (local: the wire never names it).
    public static let sourceId = "sukrara"
    public private(set) var info: PumpSourceInfo?
    private var held: [PumpUpdate] = []
    /// The wearer's newest event is a pump not known to be theirs: its hours' rows are dropped too.
    private var refused = false
    /// At most this many hours of rows wait for the first pump event (a day of backfill).
    static let heldMax = 48

    public init() {}

    /// The hub's source for the wearer's `src` (nil = no pump): rank `sukrara`, the wearer's model, algorithm, caps
    /// and cadence, so the pump is struck at the same moment as on the wearer's card.
    public static func info(_ p: PumpPayload) -> PumpSourceInfo? {
        guard let src = p.source, let status = p.status else { return nil }
        return PumpSourceInfo(
            id: sourceId, model: status.model, algorithm: status.algorithm, caps: src.caps, rank: .sukrara,
            everyS: min(max(src.every, 60), 86_400), delayS: min(max(src.delay, 0), 86_400),
            bolusWindowMin: src.bw.flatMap { (1...240).contains($0) ? $0 : nil })
    }

    public static func update(_ p: PumpPayload) -> PumpUpdate {
        let r = p.rows
        return PumpUpdate(
            status: p.status, iob: r.iob, doses: r.doses, intervals: r.intervals, modes: r.modes, parts: r.parts,
            alarms: r.alarms, maxBasal: p.maxBasal)
    }

    public static func update(hour: Int, _ r: PumpRows) -> PumpUpdate {
        PumpUpdate(
            iob: r.iob, doses: r.doses, intervals: r.intervals, modes: r.modes, parts: r.parts, alarms: r.alarms,
            covers: PumpSpan(from: Int64(hour), to: Int64(hour) + 3599))
    }

    /// An accepted pump event (or, `restored`, the newest kept at start).
    public mutating func pump(_ p: PumpPayload) -> [FollowerPump] {
        // a pump the wearer's app can't say is theirs (`PumpPerson.relayed`: an older version shares one) is no pump here
        refused = p.source.map { !PumpPerson.relayed($0.id) } ?? false
        guard !refused, let new = Self.info(p) else {
            // refused: also one this Mac's stores replayed from before this version leaves
            let had = info != nil || refused
            info = nil
            held = []
            return had ? [.detach] : []
        }
        let u = Self.update(p)
        if new == info { return [.update(u)] }
        info = new
        let waiting = held.map(FollowerPump.update)
        held = []
        return [.source(new, u)] + waiting
    }

    /// An accepted hour chunk's pump rows.
    public mutating func rows(hour: Int, _ r: PumpRows) -> [FollowerPump] {
        guard !refused else { return [] }
        let u = Self.update(hour: hour, r)
        guard info != nil else {
            held.append(u)
            if held.count > Self.heldMax { held.removeFirst(held.count - Self.heldMax) }
            return []
        }
        return [.update(u)]
    }

    /// Another person: nothing of the last one stays.
    public mutating func forget() -> [FollowerPump] {
        info = nil
        held = []
        refused = false
        return [.forget]
    }
}

/// The follow's pump as a `PumpSource` for the app's hub: `send` feeds its updates while the hub iterates them.
public final class FollowerPumpSource: PumpSource, Sendable {
    public let info: PumpSourceInfo
    public let updates: AsyncStream<PumpUpdate>
    private let continuation: AsyncStream<PumpUpdate>.Continuation

    public init(info: PumpSourceInfo) {
        self.info = info
        (updates, continuation) = AsyncStream.makeStream(of: PumpUpdate.self, bufferingPolicy: .unbounded)
    }

    public func send(_ u: PumpUpdate) { continuation.yield(u) }

    public func finish() { continuation.finish() }
}
