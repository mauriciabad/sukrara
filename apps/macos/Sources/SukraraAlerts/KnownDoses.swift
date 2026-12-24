// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A dose of the log and what is known of its age (SPEC §1 "The clock"): `t` its time in the log, `back` how far the clock was set
/// back since it came (negative = put forward). So by the clock as it is now it was taken at `t − back`, however often the clock
/// changed. Where that isn't sure it has two answers, and **insulin counts as the younger, carbs as the older**: the mistakes to
/// avoid are *Take insulin* on top of a dose just taken, and a low quiet for carbs eaten long before.
public struct KnownDose: Codable, Equatable, Sendable {
    /// How far two clocks that agree may be apart: dated up to this ahead a dose counts, from its time on.
    static let agree: TimeInterval = 300
    /// A dose that comes as it is logged is dated at most this far from now: the time to type it in and to get here.
    static let live: TimeInterval = 120

    var kind: TreatmentKind
    var t: Date
    var back: TimeInterval = 0
    /// False: set back by at least `back`, nobody knows by how much.
    var sure = true
    /// How far this clock may be from the one that dated it: how far from now it was dated when it came, and the time nobody
    /// watched the clock since. 0 = it came as it was logged, so it was dated by this clock or by one that agreed with it.
    var late: TimeInterval = 0
    /// Insulin: the last change may have put right the clock it came `late` by, so it counts by the log.
    var byLog = false

    /// `d` of the log, come at `now`. One dated after it was taken nobody knows how long before.
    init(_ d: AlertTreatment, at now: Date) {
        kind = d.kind
        t = d.at
        let old = now.timeIntervalSince(t)
        if old < -Self.agree {
            back = -old
            sure = false
        } else if abs(old) > Self.live {
            late = abs(old)
        }
    }

    /// When the rules count it; nil = not at all.
    var at: Date? {
        if kind == .rapidInsulin { return t.addingTimeInterval(byLog ? -min(0, back) : -back) }
        guard sure else { return nil }
        return t.addingTimeInterval(late > 0 ? -max(0, back) : -back)
    }

    /// The clock was set back by `d` and says `now`; `measured` on the monotonic clock, else by at least that.
    mutating func setBack(_ d: TimeInterval, measured: Bool, at now: Date) {
        back += d
        sure = sure && measured
        byLog = d <= late + ClockWatch.tolerance && t <= now
    }

    /// The clock was put forward by `d`: right again, or only nearer. One that isn't sure goes by the log again once the clock is
    /// forward by as much as it is known to have been behind; such carbs never count again.
    mutating func putForward(_ d: TimeInterval) {
        guard sure || kind != .carbs else { return }
        let behind = back > ClockWatch.tolerance
        back -= d
        if !sure, behind, back <= ClockWatch.tolerance {
            back = 0
            sure = true
            late = 0
            byLog = false
        }
    }

    /// Nobody watched the clock for `gap`: that was time passing, or the clock put forward, right again when it was behind by less.
    mutating func away(_ gap: TimeInterval) {
        late += gap
        byLog = byLog || back <= gap + ClockWatch.tolerance
    }
}

/// The doses of the last two days as the rules count them (#359; Android's `KnownDoses` the same): a change of the clock leaves each
/// as old as it is. It goes by the dose and not by whose log this is: one that comes as it is logged was dated by a clock that
/// agrees with this one. The log keeps its times; a dose is known again by them. Saved with the engine, as the log comes after
/// the clock is looked at when Sukrara opens.
struct KnownDoses: Equatable, Sendable {
    private var known: [AlertTreatment: KnownDose] = [:]

    /// No rule looks further back than some hours; a day more, for the date set back by one.
    private static let keep: TimeInterval = 2 * 86400

    init(_ saved: [KnownDose] = []) {
        for k in saved { known[AlertTreatment(kind: k.kind, at: k.t)] = k }
    }

    var saved: [KnownDose] { known.values.sorted { ($0.t, $0.kind.rawValue) < ($1.t, $1.kind.rawValue) } }

    /// The time the rules count `d` of the log at; nil = its age isn't known.
    func at(_ d: AlertTreatment) -> Date? {
        guard let k = known[d] else { return d.at }
        return k.at
    }

    /// The log is `log` at `now`.
    mutating func log(_ log: [AlertTreatment], at now: Date) {
        add(log, at: now)
        dropOld(at: now)
    }

    /// The clock was set back by `d` (`KnownDose.setBack`). Every dose of the `log` was logged before. What is old by the new clock
    /// goes only after the move: with the date a day back, yesterday's dinner would pass for just eaten.
    mutating func setBack(_ log: [AlertTreatment], by d: TimeInterval, measured: Bool, at now: Date) {
        add(log, at: now.addingTimeInterval(d))
        for key in Array(known.keys) { known[key]?.setBack(d, measured: measured, at: now) }
        dropOld(at: now)
    }

    private mutating func add(_ log: [AlertTreatment], at now: Date) {
        for d in log where known[d] == nil { known[d] = KnownDose(d, at: now) }
    }

    /// By the later of a dose's two times: with the date ahead for a moment the last days' doses aren't forgotten.
    private mutating func dropOld(at now: Date) {
        known = known.filter { now.timeIntervalSince($0.key.at) + min(0, $0.value.back) < Self.keep }
    }

    /// The clock was put forward by `d` (`KnownDose.putForward`).
    mutating func putForward(_ d: TimeInterval) {
        for key in Array(known.keys) { known[key]?.putForward(d) }
    }

    /// Nobody watched the clock for `gap` (`KnownDose.away`): up to what clocks differ by it says nothing.
    mutating func away(_ gap: TimeInterval) {
        guard gap > KnownDose.agree else { return }
        for key in Array(known.keys) { known[key]?.away(gap) }
    }
}
