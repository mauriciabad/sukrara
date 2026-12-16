// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

// THE pump hub's rules (contracts/pump/README.md "The hub"; cases/hub.json; Android's PumpHub the same): what each
// attached source said (`PumpFeed`), which one is read (`PumpPick`), how fresh it is (`PumpFresh`) and what the
// renderer reads (`PumpState`, `PumpNow`). `AppModel.pump` runs them.

/// Pump freshness, by the source's own cadence and delay: struck apart from glucose (its own time).
public enum PumpFresh {
    /// Never old before 5 min (glucose's floor).
    public static let floorS: Int64 = 300
    /// A status on time never turns old before the next arrives (glucose's margin, contracts/graph/freshness).
    public static let marginS: Int64 = 60
    /// Lost from 1 h (Nightscout's urgent "Last Clock"), or twice the old step for a slow source.
    public static let lostS: Int64 = 3600

    public static func staleAfterS(everyS: Int64, delayS: Int64) -> Int64 { max(floorS, everyS + delayS + marginS) }
    public static func lostAfterS(_ staleS: Int64) -> Int64 { max(lostS, 2 * staleS) }

    /// The link of a status last heard at `t`: fresh, old from `staleAfterS`, lost from `lostAfterS`.
    public static func link(_ now: Int64, t: Int64, info: PumpSourceInfo) -> PumpLink {
        let stale = staleAfterS(everyS: info.everyS, delayS: info.delayS)
        let age = now - t
        if age >= lostAfterS(stale) { return .lost }
        return age >= stale ? .old : .fresh
    }
}

/// Everything one source said, kept for `keepS`, only what its `PumpCaps` can say.
public struct PumpFeed: Hashable, Sendable {
    /// 15 days: her typical peak looks 14 days back, her usual 7.
    public static let keepS: Int64 = 15 * 86_400

    public var info: PumpSourceInfo
    public var status: PumpStatus?
    public var iob: [IobPoint] = []
    public var doses: [AutoDose] = []
    public var intervals: [DeliveryInterval] = []
    public var modes: [PumpMode] = []
    public var parts: [PumpPart] = []
    public var alarms: [PumpAlarm] = []
    public var maxBasal: Double?
    public var boluses: [PumpBolusDetail] = []

    public init(info: PumpSourceInfo, status: PumpStatus? = nil) {
        self.info = info
        self.status = status
    }

    /// `u` merged in (its keys replace, `covers` clears its span first), older than `keepS` dropped.
    public func apply(_ u: PumpUpdate, now: Int64) -> PumpFeed { merge(accept(u)).window(now) }

    /// `u` as this source can say it (`PumpCaps`): what the hub merges and the stores keep (contracts/pump/README.md
    /// "The stores"). Accepting an accepted update changes nothing.
    public func accept(_ u: PumpUpdate) -> PumpUpdate {
        let caps = info.caps
        // two doses of one kind at one time in a batch are one (a source without the split: basal and bolus add up)
        var summed: [Pair: Double] = [:]
        var order: [Pair] = []
        for d in u.doses.compactMap(dose) {
            let k = Pair(t: d.t, bolus: d.bolus)
            if summed[k] == nil { order.append(k) }
            summed[k, default: 0] += d.units
        }
        var a = u
        a.status = u.status.map(status)
        a.iob = caps.sendsIob ? u.iob.map { IobPoint(t: $0.t, units: minus($0.units)) } : []
        a.doses = order.map { AutoDose(t: $0.t, units: summed[$0]!, bolus: $0.bolus) }
        a.intervals = u.intervals.map(interval)
        a.maxBasal = caps.sendsMax ? u.maxBasal : nil
        return a
    }

