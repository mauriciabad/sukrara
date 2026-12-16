// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// When everything a CareLink answer lists happened (docs/51 "Clocks", contracts/sources/carelink: display.json,
/// clock.json, days.json; Android `CareLinkStamps`). The pump stamps it all with its own clock, set by hand, and says no
/// zone. Nothing here depends on knowing that clock exactly: what was placed stays, what is new follows it by what the
/// stamps say. No reading or dose is ever left out because its time isn't sure, but readings an answer lists on two
/// clocks in no order.
enum CareLinkStamps {
    /// An entry may look this far past the upload that brought it (the clock's slack), never more.
    static let top = 120
    /// A pump on the right time of its zone is whole quarter hours from UTC.
    static let zoneStep = 900
    /// Drift and delay: a clock this close to a quarter hour, or to the last answer's, is that one.
    static let clockSlack = 90
    /// An answer older than this says nothing of the clock now.
    static let old = 3600
    /// Two uploads at least this far apart that both say the pump is behind: its clock was set back.
    static let lateAgain = 120
    static let day = 86_400
    /// The sensor's reading every 5 minutes.
    static let step = 300
    static let sameEntry = CareLink.sameEntry
    /// Two readings of an answer are further apart than this (closer ones could be one: `ReadingRank.slot`).
    static let slot = 150
    /// More stamps closer than that: two clocks' stamps mixed in one list, in no order that tells them apart.
    static let shortMax = 3
    /// The newest reading is at most this old in an upload (5 minutes, and about 80 s to get there).
    static let fresh = 400
    /// A stamp CareLink rewrote before the anchor shows the new clock: this far off its twin at most.
    static let twinMax = 3 * 3600

    /// The multiple of `step` nearest to `x`, half up.
    static func nearest(_ x: Double, _ step: Int) -> Int { Int((x / Double(step) + 0.5).rounded(.down)) * step }

    /// A clock's offset as it is used: a whole quarter hour when within `clockSlack` of one, else whole minutes.
    static func snap(_ x: Double) -> Int {
        let q = nearest(x, zoneStep)
        return abs(x - Double(q)) <= Double(clockSlack) ? q : nearest(x, 60)
    }

    /// An answer's times (s): the last upload on the server's clock and on the phone's, and the pump's own.
    struct Upload {
        var server: Double
        var conduit: Int
        /// `lastSG`'s stamp, the pump's newest reading; nil = the blank answer (nothing new).
        var lastT: Int?
        /// The pump's own clock at its last status: `medicalDeviceTime` (ms of its local time read as UTC), else
        /// `activeInsulin.datetime`.
        var pump: Double?
        /// The server time that status came in (`lastMedicalDeviceDataUpdateServerTime`), nil = the upload's.
        var heard: Double?
        /// That status is the last answer's again: the pump is away from the phone, which uploads on.
        var stands = false

        /// When it was said what the pump's clock is now: by a reading, or (no sensor) by a status with its own server
        /// time; nil = nothing said it.
        var told: Int? {
            if lastT != nil { return Int(server) }
            guard pump != nil, let heard else { return nil }
            return Int(min(heard, server))
        }
    }

    /// The pump's clock in an answer: what turns its stamps into UTC, another it may be on, and what to keep of it.
    struct ClockNow {
        var offset: Int
        var other: Int?
        var late: CareLinkLate?
    }

