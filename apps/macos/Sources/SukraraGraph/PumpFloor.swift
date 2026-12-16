// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore

/// A stretch of the floor line (docs/50 "The chart"): only what isn't normal, each with its icon. `stopped` is also a
/// pause that ran past its set end; `flowing` is drawn only when *Insulin flowing* is on (off by default). Android
/// `FloorKind`.
public enum FloorKind: String, CaseIterable, Sendable, Codable {
    case flowing, holding, paused, stopped, limited, manual, more, less, sleep
}

/// One segment of the floor line, `start`…`end` epoch s. `icon` = the state first shows here (not a mode resuming after
/// a pause inside it): its icon goes at its start. `percent` = a manual temp basal's share of the scheduled basal.
public struct FloorSegment: Hashable, Sendable, Codable {
    public var kind: FloorKind
    public var start: Int64
    public var end: Int64
    public var icon: Bool
    public var percent: Int?

    public init(kind: FloorKind, start: Int64, end: Int64, icon: Bool, percent: Int? = nil) {
        self.kind = kind
        self.start = start
        self.end = end
        self.icon = icon
        self.percent = percent
    }
}

/// An extended bolus's slow part: from its ▼ to the slow part's end (its set end while it runs, else where it ended).
public struct ExtendedSpan: Hashable, Sendable, Codable {
    public var start: Int64
    public var end: Int64
    public var running: Bool

    public init(start: Int64, end: Int64, running: Bool) {
        self.start = start
        self.end = end
        self.running = running
    }
}

/// One state's own time, `start`…`end` epoch s: states overlap (a pause inside sport); the mode bands pick one by rank
/// (`PumpBands.resolve`). Android `StateSpan`.
public struct StateSpan: Hashable, Sendable, Codable {
    public var kind: FloorKind
    public var start: Int64
    public var end: Int64

    public init(kind: FloorKind, start: Int64, end: Int64) {
        self.kind = kind
        self.start = start
        self.end = end
    }
}

/// What the chart draws of the pump (docs/54 G3, G4, G5): the pump's own active insulin as stored (a gap stays a gap),
/// the floor line's segments, the extended boluses' stretches, every state's own spans (the mode bands), its entries on
/// the treatment row (an unconfirmed bolus, an announced meal) and the alarms with an icon there, decided once from the
/// hub's state (`PumpFloor.chart`).
public struct PumpChart: Hashable, Sendable, Codable {
    public var iob: [IobPoint]
    public var floor: [FloorSegment]
    public var extended: [ExtendedSpan]
    public var states: [StateSpan]
    public var entries: [PumpEntry]
    public var alarms: [ChartAlarm]

    public init(
        iob: [IobPoint] = [], floor: [FloorSegment] = [], extended: [ExtendedSpan] = [], states: [StateSpan] = [],
        entries: [PumpEntry] = [], alarms: [ChartAlarm] = []
    ) {
        self.iob = iob
        self.floor = floor
        self.extended = extended
        self.states = states
        self.entries = entries
        self.alarms = alarms
    }
}

/// THE floor line (contracts/graph/pump/floor.json; Android `PumpFloor` the same): the hub's intervals, modes,
/// automatic doses and status → segments, and their layout on a plot.
public enum PumpFloor {
    /// The pump holds basal back only from this long on (three whole empty 5-min slots: `PumpRate.holdS`).
    static let holdS = PumpRate.holdS

    public static func chart(_ state: PumpState, now: Int64) -> PumpChart {
        guard let st = state.status else {
            return PumpChart(iob: state.iob, alarms: PumpMarks.alarms(state.alarms, status: nil))
        }
        let decided = decide(
            st, slots: state.slots, intervals: state.intervals, modes: state.modes, iob: state.iob, now: now)
        return PumpChart(
            iob: state.iob, floor: decided.floor, extended: extended(st.bolus, now: now, boluses: state.boluses),
            states: decided.states, entries: PumpMarks.entries(st, boluses: state.boluses),
            alarms: PumpMarks.alarms(state.alarms, status: st.alarm))
    }

    /// The extended boluses' slow parts: the status's (running, or finished with its slow part) and the older ones its
    /// stored bolus details say (from the bolus's time over its minutes; one at the status's bolus time is the status's).
    static func extended(_ b: PumpBolus?, now: Int64, boluses: [PumpBolusDetail] = []) -> [ExtendedSpan] {
        let stored: [ExtendedSpan] = boluses.compactMap { d in
            guard let min = d.extMinutes, min > 0, (d.extUnits ?? 0) > 0, d.t != b?.t else { return nil }
            let end = d.t + Int64(min) * 60
            return ExtendedSpan(start: d.t, end: end, running: d.ended == nil && end > now)
        }
        return (stored + status(b, now: now)).sorted { $0.start < $1.start }
    }