    /// Accepted `u` merged in with no age limit (the stores keep everything, as readings): its keys replace, its
    /// `covers` clears the span's doses, intervals and bolus details it lacks first (`PumpSpan`); an imported history's,
    /// everything there (its report lists all of it, so importing again leaves no row placed at another time).
    public func merge(_ u: PumpUpdate) -> PumpFeed {
        func out(_ t: Int64) -> Bool { u.covers.map { t < $0.from || t > $0.to } ?? true }
        func said(_ t: Int64) -> Bool { info.rank != .imported || out(t) }
        var f = self
        if let s = u.status { f.status = s }
        f.iob = Self.merge(iob.filter { said($0.t) }, u.iob, key: \.t, time: \.t)
        f.doses = Self.merge(doses.filter { out($0.t) }, u.doses, key: { Pair(t: $0.t, bolus: $0.bolus) }, time: \.t)
        f.intervals = Self.merge(intervals.filter { out($0.start) }, u.intervals, key: \.start, time: \.start)
        f.modes = Self.merge(modes.filter { said($0.start) }, u.modes, key: \.id, time: \.start)
        f.parts = Self.merge(
            parts.filter { said($0.start) }, u.parts, key: { PartKey(kind: $0.kind, start: $0.start) }, time: \.start)
        f.alarms = Self.merge(
            alarms.filter { said($0.t) }, u.alarms, key: { AlarmKey(kind: $0.kind, t: $0.t) }, time: \.t)
        f.maxBasal = info.caps.sendsMax ? (u.maxBasal ?? maxBasal) : nil
        f.boluses = Self.merge(boluses.filter { out($0.t) }, u.boluses, key: \.record, time: \.t)
        return f
    }

    /// What the hub keeps at `now`: `keepS` of rows, intervals, modes and alarms still running or ending inside it,
    /// each part kind's newest session.
    public func window(_ now: Int64) -> PumpFeed {
        let from = now - Self.keepS
        var f = self
        f.iob = iob.filter { $0.t >= from }
        f.doses = doses.filter { $0.t >= from }
        f.intervals = intervals.filter { ($0.end ?? now) >= from }
        f.modes = modes.filter { ($0.end ?? now) >= from }
        f.parts = Self.keepParts(parts, from: from)
        f.alarms = alarms.filter { ($0.cleared ?? now) >= from }
        f.boluses = boluses.filter { $0.t >= from }
        return f
    }

    /// This feed as one update: the stores' replay, which `apply` turns back into the same feed.
    public func toUpdate() -> PumpUpdate {
        PumpUpdate(
            status: status, iob: iob, doses: doses, intervals: intervals, modes: modes, parts: parts, alarms: alarms,
            maxBasal: maxBasal, boluses: boluses)
    }

    struct Pair: Hashable {
        var t: Int64
        var bolus: Bool
    }
    struct PartKey: Hashable {
        var kind: PartKind
        var start: Int64
    }
    struct AlarmKey: Hashable {
        var kind: AlarmKind
        var t: Int64
    }

    /// No minus unless the source sends one.
    private func minus(_ units: Double) -> Double { info.caps.sendsMinus ? units : max(0, units) }

    private func status(_ s: PumpStatus) -> PumpStatus {
        let caps = info.caps
        var s = s
        if !caps.liveRate { s.delivery?.rate = nil }
        if !caps.sendsIob {
            s.iob = nil
        } else if let units = s.iob?.units {
            s.iob?.units = minus(units)
        }
        if !caps.liveBolus, let b = s.bolus, [.starting, .delivering, .extended].contains(b.phase) { s.bolus = nil }
        return s
    }

    /// A rate source's auto basal is in its rates, never also in slots; without the split every dose is basal.
    private func dose(_ d: AutoDose) -> AutoDose? {
        let bolus = d.bolus && info.caps.separatesAutoBoluses
        if info.caps.liveRate && !bolus { return nil }
        return AutoDose(t: d.t, units: d.units, bolus: bolus)
    }

    /// A dose-only source's intervals say the kind only: its insulin is in the slots.
    private func interval(_ i: DeliveryInterval) -> DeliveryInterval {
        guard !info.caps.liveRate else { return i }
        var i = i
        i.rate = nil
        i.percent = nil
        i.units = nil
        return i
    }