    /// What turns the pump's stamps into UTC now. The pump's own clock at its last status against the server time that
    /// status came in: a delay only makes the pump look behind, so it is at most that. A status that `stands` says
    /// nothing new. The last answer's clock stays while it is within `clockSlack` of it. Further ahead: the pump's
    /// clock was set forward, for sure. Further behind: it was set back, or this status came late; with a reading it
    /// counts at once when no status is that late (a quarter hour), when the last answer is too old to go by (`old`),
    /// or when the newest reading (pinned at `lastPin`) has no place after the last one (`newestPin`) on the old clock;
    /// else when the next upload says the same.
    static func clockNow(_ u: Upload, _ clocks: CareLinkClocks, newestPin: Int?, lastPin: Int?) -> ClockNow {
        let phone = snap(u.server - Double(u.conduit))
        let last = clocks.anchors.last?.offset
        if let last, u.stands { return ClockNow(offset: last, late: clocks.late) }
        guard u.told != nil else {
            // blank, and no status of its own time: nothing new
            return last.map { ClockNow(offset: $0, late: clocks.late) } ?? ClockNow(offset: phone)
        }
        let most: Double
        if let t = u.lastT {
            let age = u.server - Double(t)
            // else it is not the clock its readings are on
            guard let pump = u.pump, (-Double(top)...Double(day)).contains(pump - Double(t)) else {
                // only the phone's zone to go by; a newest reading in the future tells it is another one's
                for o in [last, phone].compactMap({ $0 })
                where (-Double(clockSlack)...Double(CareLink.sinceSlack)).contains(age - Double(o)) {
                    return ClockNow(offset: o)
                }
                return ClockNow(offset: Double(t + phone) <= u.server ? phone : snap(age))
            }
            most = min((u.heard ?? u.server) - pump, age)
        } else if let pump = u.pump, let heard = u.heard {
            most = heard - pump
        } else {
            return ClockNow(offset: last ?? phone)
        }
        guard let anchor = clocks.anchors.last, let last else { return ClockNow(offset: snap(most)) }
        if abs(most - Double(last)) <= Double(clockSlack) { return ClockNow(offset: last) }
        if most < Double(last) { return ClockNow(offset: snap(most)) }
        let upload = Int(u.server)
        if u.lastT != nil, most - Double(last) >= Double(zoneStep - clockSlack) || upload - anchor.last > old {
            return ClockNow(offset: snap(most))
        }
        if let t = u.lastT, let newestPin, lastPin != newestPin, t + last <= newestPin + slot {
            return ClockNow(offset: snap(most))
        }
        if let late = clocks.late {
            if upload - late.upload < lateAgain { return ClockNow(offset: last, other: snap(most), late: late) }
            if abs(most - Double(late.offset)) <= Double(clockSlack) {
                return ClockNow(offset: snap(min(most, Double(late.offset))))
            }
        }
        return ClockNow(
            offset: last, other: snap(most), late: CareLinkLate(offset: Int(most.rounded(.down)), upload: upload))
    }

    /// One entry of `sgs` while it is placed: its stamp, its mg/dL (nil = no reading there), its time (`was`: pinned).
    final class Row {
        let t0: Int
        let mgdl: Int?
        let key: String?
        var t: Int?
        var was = false

        init(t0: Int, mgdl: Int?) {
            self.t0 = t0
            self.mgdl = mgdl
            key = mgdl.map { "SG|\(t0)|\($0)" }  // card-ok: a pin's key, never shown
        }
    }

    /// Every reading's time; returns the doubtful span's end. `rows` in the answer's order, `newest` = `lastSG`'s row. A
    /// stamp seen before (`sg`, the readings' pins) keeps its time; a stamp CareLink wrote again on the pump's new clock
    /// (one of the first `near` of `offsets`) is its reading; new ones follow the last placed one by what their stamps
    /// say, so nothing depends on how exactly this answer's clock is known. Where the clock changed between them, the
    /// step that makes the sensor's 5 minutes out of it takes the change. Never two within `slot` of each other, never
    /// the newest left out. `steady`: the pump's clock is the last answer's.
    static func placeReadings(
        _ rows: [Row], newest: Row?, sg: [String: Int], offsets: [Int], near: Int, steady: Bool, upload: Int, doubt: Int
    ) -> Int {
        let now = offsets[0]
        var cut = doubt
        let newestPin = sg.values.max()
        let here = Set(rows.compactMap(\.key))
        var taken = Set<Int>()
        func take(_ r: Row, _ t: Int, was: Bool) {
            r.t = t
            r.was = was
            taken.insert(t)
        }
        // lastSG is the newest: an older reading's stamp and value again (an hour set back) isn't it
        func may(_ r: Row, _ t: Int) -> Bool {
            !taken.contains(t) && !(r === newest && newestPin.map { t < $0 - slot } ?? false)
        }
        func free(_ t: Int) -> Bool { !taken.contains { abs($0 - t) <= slot } }
        for r in rows {
            if let k = r.key, let t = sg[k], may(r, t) { take(r, t, was: true) }
        }
        let gone: [(t0: Int, mgdl: Int, t: Int)] = sg.compactMap { k, t in
            let f = k.split(separator: "|")
            guard !here.contains(k), f.count > 2, let t0 = Int(f[1]), let v = Int(f[2]) else { return nil }
            return (t0, v, t)
        }
        if !gone.isEmpty {
            for r in rows where r.t == nil && r.mgdl != nil {
                var again: (far: Int, t: Int)?
                for g in gone where g.mgdl == r.mgdl && !taken.contains(g.t) {
                    for o in offsets.prefix(near) {
                        let x = (far: abs(r.t0 + o - g.t), t: g.t)
                        if x.far <= clockSlack, again.map({ x < $0 }) ?? true { again = x }
                    }
                }
                if let again {
                    if may(r, again.t) { take(r, again.t, was: true) }
                } else if steady, let g = gone.first(where: { $0.t0 == r.t0 && !taken.contains($0.t) }), may(r, g.t) {
                    // the same stamp with another value: CareLink corrected it
                    take(r, g.t, was: false)
                }
            }
        }
        let left = rows.lastIndex { $0.t != nil }
        var tail = Array(rows[(left.map { $0 + 1 } ?? 0)...])
        var latest = upload
        if let newest {
            // what the list has after the newest is on an earlier clock
            latest = newest.t0 + now
            tail = tail.firstIndex { $0 === newest }.map { Array(tail[...$0]) } ?? []
        }
        // where there was no reading, nothing to place
        if left != nil { tail = tail.filter { $0.mgdl != nil } }
        if !tail.isEmpty {
            cut = placeTail(tail, after: left.map { rows[$0] }, newest, now, upload, cut, free) {
                take($0, $1, was: false)
            }
        }
        // what else is new among readings placed before: in the hole between its neighbours, else on the clock now
        for i in rows.indices {
            let r = rows[i]
            if r.t != nil || r.mgdl == nil || r === newest { continue }
            let by = [rows[..<i].last { $0.t != nil }, rows[(i + 1)...].first { $0.t != nil }].compactMap { $0 }
            let at = (by.map { $0.t! - $0.t0 } + offsets).map { r.t0 + $0 }.first { $0 <= latest && free($0) }
            if let at, at > cut { take(r, at, was: false) }
        }
        if let newest {
            let t = newest.t ?? newest.t0 + now
            newest.t = t
            let most = max(taken.filter { $0 != t }.max() ?? .min, sg.values.filter { $0 != t }.max() ?? .min)
            if !newest.was, t != newestPin, most != .min, t <= most + slot { newest.t = most + slot + 1 }
        }
        return cut
    }