    private static func status(_ b: PumpBolus?, now: Int64) -> [ExtendedSpan] {
        guard let b, let min = b.extMinutes, let end = b.end, min > 0 else { return [] }
        let start = end - Int64(min) * 60
        switch b.phase {
        case .extended: return [ExtendedSpan(start: start, end: end, running: end > now)]
        case .finished: return [ExtendedSpan(start: start, end: max(start, Swift.min(end, b.t)), running: false)]
        default: return []
        }
    }

    /// What decides one piece of time: its kind, the start of the state behind it, a manual temp's percent.
    private struct Piece: Equatable {
        var kind: FloorKind?
        var origin: Int64
        var percent: Int?
        var inferred = false
    }
    private typealias Run = (a: Int64, b: Int64, p: Piece)

    /// The floor line's segments, oldest first, from the first data to `now` (Android `PumpFloor.segments`, the same
    /// order: stopped, a pause past its set end, paused, limited, manual, more, less, sleep, holding from `holdS`,
    /// flowing where data is known; nothing where nothing is known).
    static func segments(
        _ status: PumpStatus, slots: [AutoSlot], intervals: [DeliveryInterval], modes: [PumpMode], iob: [IobPoint],
        now: Int64
    ) -> [FloorSegment] {
        decide(status, slots: slots, intervals: intervals, modes: modes, iob: iob, now: now).floor
    }

    /// The floor line's segments (`segments`) and every state's own spans (contracts/graph/pump/bands.json "states"): a
    /// piece of time lists each state running in it, in the floor's order; the floor takes the first, the bands every
    /// one (holding only where the floor shows it: 15 min and more, nothing else running).
    static func decide(
        _ status: PumpStatus, slots: [AutoSlot], intervals: [DeliveryInterval], modes: [PumpMode], iob: [IobPoint],
        now: Int64
    ) -> (floor: [FloorSegment], states: [StateSpan]) {
        let firsts = [
            iob.map(\.t).min(), slots.map(\.start).min(), intervals.map(\.start).min(), modes.map(\.start).min(),
        ]
        guard let oldest = firsts.compactMap({ $0 }).min(), oldest < now else { return ([], []) }
        // at most what the hub keeps: a state that began long ago and never ended (a source's wrong clock, an end that
        // never came) would otherwise cost a piece per 5 minutes since then, at every start (#315)
        let first = Swift.max(oldest, now - PumpFeed.keepS)
        let last = Swift.max(first, Swift.min(now, status.t))
        let auto = status.automation
        var cuts: Set<Int64> = [first, now, last]
        var s = PumpRate.slotOf(first) + PumpRate.slotS
        while s < now {
            cuts.insert(s)
            s += PumpRate.slotS
        }
        func cut(_ t: Int64?) { if let t, t > first, t < now { cuts.insert(t) } }
        for m in modes { cut(m.start); cut(m.end); cut(m.expectedEnd) }
        for i in intervals { cut(i.start); cut(i.end); cut(i.expectedEnd) }
        cut(auto?.since)
        var bySlot: [Int64: AutoSlot] = [:]
        for sl in slots { bySlot[sl.start] = sl }
        let iobSlots = Set(iob.map { PumpRate.slotOf($0.t) })
        let ivs = intervals.sorted { $0.start < $1.start }
        var next = 0
        var active: [DeliveryInterval] = []
        var seenInsulin = false
        var pieces: [Run] = []
        var spans: [FloorKind: [StateSpan]] = [:]
        let times = cuts.sorted()
        for i in 0..<(times.count - 1) {
            let a = times[i], b = times[i + 1]
            guard b > a else { continue }
            // the middle, doubled to stay whole
            let m2 = a + b
            while next < ivs.count, 2 * ivs[next].start <= m2 {
                active.append(ivs[next])
                next += 1
            }
            active.removeAll { 2 * ($0.end ?? now) <= m2 }
            let running = modes.filter { 2 * $0.start <= m2 && 2 * modeEnd($0, now: now) > m2 }
            let slot = PumpRate.slotOf(m2 / 2)
            let insulin =
                (bySlot[slot]?.units ?? 0) > 0 || active.contains { $0.kind != .suspended && ($0.rate ?? 0) > 0 }
            let known =
                2 * last > m2
                && (iobSlots.contains(slot) || bySlot[slot] != nil
                    || active.contains { $0.rate != nil || $0.kind == .suspended })
            let all = classify(
                m2, modes: running, ivs: active, auto: auto, insulin: insulin, known: known, seenInsulin: seenInsulin)
            if insulin && known { seenInsulin = true }
            pieces.append((a, b, all[0]))
            for k in Set(all.compactMap(\.kind)) where k != .holding && k != .flowing {
                if let l = spans[k]?.last, l.end == a {
                    spans[k]![spans[k]!.count - 1].end = b
                } else {
                    spans[k, default: []].append(StateSpan(kind: k, start: a, end: b))
                }
            }
        }
        // merge, then the holding rule: a hold shorter than holdS is insulin flowing
        var segs = merge(pieces)
        let runs = holdRuns(segs)
        segs = segs.enumerated().map { i, r in
            var r = r
            if r.p.kind == .holding, runs[i] < holdS { r.p.kind = .flowing }
            return r
        }
        segs = merge(segs)
        // each state wears its icon once, where it first shows: not where it resumes after a pause inside it, nor on a
        // new percent of the same manual stretch; a state that began hidden under another shows it where it appears
        var out: [FloorSegment] = []
        var shown: Set<String> = []
        for (i, r) in segs.enumerated() {
            guard let kind = r.p.kind else { continue }
            let resumes = i > 0 && segs[i - 1].b == r.a && segs[i - 1].p.kind == kind
            let icon = kind != .flowing && !resumes && shown.insert("\(kind.rawValue)@\(r.p.origin)").inserted
            out.append(FloorSegment(kind: kind, start: r.a, end: r.b, icon: icon, percent: r.p.percent))
        }
        let holds = out.filter { $0.kind == .holding }.map { StateSpan(kind: .holding, start: $0.start, end: $0.end) }
        let states = PumpBands.rank.flatMap { k in k == .holding ? holds : spans[k] ?? [] }
        return (out, states)
    }