    static func merge<T, K: Hashable>(_ old: [T], _ new: [T], key: (T) -> K, time: (T) -> Int64) -> [T] {
        guard !new.isEmpty else { return old }
        var m: [K: T] = [:]
        var order: [K] = []
        for x in old + new {
            let k = key(x)
            if m[k] == nil { order.append(k) }
            m[k] = x
        }
        return order.map { m[$0]! }.enumerated().sorted { a, b in
            time(a.element) != time(b.element) ? time(a.element) < time(b.element) : a.offset < b.offset
        }.map(\.element)
    }

    /// Each kind's newest session always stays (a 7-day set started long ago still counts its days).
    static func keepParts(_ parts: [PumpPart], from: Int64) -> [PumpPart] {
        var newest: [PartKind: Int64] = [:]
        for p in parts { newest[p.kind] = max(newest[p.kind] ?? .min, p.start) }
        return parts.filter { $0.start >= from || newest[$0.kind] == $0.start }
    }
}

/// Which source the hub reads: the highest-ranked fresh one; with none fresh, the one heard last. An imported history
/// (`PumpRank.imported`) is never read on its own: it fills the time before the read source's data (`PumpHistory`).
public enum PumpPick {
    public static func pick(_ now: Int64, feeds all: [PumpFeed]) -> PumpFeed? {
        let feeds = all.filter { $0.info.rank != .imported }
        let heard = feeds.filter { $0.status != nil }
        let fresh = heard.filter { PumpFresh.link(now, t: $0.status!.t, info: $0.info) == .fresh }
        if !fresh.isEmpty {
            return fresh.min { a, b in
                a.info.rank != b.info.rank ? a.info.rank < b.info.rank : a.status!.t > b.status!.t
            }
        }
        if !heard.isEmpty {
            return heard.min { a, b in
                a.status!.t != b.status!.t ? a.status!.t > b.status!.t : a.info.rank < b.info.rank
            }
        }
        return feeds.min { $0.info.rank < $1.info.rank }
    }
}

/// An imported pump history (Android's Import history from Tidepool, rank `imported`) under the source the hub reads
/// (contracts/pump/README.md "Imported history"; cases/hub.json `history`): its rows from before the read source's first
/// insulin row (`cut`: active insulin, automatic doses, delivery intervals, bolus details) fill that time, an interval
/// crossing it ends there. After it only the read source speaks, so nothing counts twice; a read source with no insulin
/// rows yet takes the whole history.
public enum PumpHistory {
    /// Where the read source's own insulin data starts; nil = it has none.
    public static func cut(_ f: PumpFeed) -> Int64? {
        [
            f.iob.map(\.t).min(), f.doses.map(\.t).min(), f.intervals.map(\.start).min(), f.boluses.map(\.t).min(),
        ].compactMap { $0 }.min()
    }

    /// Where `f`'s insulin data ends: its newest insulin row; nil = it has none.
    static func reach(_ f: PumpFeed) -> Int64? {
        [
            f.iob.map(\.t).max(), f.doses.map(\.t).max(), f.intervals.map(\.start).max(), f.boluses.map(\.t).max(),
        ].compactMap { $0 }.max()
    }

    /// `read` with `imported` histories' rows before its `cut` under it, every series oldest first. Two histories of
    /// one pump (Tidepool's and Tandem Source's) never both speak for a moment: the one reaching later goes first, each
    /// next one only before what is already there.
    public static func under(_ read: PumpFeed, imported: [PumpFeed]) -> PumpFeed {
        imported.sorted { a, b in
            let ra = reach(a) ?? .min
            let rb = reach(b) ?? .min
            return ra != rb ? ra > rb : a.info.id < b.info.id
        }.reduce(read) { layer($0, $1) }
    }