    /// `placeReadings`' new readings `tail`, listed after the last placed one (`left`; nil = none placed yet).
    private static func placeTail(
        _ tail: [Row], after left: Row?, _ newest: Row?, _ now: Int, _ upload: Int, _ doubt: Int,
        _ free: (Int) -> Bool, _ take: (Row, Int) -> Void
    ) -> Int {
        var cut = doubt
        let line = (left.map { [$0] } ?? []) + tail
        var steps = zip(line, line.dropFirst()).map { $1.t0 - $0.t0 }
        let short = steps.indices.filter { steps[$0] < slot }
        if short.count > shortMax {
            // two clocks' stamps mixed: what shares a slot can't be told; the rest is on the clock now
            let at = tail.filter { $0.mgdl != nil }.map { $0.t0 + now }
            for r in tail where r.mgdl != nil && r !== newest {
                let t = r.t0 + now
                if at.count(where: { abs(t - $0) < slot }) > 1 {
                    cut = max(cut, t)
                } else if t > cut, t <= upload + top, free(t) {
                    take(r, t)
                }
            }
            return cut
        }
        // set back: the next reading came 5 minutes later all the same
        for i in short { steps[i] = step }
        let end = tail[tail.count - 1].t0 + now
        var t: Int
        if let from = left?.t {
            t = from
            let change = end - t - steps.reduce(0, +)
            if change != 0 {
                // the 5-minute step first, then the longest gap (set back in it) or the shortest rest, the latest
                func fit(_ i: Int) -> (Int, Int, Int, Int) {
                    let s = steps[i] + change
                    let far = abs(s - max(step, nearest(Double(s), step))) / 30
                    return (s <= slot ? 1 : 0, far, change > 0 ? -steps[i] : steps[i], -i)
                }
                let i = steps.indices.min { fit($0) < fit($1) }!
                // no step shows it and the newest is old on the clock now, not on theirs: set after all of them
                let old = upload - end > fresh && (0...fresh).contains(upload - (end - change))
                if !old || (fit(i).0 == 0 && fit(i).1 <= 3) { steps[i] += change }
            }
        } else {
            // no earlier answer: more than CareLink's 24 hours of them = the clock was set forward at the gap it left
            let over = upload - day - CareLink.sinceSlack - (end - steps.reduce(0, +))
            if over > 0, !steps.isEmpty {
                func far(_ i: Int) -> Int { abs(steps[i] - step - over - CareLink.sinceSlack) }
                let i = steps.indices.min { (far($0), -$0) < (far($1), -$1) }!
                if far(i) <= CareLink.sinceSlack { steps[i] = step }
            }
            t = end - steps.reduce(0, +)
            take(tail[0], t)
        }
        for (i, s) in steps.enumerated() {
            let r = line[i + 1]
            t += max(s, slot + 1)
            if r.mgdl == nil {
                r.t = t
            } else if r === newest || t > cut {
                take(r, t)
            }
        }
        return cut
    }

    /// One pump entry of an answer: its pin's key, its stamp, its type and its amount × 1000.
    struct Mark {
        var key: String
        var t0: Int
        var type: String
        var value: Int
    }

    private struct Like: Hashable {
        var type: String
        var value: Int
    }

