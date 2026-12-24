// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Whose glucose a source brings in contracts/sources/sources.json (`persons`) and the sensor-life contract: Android's
/// *Whose glucose* question. The Mac doesn't ask it (the owner, 2026-11-18: it never uploads, shares or reminds, so the
/// answer only changed words): its sources are keyed by kind alone (`SourceSpec`), names come from the source.
public enum Person: String, CaseIterable, Sendable, Codable {
    case yours, theirs
}

/// How the source picker groups a source (contracts/sources/sources.json `group`).
public enum SourceGroup: String, Sendable, CaseIterable {
    case offline, network, online, sukrara
}

/// Where the glucose comes from (schema `source.kind`), with what it declares in contracts/sources/sources.json:
/// whether this Mac gets the data itself (`firstHand`) or another Sukrara relays it, whether it
/// works offline, the picker's group, the usual delay and the reading ids it stores. Rules and screens read these,
/// never the id (`SourcesTests`). The Mac's sources only; Android's are its own.
public enum SourceKind: String, CaseIterable, Sendable, Codable {
    /// Sukrara on a phone shares it (over the internet, or Bluetooth nearby): a Sukrara stream.
    case sukrara
    /// Juggluco's web server on the home network (plain http, private addresses).
    case lanJuggluco
    /// A Nightscout site (https): glucose and treatments both ways, about 2 minutes late.
    case nightscout
    /// LibreLinkUp, Abbott's follower service the Libre app uploads to (https): glucose about 30 s late and the
    /// sensor's life; no treatments (this Mac keeps its own).
    case libreLinkUp
    /// A MiniMed 780G's glucose through CareLink, Medtronic's cloud MiniMed Mobile uploads to (https; sources.json
    /// `channels`: on the Mac only its `careLink` channel): about 90 s late, 24 h back, boluses, meals and the sensor's
    /// time left (life `maybeEnd`).
    case miniMed
    /// Dexcom Share, the server the Dexcom app uploads to for its followers (https, the Dexcom account of the phone with the
    /// sensor): glucose every 5 minutes, about 90 s late, the last 24 hours; nothing of the sensor or treatments (this Mac
    /// keeps its own).
    case dexcomShare

    /// The picker offers it (every source the Mac reads).
    public var offered: Bool { true }

    /// The sources the pickers list, in their order.
    public static var offeredCases: [SourceKind] { allCases.filter(\.offered) }

    public var firstHand: Bool { self != .sukrara }
    public var offline: Bool { self == .lanJuggluco }
    public var group: SourceGroup {
        switch self {
        case .sukrara: .sukrara
        case .lanJuggluco: .network
        case .nightscout, .libreLinkUp, .miniMed, .dexcomShare: .online
        }
    }
    public var delaySeconds: Int {
        switch self {
        case .nightscout: 120
        case .libreLinkUp, .miniMed, .dexcomShare: 90
        case .sukrara, .lanJuggluco: 60
        }
    }
    /// How often its readings come, declared (sources.json `start_every_s`; MiniMed: its `careLink` channel's), nil =
    /// none: the cadence a value turns old by until its readings show it (`Freshness.withStale`).
    public var startEverySeconds: Int? { self == .miniMed || self == .dexcomShare ? 300 : nil }
    public var backfill: Bool { true }
    public var readings: Set<String> {
        switch self {
        case .sukrara: ["relay", "nearby"]
        case .lanJuggluco: ["juggluco-lan"]
        case .nightscout: ["nightscout"]
        case .libreLinkUp: [LibreLinkUp.liveId, LibreLinkUp.graphId]
        case .miniMed: ["carelink"]
        case .dexcomShare: [DexcomShare.readingId]
        }
    }

    /// What it says of the sensor's life (sources.json `life`): its start and length, the start only, a start only
    /// when one is logged (a Nightscout site's Sensor Start), or nothing.
    public var life: SensorLives.Life {
        switch self {
        case .sukrara: .full
        case .lanJuggluco, .libreLinkUp: .start
        case .nightscout: .maybeStart
        case .miniMed: .maybeEnd
        case .dexcomShare: .none
        }
    }

    /// The setting holding the wear length of a source that doesn't say it (sources.json `wear`; nil = it says it).
    public var wear: MacSettings.Number? {
        switch self {
        case .sukrara: nil
        case .lanJuggluco: MacSettings.jugglucoWear
        case .nightscout: MacSettings.nightscoutWear
        case .libreLinkUp: MacSettings.libreLinkUpWear
        case .miniMed: MacSettings.miniMedWear
        case .dexcomShare: MacSettings.dexcomWear
        }
    }
}