    /// A mode runs until its end; a non-pause mode also stops at its set end; a running one until `now`.
    private static func modeEnd(_ m: PumpMode, now: Int64) -> Int64 {
        m.end ?? (m.kind != .pause ? m.expectedEnd : nil) ?? now
    }

    /// Every state running at `m2` (doubled), in the floor's order: its first is the floor line's piece.
    private static func classify(
        _ m2: Int64, modes: [PumpMode], ivs: [DeliveryInterval], auto: PumpAutomation?, insulin: Bool, known: Bool,
        seenInsulin: Bool
    ) -> [Piece] {
        func mode(_ k: ModeKind) -> PumpMode? { modes.first { $0.kind == k } }
        func suspended(_ why: [SuspendWhy?]) -> DeliveryInterval? {
            ivs.first { $0.kind == .suspended && why.contains($0.why) }
        }
        var out: [Piece] = []
        if let m = mode(.stopped) { out.append(Piece(kind: .stopped, origin: m.start)) }
        if let i = suspended([.fault]) { out.append(Piece(kind: .stopped, origin: i.start)) }
        let pause = mode(.pause)
        let byHer = suspended([.person, nil])
        let pauseOver = pause?.expectedEnd.flatMap { 2 * $0 <= m2 ? $0 : nil }
        let byHerOver = byHer?.expectedEnd.flatMap { 2 * $0 <= m2 ? $0 : nil }
        if let e = pauseOver { out.append(Piece(kind: .stopped, origin: e)) }
        if let e = byHerOver { out.append(Piece(kind: .stopped, origin: e)) }
        if let pause, pauseOver == nil { out.append(Piece(kind: .paused, origin: pause.start)) }
        if let byHer, byHerOver == nil { out.append(Piece(kind: .paused, origin: byHer.start)) }
        let since = auto?.since
        let stateNow = since.map { 2 * $0 <= m2 } ?? false
        if let m = mode(.limited) { out.append(Piece(kind: .limited, origin: m.start)) }
        if stateNow, auto?.state == .limited, let since { out.append(Piece(kind: .limited, origin: since)) }
        let temp = ivs.first { $0.kind == .temp && $0.percent != nil }
        func pct(_ v: Double?) -> Int? { v.map { Int($0.rounded()) } }
        if let m = mode(.manual) {
            out.append(Piece(kind: .manual, origin: m.start, percent: pct(m.percent ?? temp?.percent)))
        }
        if stateNow, auto?.state == .manual || auto?.state == .off, let since {
            out.append(Piece(kind: .manual, origin: since, percent: pct(temp?.percent)))
        }
        if let m = mode(.more) { out.append(Piece(kind: .more, origin: m.start)) }
        if let m = mode(.less) { out.append(Piece(kind: .less, origin: m.start)) }
        if let m = mode(.sleep) { out.append(Piece(kind: .sleep, origin: m.start)) }
        if let i = suspended([.low, .controller]) { out.append(Piece(kind: .holding, origin: i.start)) }
        // automatic at this time: the state now since it began, else (before it) assumed automatic
        let automatic: Bool =
            switch auto?.state {
            case nil: false
            case .automatic?: true
            default: since.map { 2 * $0 > m2 } ?? false
            }
        if known, !insulin, automatic, seenInsulin { out.append(Piece(kind: .holding, origin: 0, inferred: true)) }
        out.append(Piece(kind: known ? .flowing : nil, origin: 0))
        return out
    }