    /// `read` with `h`'s rows before its `cut` under it, an interval or mode crossing the cut ending there.
    static func layer(_ read: PumpFeed, _ h: PumpFeed) -> PumpFeed {
        let cut = cut(read) ?? Int64.max
        func ends(_ end: Int64?) -> Int64 { end.map { min($0, cut) } ?? cut }
        var f = read
        f.iob += h.iob.filter { $0.t < cut }
        f.doses += h.doses.filter { $0.t < cut }
        f.intervals += h.intervals.filter { $0.start < cut }.map { i in
            var i = i
            i.end = ends(i.end)
            return i
        }
        f.modes += h.modes.filter { $0.start < cut }.map { m in
            var m = m
            m.end = ends(m.end)
            return m
        }
        f.parts += h.parts.filter { $0.start < cut }
        f.alarms += h.alarms.filter { $0.t < cut }
        f.boluses += h.boluses.filter { $0.t < cut }
        f.iob.sort { $0.t < $1.t }
        f.doses.sort { $0.t < $1.t }
        f.intervals.sort { $0.start < $1.start }
        f.modes.sort { $0.start < $1.start }
        f.parts.sort { $0.start < $1.start }
        f.alarms.sort { $0.t < $1.t }
        f.boluses.sort { $0.t < $1.t }
        return f
    }
}

/// One pump read by two sources (contracts/pump/README.md "One pump, two sources"; cases/hub.json `kin`): AAPS's
/// broadcast on an Android phone and the Nightscout site it uploads to (`PumpSourceInfo.system`). The hub reads one of
/// them (`PumpPick`); its kin only fills what the read one doesn't say, so nothing counts twice: the kin's rows from
/// before the read source's first insulin row (`PumpHistory.cut`), a series the read source has no row of at all whole,
/// and its status's empty parts. A Mac never holds two sources of one system today; the rule is the same.
public enum PumpKin {
    public static func same(_ a: PumpFeed, _ b: PumpFeed) -> Bool {
        a.info.system != nil && a.info.system == b.info.system
    }

    /// `read` with its `kin`'s rows and status parts where it says none.
    public static func with(_ read: PumpFeed, kin: [PumpFeed]) -> PumpFeed {
        if kin.isEmpty { return read }
        let cut = PumpHistory.cut(read) ?? Int64.max
        func fill<T>(_ own: [T], _ all: (PumpFeed) -> [T], _ t: (T) -> Int64) -> [T] {
            let theirs = kin.flatMap(all)
            return (own.isEmpty ? theirs : theirs.filter { t($0) < cut } + own).sorted { t($0) < t($1) }
        }
        var f = read
        f.iob = fill(read.iob, \.iob, \.t)
        f.doses = fill(read.doses, \.doses, \.t)
        if read.intervals.isEmpty {
            f.intervals = kin.flatMap(\.intervals).sorted { $0.start < $1.start }
        } else {
            let before = kin.flatMap(\.intervals).filter { $0.start < cut }.map { i in
                var i = i
                if i.end == nil || i.end! > cut { i.end = cut }
                return i
            }
            f.intervals = (before + read.intervals).sorted { $0.start < $1.start }
        }
        f.modes = fill(read.modes, \.modes, \.start)
        f.parts = fill(read.parts, \.parts, \.start)
        f.alarms = fill(read.alarms, \.alarms, \.t)
        f.maxBasal = read.maxBasal ?? kin.compactMap(\.maxBasal).first
        f.boluses = fill(read.boluses, \.boluses, \.t)
        if var s = read.status, let k = kin.compactMap(\.status).max(by: { $0.t < $1.t }) {
            let a = s.automation
            let b = k.automation
            if a == nil || a?.state == .unknown {
                s.automation = b.flatMap { $0.state != .unknown ? $0 : nil } ?? a ?? b
            } else if let b, b.state != .unknown, let a, b.t > a.t {
                s.automation = b
            }
            s.model = s.model ?? k.model
            s.insulin = s.insulin ?? k.insulin
            s.battery = s.battery ?? k.battery
            s.controller = s.controller ?? k.controller
            s.alarm = s.alarm ?? k.alarm
            f.status = s
        }
        return f
    }
}

/// The pump logic's settings: S1 makes them settings; until then the defaults (docs/54 A2).
public struct PumpParams: Hashable, Sendable {
    /// The rate's window, minutes.
    public var windowMin = 30
    /// Automatic boluses count in the rate and her usual.
    public var corrections = true
    /// The shape's scale, with the days her usual and her typical peak count.
    public var scale: PumpScale
    /// When a day starts, minutes after midnight (`alerts.night.to`).
    public var dayStartMin = 420
    public var zone = TimeZone.current
    /// Her set settings: the site badge's type and length (`PumpSets`).
    public var sets = SetConfig()