/// The alert engine's role a `SourceSpec` runs as (Android `AlertRole`: WEARER / FOLLOWER_MIRROR / FOLLOWER_OWN).
public enum SourceAlertRole: String, Sendable {
    case wearer = "WEARER"
    case followerMirror = "FOLLOWER_MIRROR"
    case followerOwn = "FOLLOWER_OWN"
}

/// THE choice that replaced "this Mac follows" (docs/44): where the glucose comes from, keyed as
/// contracts/sources/sources.json `macKeying` says. The Mac never owns anyone's glucose (it never uploads, shares or
/// reminds), so a source is keyed by its kind alone: `stream` = another Sukrara (*Settings from*, the follow, the
/// mirrored alerts and escalation); every other source runs this Mac's own settings and rules.
public struct SourceSpec: Equatable, Sendable {
    public let kind: SourceKind

    public init(kind: SourceKind) { self.kind = kind }

    /// A stored answer; nil = not answered.
    public init?(kind: SourceKind?) {
        guard let kind else { return nil }
        self.kind = kind
    }

    public var stream: Bool { kind == .sukrara }

    /// The alert role: a stream mirrors the wearer's alerts with *Settings from: Their settings*; every other case
    /// runs this Mac's own rules.
    public func alertRole(mirrorsWearer: Bool) -> SourceAlertRole {
        stream && mirrorsWearer ? .followerMirror : .followerOwn
    }

    /// Another Sukrara: what following is.
    public static let sukrara = SourceSpec(kind: .sukrara)

    /// The stored answer (`sourceKind`); nil = not answered (an unknown id too).
    public static func stored(in store: some SettingsStoring) -> SourceSpec? {
        SourceSpec(kind: SourceKind(rawValue: store.value(MacSettings.sourceKind)))
    }

    /// Stores the answer; another source clears the manual sensor start (it was set for that source's sensor).
    public func store(in store: some SettingsStoring) {
        if Self.stored(in: store)?.kind != kind { store.set(0.0, for: MacSettings.manualStart) }
        store.set(kind.rawValue, for: MacSettings.sourceKind)
    }

    /// No source (left a link with nothing picked): the Mac reads nothing until one is picked.
    public static func clear(in store: some SettingsStoring) {
        store.set("", for: MacSettings.sourceKind)
    }

    /// What the Mac runs on: the answer, else what it is already set up to read (a Mac updated from before the
    /// question: following someone → another Sukrara), so monitoring never stops for the answer.
    public static func running(in store: some SettingsStoring, following: Bool) -> SourceSpec? {
        stored(in: store) ?? (following ? sukrara : nil)
    }
}

/// THE rank rule (contracts/sources/dedup.json; Android `ReadingRank`): one reading per measurement whichever sources
/// brought it. Readings of two sources within `window` (either way) are the same measurement, and so are two of a
/// MiniMed pump's or a Dexcom's (`fiveMinutes`: one reading every 5 minutes) within `slot` with one value (`sameMgdl`), also
/// of one same source: a pump's clock is set by hand, so one reading can be minutes apart (#315). Another value is another reading: the
/// newest is never dropped for an older one. The higher rank wins; equal ranks keep what is stored first; a
/// source re-sending its own time replaces itself, or goes when a better one has that measurement; any other source never merges with itself. A lower reading only
/// fills gaps: none between two better ones at most `gap` apart.
public enum ReadingRank {
    public static let window: TimeInterval = 120
    /// dedup.json `slot_s` and `slotSources`.
    public static let slot: TimeInterval = 150
    public static let fiveMinutes: Set<String> = [
        "minimed", "carelink", "import-carelink", "dexcom-app", DexcomShare.readingId,
    ]
    /// dedup.json `slot_mgdl`: one value, whatever unit it was shown in (mmol/L rounds to this).
    public static let sameMgdl = 1
    /// dedup.json `gap_s`.
    public static let gap: TimeInterval = 330

    /// Highest first (dedup.json `rank`).
    public enum Rank: Int, CaseIterable, Sendable, Comparable {
        case sensor, phoneApp, network, online, onlineHistory, sukrara, imported
        public static func < (a: Rank, b: Rank) -> Bool { a.rawValue < b.rawValue }

        public var name: String { String(describing: self) }
    }

    private static let ranks: [String: Rank] = [
        "libre3": .sensor, "dexcom-g7": .sensor, "dexcom-g6": .sensor, "accu-chek-smartguide": .sensor,
        "aidex-x": .sensor, "juggluco": .phoneApp, "minimed": .phoneApp, "dexcom-app": .phoneApp,
        "juggluco-lan": .network,
        "nightscout": .online, "librelinkup": .online, "carelink": .online, "dexcom-share": .online,
        "librelinkup-graph": .onlineHistory,
        "relay": .sukrara, "nearby": .sukrara,
        "import-libreview": .imported, "import-tidepool": .imported, "import-file": .imported,
        "import-carelink": .imported, "import-tandem": .imported, "import-health": .imported,
    ]