    /// Every pump entry's time, and whether it is sure. `marks` in the answer's order (each type's by time). A stamp seen
    /// before (`pins`) keeps its time. A new one is on the clock of the readings around it (`rows`), else the clock now,
    /// else an earlier answer's, the first that puts it after the last answer (`since`) and not past the upload; between
    /// two, in the order it is listed. A stamp CareLink wrote again (its first one gone from the answer) keeps its
    /// entry's time. One that nothing explains happened before the upload all the same: there, never nowhere.
    static func placeMarks(
        _ marks: [Mark], _ rows: [Row], pins: [String: Int], offsets: [Int], near: Int, since: Int?, upload: Int
    ) -> [(t: Int, sure: Bool)] {
        let here = Set(marks.map(\.key))
        // what is placed already, by type and amount
        var like: [Like: [(key: String, t: Int)]] = [:]
        for (k, t) in pins {
            let f = k.split(separator: "|")
            guard f.count > 2, f[0] != "SG", let v = Int(f[2]) else { continue }
            like[Like(type: String(f[0]), value: v), default: []].append((k, t))
        }
        let points = rows.compactMap { r in r.t.map { (t0: r.t0, o: $0 - r.t0) } }.sorted { $0.t0 < $1.t0 }
        let top = upload + Self.top
        var taken = Set<Int>()
        var after: [String: Int] = [:]

        /// The clocks of the readings within 5 minutes of a stamp (two after the pump was set back), nearest to now first.
        func around(_ t0: Int) -> [Int] {
            var lo = 0
            var hi = points.count
            while lo < hi {
                let mid = (lo + hi) / 2
                if points[mid].t0 < t0 - step { lo = mid + 1 } else { hi = mid }
            }
            var by: [Int] = []
            let close = points[lo...].prefix { $0.t0 <= t0 + step }
                .sorted { (abs($0.t0 - t0), -$0.t0, $0.o) < (abs($1.t0 - t0), -$1.t0, $1.o) }
            for p in close where by.allSatisfy({ abs(p.o - $0) > clockSlack }) { by.append(p.o) }
            return by.enumerated().sorted { (abs($0.1 - offsets[0]), $0.0) < (abs($1.1 - offsets[0]), $1.0) }.map(\.1)
        }

        func place(_ m: Mark) -> (t: Int, sure: Bool) {
            let same = like[Like(type: m.type, value: m.value)] ?? []
            if let pin = pins[m.key] {
                if same.count == 1 || abs(m.t0 + offsets[0] - pin) <= sameEntry { return (pin, true) }
                // its stamp is another entry's of that amount now, when that is where the readings around put it
                let by = around(m.t0)
                let fits = same.map(\.t).filter { x in by.contains { abs(m.t0 + $0 - x) <= sameEntry } }
                return (fits.contains(pin) ? pin : fits.min() ?? pin, true)
            }
            let by = around(m.t0)
            var tries = by + offsets.filter { o in by.allSatisfy { abs(o - $0) > clockSlack } }
            var twin: (far: Int, t: Int)?
            for o in by + offsets.prefix(near) {
                for (k, x) in same {
                    let d = abs(m.t0 + o - x)
                    if d <= sameEntry || (d <= clockSlack && !here.contains(k) && !taken.contains(x)),
                        twin.map({ (d, x) < $0 }) ?? true
                    {
                        twin = (d, x)
                    }
                }
            }
            if twin == nil, let since, m.t0 + tries[0] < since {
                // a stamp CareLink rewrote on a clock this answer doesn't show yet: whole quarter hours off its first place
                for (k, x) in same where !here.contains(k) && !taken.contains(x) {
                    let d = abs(m.t0 + tries[0] - x)
                    if d <= twinMax, abs(d - nearest(Double(d), zoneStep)) <= sameEntry,
                        twin.map({ (d, x) < $0 }) ?? true
                    {
                        twin = (d, x)
                    }
                }
            }
            if let twin {
                taken.insert(twin.t)
                return (twin.t, true)
            }
            if since == nil { tries = by.isEmpty ? Array(tries.prefix(1)) : by }
            var ok = tries.map { m.t0 + $0 }.filter { t in t <= top && since.map { t >= $0 } ?? true }
            var sure = !ok.isEmpty && by.count(where: { ok.contains(m.t0 + $0) }) <= 1
            if ok.isEmpty {
                // older than the last answer: CareLink lists it late, or an earlier version left it out
                ok = tries.map { m.t0 + $0 }.filter { $0 <= top }
                sure = by.count(where: { ok.contains(m.t0 + $0) }) == 1
            }
            let last = after[m.type]
            let t = ok.first { t in last.map { t <= $0 + sameEntry } ?? true } ?? ok.first
            return (t ?? min(upload, (last ?? .max) - 1), sure)
        }
        var out = [(t: Int, sure: Bool)](repeating: (0, false), count: marks.count)
        for i in marks.indices.reversed() {
            out[i] = place(marks[i])
            after[marks[i].type] = out[i].t
        }
        return out
    }
}