    public init(
        windowMin: Int = 30, corrections: Bool = true, scale: PumpScale = PumpScale(), dayStartMin: Int = 420,
        zone: TimeZone = .current, sets: SetConfig = SetConfig()
    ) {
        self.sets = sets
        self.windowMin = windowMin
        self.corrections = corrections
        self.scale = scale
        self.dayStartMin = dayStartMin
        self.zone = zone
    }
}

/// What the hub reads now: the chosen source and its data, every series oldest first. `slots` are `doses` grouped
/// (`PumpRate.slots`). `attached` lists every attached source id, the chosen one first.
public struct PumpState: Hashable, Sendable {
    public var source: PumpSourceInfo?
    public var status: PumpStatus?
    public var iob: [IobPoint] = []
    public var doses: [AutoDose] = []
    public var slots: [AutoSlot] = []
    public var intervals: [DeliveryInterval] = []
    public var modes: [PumpMode] = []
    public var parts: [PumpPart] = []
    public var alarms: [PumpAlarm] = []
    public var maxBasal: Double?
    public var attached: [String] = []
    /// The bolus details of the chosen source (its boluses' marks: delivered of programmed, extended, unconfirmed).
    public var boluses: [PumpBolusDetail] = []

    public static let none = PumpState()

    public init() {}

    /// `s` with the newest active insulin `f` knows: a point of the series newer than the status's own wins, with its own
    /// time (MiniMed Mobile's notification says the number every 5 min, the rest comes from CareLink: #315). The status's
    /// `t` stays: the rate, the modes and the parts are as old as they are.
    private static func newestIob(_ s: PumpStatus, _ f: PumpFeed) -> PumpStatus {
        guard let p = f.iob.last, let own = s.iob, p.t > own.t else { return s }
        var s = s
        s.iob = PumpIob(units: p.units, counts: own.counts, t: p.t)
        return s
    }

    /// The state of the feed `PumpPick` chooses at `now`.
    public static func of(_ now: Int64, feeds: [PumpFeed]) -> PumpState {
        guard let read = PumpPick.pick(now, feeds: feeds) else { return .none }
        let kin = PumpKin.with(
            read, kin: feeds.filter { $0 != read && $0.info.rank != .imported && PumpKin.same($0, read) })
        let f = PumpHistory.under(kin, imported: feeds.filter { $0.info.rank == .imported })
        var s = PumpState()
        s.source = f.info
        s.status = f.status.map { newestIob($0, f) }
        s.iob = f.iob
        s.doses = f.doses
        s.slots = PumpRate.slots(f.doses)
        s.intervals = f.intervals
        s.modes = f.modes
        s.parts = f.parts
        s.alarms = f.alarms
        s.maxBasal = f.maxBasal
        s.boluses = f.boluses
        s.attached =
            [f.info.id] + feeds.filter { $0.info.id != f.info.id }.sorted { $0.info.rank < $1.info.rank }.map(\.info.id)
        return s
    }

    /// The link now; nil = nothing heard yet.
    public func link(_ now: Int64) -> PumpLink? {
        guard let source, let status else { return nil }
        return PumpFresh.link(now, t: status.t, info: source)
    }

    /// The A1 logic on this state at `now`; nil = no source, or nothing heard yet.
    public func now(_ now: Int64, params: PumpParams = PumpParams(), treatment: PumpOverride? = nil) -> PumpNow? {
        guard let src = source, let st = status else { return nil }
        // a follower's `sukrara` source carries the wearer's usual and peak: a week it may not have (cases/hub.json `said`)
        let usual =
            st.usual
            ?? PumpUsual.uh(
                now, slots: slots, intervals: intervals, corrections: params.corrections,
                days: params.scale.used.tipDays)
        return PumpNow(
            link: PumpFresh.link(now, t: st.t, info: src),
            ageS: now - st.t,
            rate: rate(now, st, src, params),
            usual: usual,
            full: params.scale.tip(usual),
            peak: st.peak
                ?? PumpPeak.typical(
                    iob, now: now, dayStartMin: params.dayStartMin, zone: params.zone,
                    days: params.scale.used.colourDays),
            overrides: PumpOverrides.active(now, status: st, modes: modes, treatment: treatment),
            modes: modes.filter { $0.start <= now && ($0.end.map { $0 > now } ?? true) },
            bolus: st.bolus,
            iob: st.iob,
            alarm: st.alarm.flatMap { $0.cleared == nil ? $0 : nil })
    }