    /// `source`'s rank; an id no source declares ranks as a sensor.
    public static func of(_ source: String) -> Rank { ranks[source] ?? .sensor }

    /// One reading with where it came from.
    public struct Sourced: Equatable, Sendable {
        public var t: Date
        public var mgdl: Int
        public var source: String
        public init(t: Date, mgdl: Int, source: String) {
            self.t = t
            self.mgdl = mgdl
            self.source = source
        }
    }

    /// `a` and `b` are one measurement.
    public static func same(_ a: Sourced, _ b: Sourced) -> Bool {
        let apart = abs(a.t.timeIntervalSince(b.t))
        if fiveMinutes.contains(a.source), fiveMinutes.contains(b.source) {
            return apart <= slot && abs(a.mgdl - b.mgdl) <= sameMgdl
        }
        return a.source != b.source && apart <= window
    }

    /// Between two better readings of `pool` at most `gap` apart.
    private static func fillsNothing(_ r: Sourced, in pool: [Sourced]) -> Bool {
        let better = pool.filter { of($0.source) < of(r.source) && abs($0.t.timeIntervalSince(r.t)) <= gap }.map(\.t)
        guard let before = better.filter({ $0 <= r.t }).max(), let after = better.filter({ $0 >= r.t }).min() else {
            return false
        }
        return after.timeIntervalSince(before) <= gap
    }

    /// What a store keeps of `stored` and `incoming` (a batch, in time order).
    public static func merge(stored: [Sourced], incoming: [Sourced]) -> [Sourced] {
        var pool = stored
        let sorted = incoming.sorted {
            ($0.t, of($0.source).rawValue, $0.source) < ($1.t, of($1.source).rawValue, $1.source)
        }
        for r in sorted {
            let own = pool.contains { $0.source == r.source && $0.t == r.t }
            let near = pool.filter { same($0, r) && ($0.source != r.source || $0.t != r.t) }
            if near.contains(where: { of($0.source) < of(r.source) }) || fillsNothing(r, in: pool) {
                // sent again, and a copy of a better one: the stored one shouldn't be there either
                pool.removeAll { $0.source == r.source && $0.t == r.t }
                // nor a copy its source sent at another time: what wouldn't be stored today
                let copies = pool.filter { c in
                    c.source == r.source && abs(c.t.timeIntervalSince(r.t)) <= slot
                        && (fillsNothing(c, in: pool) || pool.contains { of($0.source) < of(c.source) && same($0, c) })
                }
                if !copies.isEmpty { pool.removeAll { copies.contains($0) } }
                continue
            }
            // its own re-send replaces it whatever equal is near
            let equals = near.filter { of($0.source) == of(r.source) }
            // relay and nearby carry the same reading: another value at its very time is the wearer's phone correcting it
            let corrected =
                of(r.source) == .sukrara && equals.contains { $0.t == r.t && $0.mgdl != r.mgdl }
                ? equals.filter { $0.t == r.t } : []
            if !own, !equals.isEmpty, corrected.isEmpty { continue }
            pool.removeAll { p in
                (p.source == r.source && p.t == r.t) || (of(p.source) > of(r.source) && near.contains(p))
                    || corrected.contains(p)
            }
            pool.append(r)
            // what filled a gap this one closes
            let closed = pool.filter {
                of($0.source) > of(r.source) && abs($0.t.timeIntervalSince(r.t)) <= gap && fillsNothing($0, in: pool)
            }
            if !closed.isEmpty { pool.removeAll { closed.contains($0) } }
        }
        return pool.sorted { ($0.t, $0.source) < ($1.t, $1.source) }
    }

    /// The readings of `incoming` (one `fiveMinutes` source's, oldest first) that aren't in `stored` (the same source's) yet: a
    /// reading read again on a clock placed another way stays the one stored, another value is another reading. A re-send
    /// of a stored time passes.
    public static func freshSlots(stored: [Reading], incoming: [Reading]) -> [Reading] {
        let held = stored.sorted { $0.t < $1.t }
        return incoming.filter { r in
            var lo = 0
            var hi = held.count
            while lo < hi {
                let mid = (lo + hi) / 2
                if held[mid].t < r.t.addingTimeInterval(-slot) { lo = mid + 1 } else { hi = mid }
            }
            let near = held[lo...].prefix { $0.t <= r.t.addingTimeInterval(slot) }
            return near.contains { $0.t == r.t } || !near.contains { abs($0.mgdl - r.mgdl) <= sameMgdl }
        }
    }
}