    private static func merge(_ pieces: [Run]) -> [Run] {
        var out: [Run] = []
        for r in pieces {
            if let l = out.last, l.b == r.a, l.p.kind == r.p.kind, l.p.percent == r.p.percent,
                l.p.origin == r.p.origin || r.p.kind == .holding || r.p.kind == .flowing || r.p.kind == nil
            {
                out[out.count - 1].b = r.b
            } else {
                // a hold the pump didn't state starts where the run starts
                var p = r.p
                if p.inferred { p.origin = r.a }
                out.append((r.a, r.b, p))
            }
        }
        return out
    }

    /// For each segment, the length of the run of holding segments it is in.
    private static func holdRuns(_ segs: [Run]) -> [Int64] {
        var out = [Int64](repeating: 0, count: segs.count)
        var i = 0
        while i < segs.count {
            guard segs[i].p.kind == .holding else {
                i += 1
                continue
            }
            var j = i
            while j + 1 < segs.count, segs[j + 1].p.kind == .holding, segs[j + 1].a == segs[j].b { j += 1 }
            for k in i...j { out[k] = segs[j].b - segs[i].a }
            i = j + 1
        }
        return out
    }

    // MARK: layout

    /// The icon's slot (dp): its box is this square, sitting on the line.
    static let iconDp: CGFloat = 10
    /// The line's thickness (dp).
    static let thickDp: CGFloat = 2.5

    /// A drawn segment: `a`…`b` pt, its icon's left edge (nil = none).
    struct Drawn: Equatable {
        var kind: FloorKind
        var a, b: CGFloat
        var percent: Int?
        var iconX: CGFloat?
    }

    /// A drawn extended stretch: `a`…`b` pt; `running` = a chevron at `b`, else a tick.
    struct Stretch: Equatable {
        var a, b: CGFloat
        var running: Bool
    }

    /// The segments of the window `from`…`end` on a plot `left`…`right` (Android `PumpFloor.layout`): clipped to the
    /// plot, a pause or stop at least 2.5 dp wide, each icon at its start or pushed right past the one before (never
    /// past its own end); a segment cut by the window's start shows its icon there. `flow` = insulin flowing drawn.
    static func layout(
        _ segs: [FloorSegment], from: Int64, end: Int64, left: CGFloat, right: CGFloat, d: CGFloat, flow: Bool
    ) -> [Drawn] {
        let span = CGFloat(max(1, end - from))
        func x(_ t: Int64) -> CGFloat { left + CGFloat(t - from) / span * (right - left) }
        let gh = iconDp * d
        var lastEnd = -CGFloat.infinity
        var out: [Drawn] = []
        for s in segs {
            guard s.end > from, s.start < end else { continue }
            if s.kind == .flowing && !flow { continue }
            guard x(s.end) > left + 0.5 * d else { continue }
            var a = max(left, x(s.start)), b = min(right, x(s.end))
            if s.kind == .paused || s.kind == .stopped, b - a < 2.5 * d {
                let m = (a + b) / 2
                a = max(left, m - 1.25 * d)
                b = min(right, m + 1.25 * d)
            }
            var iconX: CGFloat?
            if s.kind != .flowing, s.icon || s.start < from {
                var gx = a - gh * 0.1
                if gx < lastEnd + 1 * d { gx = lastEnd + 1 * d }
                if gx < b {
                    iconX = gx
                    lastEnd = gx + gh
                }
            }
            out.append(Drawn(kind: s.kind, a: a, b: b, percent: s.percent, iconX: iconX))
        }
        return out
    }

    /// The extended stretches of the window: from the ▼ to the plot's edge while it runs past the window, else its end.
    static func stretches(
        _ spans: [ExtendedSpan], from: Int64, end: Int64, left: CGFloat, right: CGFloat, d: CGFloat
    ) -> [Stretch] {
        let span = CGFloat(max(1, end - from))
        func x(_ t: Int64) -> CGFloat { left + CGFloat(t - from) / span * (right - left) }
        return spans.compactMap { e in
            guard e.end > from, e.start < end else { return nil }
            let running = e.running && e.end > end
            let a = max(left, x(e.start)), b = running ? right : min(right, x(e.end))
            return b - a <= 1 * d ? nil : Stretch(a: a, b: b, running: running)
        }
    }
}