    /// `PumpRate.now` with the rate's window at the last contact: old data shows the last rate known (struck, with
    /// its age), not a window emptied by the missing data; the flow stays at `now` (a pause runs out by the clock).
    private func rate(_ now: Int64, _ st: PumpStatus, _ src: PumpSourceInfo, _ params: PumpParams) -> PumpRateNow {
        let flow = PumpRate.flow(now, status: st, modes: modes, slots: slots, intervals: intervals)
        guard flow == .flowing else { return PumpRateNow(uh: 0, flow: flow) }
        let uh = PumpRate.uh(
            min(now, st.t), status: st, slots: slots, windowMin: params.windowMin, corrections: params.corrections,
            bolusWindowMin: src.bolusWindowMin, liveRate: src.caps.liveRate)
        return PumpRateNow(uh: uh, flow: flow)
    }
}

/// The A1 logic at one moment: what every pump surface draws (G milestones).
public struct PumpNow: Hashable, Sendable {
    public var link: PumpLink
    /// Seconds since the source's last contact.
    public var ageS: Int64
    public var rate: PumpRateNow
    /// Her usual, u/h; nil = under a day of data.
    public var usual: Double?
    /// *Full at*, u/h; nil = no scale (the neutral form).
    public var full: Double?
    /// Her typical peak, units (the fill's scale).
    public var peak: Double
    public var overrides: [PumpOverride]
    /// The modes running now, oldest first.
    public var modes: [PumpMode]
    public var bolus: PumpBolus?
    public var iob: PumpIob?
    /// The pump's alarm while not cleared.
    public var alarm: PumpAlarm?
}

/// THE pump hub: every attached source's feed, and the state of the one `PumpPick` chooses. A value: `AppModel` holds
/// it (its `pump` is observed), applies each source's updates and re-picks every minute.
public struct PumpHub: Hashable, Sendable {
    public private(set) var feeds: [String: PumpFeed] = [:]
    /// The order sources were attached in (ties keep it).
    private var order: [String] = []

    public init() {}

    /// A source starts feeding: its earlier data, if the same id was attached, goes.
    public mutating func attach(_ info: PumpSourceInfo) {
        feeds[info.id] = PumpFeed(info: info)
        order.removeAll { $0 == info.id }
        order.append(info.id)
    }

    /// A stored source replayed (at start, or as it attaches): its feed from the stores' rows (`PumpStoring.replay`).
    public mutating func seed(_ info: PumpSourceInfo, _ u: PumpUpdate?, now: Int64) {
        feeds[info.id] = u.map { PumpFeed(info: info).apply($0, now: now) } ?? PumpFeed(info: info)
        if !order.contains(info.id) { order.append(info.id) }
    }

    public mutating func apply(_ u: PumpUpdate, from id: String, now: Int64) {
        guard let f = feeds[id] else { return }
        feeds[id] = f.apply(u, now: now)
    }

    public mutating func detach(_ id: String) {
        feeds[id] = nil
        order.removeAll { $0 == id }
    }

    /// What every surface reads: only the pumps known to be the person's whose glucose shows (`PumpPerson`). `madeUp`: a
    /// debug build's made-up pump, shown with anyone's.
    public func state(_ now: Int64, glucose: PumpGlucose?, madeUp: Set<String> = []) -> PumpState {
        PumpState.of(
            now,
            feeds: order.filter { madeUp.contains($0) || PumpPerson.shows($0, glucose) }.compactMap { feeds[$0] })
    }
}
