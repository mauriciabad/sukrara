// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// Where everything of a `FlowPicture` stands (#315; Android's the same, number for number:
/// contracts/sources/flow-layout.json): from the stops and the ways alone, so no setup says where anything goes.
///
/// Left to right, the devices first. Every way is one stroke from the middle of a circle to the middle of the next, seen
/// only between them. The long way is the lowest. What hears the same sensor as Sukrara stands in its column. When a
/// name doesn't fit at the person's text size, the same map turns: top to bottom, the names beside, at full size.
public enum FlowLayout {
    public static let stop = 16.0
    public static let sukrara = 19.0

    /// From a circle to its ways and its name.
    public static let gap = 3.0

    /// The room before a column where a way changes height, against a level one.
    private static let wide = 1.15
    /// The most room between two columns.
    private static let far = 104.0
    /// Two ways that part and meet again bow this much to each side of the line between.
    private static let bow = 20.0
    /// Two rows stand this much over and under the middle.
    private static let row = 22.0
    /// Three stops in one column, one under another.
    private static let three = 42.0
    /// What only listens stands at least this far along from its sensor.
    private static let near = 18.0
    /// Names shrink to this much at most; then the map turns.
    private static let smallest = 0.78
    /// The first and the last circle stand this far from the edge.
    private static let edge = 24.0
    /// A row of the turned map.
    private static let tall = 52.0

    /// From Sukrara down to what hears the same sensor, with a line of Sukrara's name between them.
    private static func under(_ lineHeight: Double) -> Double { max(58, 42 + lineHeight) }

    public static func of(
        _ picture: FlowPicture, width: Double, ink: some FlowInk, words: (FlowName) -> String
    ) -> FlowPlan {
        level(Graph(picture, words), width, ink) ?? turned(Graph(picture, words), width, ink)
    }

    // MARK: the graph

    /// A stop being placed: its column and, in the end, its place.
    private final class Put: Equatable {
        let s: FlowStop
        let name: String
        let note: String?
        let r: Double
        var col = 0
        var x = 0.0
        var y = 0.0
        /// Its name stands over it: what is over the middle, so the ways stay free.
        var above = false
        /// Its name stands at its right: the middle one of three.
        var beside = false
        var lines: [String] = []
        var notes: [String] = []

        init(_ s: FlowStop, _ name: String, _ note: String?) {
            self.s = s
            self.name = name
            self.note = note
            r = s.place == .sukrara ? FlowLayout.sukrara : FlowLayout.stop
        }

        var place: FlowPlace { s.place }
        var rows: Double { Double(lines.count + notes.count) }
        var at: FlowPoint { FlowPoint(x, y) }

        static func == (a: Put, b: Put) -> Bool { a === b }
    }

    private final class Leg {
        let w: FlowWay
        let a: Put
        let b: Put
        let faint: Bool

        init(_ w: FlowWay, _ a: Put, _ b: Put, _ faint: Bool) {
            self.w = w
            self.a = a
            self.b = b
            self.faint = faint
        }
    }

    /// Two ways from one stop to another: the direct one, the long one, and the one through the stops `on` it.
    private struct Twin {
        let from: Put
        let to: Put
        let direct: Leg
        let on: [Put]

        func has(_ l: Leg) -> Bool {
            l !== direct && (l.a === from || on.contains(l.a)) && (l.b === to || on.contains(l.b))
        }
    }

    private final class Graph {
        let puts: [Put]
        let legs: [Leg]
        let sukrara: Put
        /// What Sukrara sends to.
        let outs: [Put]
        /// What gets the data and sends none on: the Dexcom app, a pump that only hears the sensor.
        let ends: [Put]
        /// The one sensor of two ways that both pass other stops before they meet in Sukrara: neither is the straight one.
        let fork: Put?
        /// Two ways that start apart, or part at the `fork`: the upper one, and the lower one.
        let upper: [Put]
        let lower: [Put]
        /// The sensor, when what hears it stands in Sukrara's own column, one step away: they fan out of it.
        private(set) var fan: Put?
        let twin: Twin?

        init(_ picture: FlowPicture, _ words: (FlowName) -> String) {
            let puts = picture.stops.map { s in Put(s, words(s.name), s.note.map { words(FlowName($0)) }) }
            let legs = picture.ways.map { w in
                Leg(w, puts.first { $0.place == w.from }!, puts.first { $0.place == w.to }!, picture.faint(w))
            }
            let sukrara = puts.first { $0.place == .sukrara }!
            let outs = legs.filter { $0.a === sukrara }.map(\.b)
            func after(_ p: Put) -> [Put] {
                var out: [Put] = []
                for l in legs where l.a === p {
                    for q in after(l.b) + [l.b] where !out.contains(q) { out.append(q) }
                }
                return out
            }
            func sent(_ p: Put) -> Bool { legs.contains { $0.b === p } }
            func sends(_ p: Put) -> Bool { legs.contains { $0.a === p } }
            let ends = puts.filter { $0 !== sukrara && !outs.contains($0) && sent($0) && !sends($0) }
            let starts = puts.filter { !sent($0) && sends($0) }
            var fork: Put?
            if starts.count == 1 {
                let next = legs.filter { $0.a === starts[0] }.map(\.b)
                let apart = next.allSatisfy { b in
                    b !== sukrara && after(b).contains(sukrara) && !next.contains { after($0).contains(b) }
                }
                if next.count == 2, apart { fork = starts[0] }
            }
            let heads = fork.map { f in legs.filter { $0.a === f }.map(\.b) } ?? starts
            var own: [[Put]] = [[], []]
            if heads.count == 2 {
                own = [(0, 1), (1, 0)].map { i, other in
                    let theirs = after(heads[other])
                    return [heads[i]] + after(heads[i]).filter { !theirs.contains($0) && !ends.contains($0) }
                }
            }
            // a start with listeners of its own runs below: they stand under Sukrara
            let heard = own.map { o in o.contains { p in legs.contains { $0.a === p && ends.contains($0.b) } } }
            let swap = heard[0] != heard[1] ? heard[0] : own[1].count > own[0].count
            upper = swap ? own[1] : own[0]
            lower = swap ? own[0] : own[1]
            var twin: Twin?
            for d in legs where twin == nil {
                let next = after(d.a)
                let between = puts.filter { next.contains($0) && after($0).contains(d.b) }
                if !between.isEmpty { twin = Twin(from: d.a, to: d.b, direct: d, on: between) }
            }
            self.fork = fork
            self.twin = twin
            self.puts = puts
            self.legs = legs
            self.sukrara = sukrara
            self.outs = outs
            self.ends = ends
            columns()
            if upper.isEmpty, let e = ends.first(where: { $0.col == sukrara.col }) { fan = into(e).first?.a }
        }

        func into(_ p: Put) -> [Leg] { legs.filter { $0.b === p } }
        func out(_ p: Put) -> [Leg] { legs.filter { $0.a === p } }

        /// A column after the last stop that sends to it; what isn't connected first, each in its own.
        private func columns() {
            for _ in puts { for l in legs { l.b.col = max(l.b.col, l.a.col + 1) } }
            let joined = puts.filter { p in legs.contains { $0.a === p || $0.b === p } }
            let alone = puts.filter { !joined.contains($0) && $0 !== sukrara }
            for (i, p) in alone.enumerated() { p.col = i }
            for p in joined { p.col += alone.count }
            if !joined.contains(sukrara) { sukrara.col = alone.count }
            // beside another way it passes, what only listens would stand in that way: it goes under Sukrara
            if !upper.isEmpty { for p in ends { p.col = sukrara.col } }
            for p in outs { p.col = sukrara.col + 1 }
        }

        var count: Int { puts.map(\.col).max()! + 1 }
    }

    // MARK: left to right

    private static func level(_ m: Graph, _ width: Double, _ ink: some FlowInk) -> FlowPlan? {
        func longest(_ t: String?) -> Double { t?.split(separator: " ").map { ink.width(String($0)) }.max() ?? 0 }
        func word(_ p: Put) -> Double { max(longest(p.name), longest(p.note)) }
        heights(m, ink.lineHeight) { Double($0.col) }
        let at = columns(m, width, word)
        heights(m, ink.lineHeight) { at[$0.col] }
        // an app that only listens over another stop stands halfway to it, or nearer the sensor when that stop's name
        // needs the room: no row of its own
        for e in m.ends where m.fan == nil {
            guard let under = m.puts.first(where: { $0 !== e && $0.col == e.col && $0.y < 0 && $0.y > e.y })
            else { continue }
            let half = (at[e.col - 1] + at[e.col]) / 2
            e.x = max(min(half, under.x - e.r - 4 - longest(under.name) / 2), at[e.col - 1] + near)
        }
        let apart = ink.lineHeight * 0.6

        func room(_ p: Put) -> Double {
            if p.beside {
                let next = m.puts.filter { $0.col > p.col && abs($0.y - p.y) < row }.map { $0.x - $0.r }.min()
                return (next ?? (width - 2)) - p.x - p.r - 8
            }
            let next =
                m.puts.filter { !m.ends.contains($0) && abs($0.col - p.col) == 1 }.map { 2 * abs($0.x - p.x) - 8 }.min()
            let most = min(next ?? width, 2 * p.x, 2 * (width - p.x))
            let least = m.puts.filter { $0 !== p && !$0.beside && $0.above == p.above }.map { q -> Double in
                let gap = abs(q.x - p.x) - apart
                // its circle stands beside this name
                if q.above, q.y < p.y - row { return 2 * (abs(q.x - p.x) - q.r - 4) }
                // a row apart; a large name reaches down to the next row's
                if abs(q.y - p.y) >= max(row, ink.lineHeight) { return width }
                if ink.width(p.name) + ink.width(q.name) <= 2 * gap { return ink.width(p.name) + 1 }
                return 2 * gap * longest(p.name) / (longest(p.name) + longest(q.name))
            }.min()
            return least.map { min($0, most) } ?? most
        }

        let scale = m.puts.map { min(1, room($0) / longest($0.name)) }.min()!
        if scale < smallest { return nil }
        let wide = { (t: String) in ink.width(t) * scale }
        let lh = ink.lineHeight * scale
        for p in m.puts {
            p.lines = wrap(p.name, room(p), wide)
            p.notes = p.note.map { wrap($0, min(at[1] - at[0] + 16, 2 * min(p.x, width - p.x)), wide) } ?? []
        }

        // names of stops at one height stand on one line, under the largest icon there
        func foot(_ p: Put) -> Double {
            m.puts.filter { !$0.above && !$0.beside && $0.y == p.y }.map(\.r).max()! + gap
        }
        func top(_ p: Put) -> Double {
            p.beside ? p.y - lh * p.rows / 2 : p.above ? p.y - p.r - gap - lh * p.rows : p.y + foot(p)
        }
        // the circles with one line of name stand in the middle of the card; more lines use the padding, and the other
        // side gets as much
        let high = m.puts.map { $0.above ? $0.y - $0.r - gap - lh : $0.y - $0.r }.min()!
        let low = m.puts.map { $0.above || $0.beside ? $0.y + $0.r : $0.y + foot($0) + lh }.max()!
        let extra = max(
            high - m.puts.map { min(top($0), $0.y - $0.r) }.min()!,
            m.puts.map { max($0.y + $0.r, top($0) + lh * $0.rows) }.max()! - low, 0)
        let pad = max(12, 8 + extra)
        for p in m.puts { p.y += pad - high }
        let texts = m.puts.flatMap { p in
            (p.lines + p.notes).enumerated().map { i, t in
                FlowText(
                    place: p.place, text: t, x: p.beside ? p.x + p.r + 5 : p.x, y: top(p) + lh * Double(i),
                    start: p.beside, note: i >= p.lines.count)
            }
        }
        let tracks = tracks(m, false, 0, pad - high, Boxes(texts: texts, wide: wide, lineHeight: lh))
        return plan(m, width, low - high + 2 * pad, false, scale, lh, texts, tracks)
    }

    private static func plan(
        _ m: Graph, _ width: Double, _ height: Double, _ turned: Bool, _ scale: Double, _ lineHeight: Double,
        _ texts: [FlowText], _ tracks: [FlowTrack]
    ) -> FlowPlan {
        FlowPlan(
            width: width, height: height, turned: turned, textScale: scale, lineHeight: lineHeight,
            spots: m.puts.map { FlowSpot(stop: $0.s, at: $0.at, radius: $0.r) }, texts: texts, tracks: tracks)
    }

    /// The middle of every column.
    private static func columns(_ m: Graph, _ width: Double, _ word: (Put) -> Double) -> [Double] {
        let last = m.count - 1
        let first = max(edge, m.puts.filter { $0.col == 0 }.map { word($0) / 2 + 2 }.max()!)
        let end = max(
            edge, m.puts.filter { $0.col == last }.map { $0.beside ? $0.r + 7 + word($0) : word($0) / 2 + 2 }.max()!)
        if last == 0 { return [width / 2] }
        var share = Array(repeating: 1.0, count: last)
        for l in m.legs where l.a.y != l.b.y { share[l.b.col - 1] = wide }
        if let t = m.twin { for i in t.from.col..<t.to.col { share[i] = wide } }
        let free = width - first - end
        let total = share.reduce(0, +)
        let gaps = share.map { min(far, free / total * $0) }
        var out = [first + (free - gaps.reduce(0, +)) / 2]
        for g in gaps { out.append(out.last! + g) }
        return out
    }

    /// The heights, from the middle line (0), and whose name stands over it. `x` = where each stop is, for the bow.
    private static func heights(_ m: Graph, _ lineHeight: Double, _ x: (Put) -> Double) {
        for p in m.puts {
            p.x = x(p)
            p.y = 0
            p.above = false
            p.beside = false
        }
        let passes = !m.upper.isEmpty && !m.ends.isEmpty
        for p in m.upper { p.y = -row }
        for p in m.lower { p.y = passes ? under(lineHeight) / 2 : m.twin == nil ? row : row + 4 }
        // the stops stand on the bow, not the bow on the stops
        if let t = m.twin { for p in t.on { p.y = floor(bowed(t, -bow, p.x, false) * 2 + 0.5) / 2 } }
        let pumps = m.ends.filter { $0.place.kind == .device }
        let apps = m.ends.filter { $0.place.kind != .device }
        if m.fan != nil {
            // what hears the sensor, over Sukrara: apps first, a pump between
            let over = apps + pumps
            let step = over.count == 1 ? row : three
            for (i, p) in over.enumerated() { p.y = -step + Double(i) * three }
            m.sukrara.y = step
            if over.count > 1 { over.last!.beside = true }
        } else if passes {
            for p in m.ends { p.y = under(lineHeight) }
        } else {
            // over the way it isn't on; a stop of that way in its column needs a row of its own
            for p in pumps {
                let taken = m.puts.contains { $0 !== p && !m.ends.contains($0) && $0.col == p.col }
                p.y = taken ? -2 * row : -24
            }
            for p in apps {
                let least = m.puts.filter { $0 !== p && $0.col == p.col }.map(\.y).min()
                p.y = (least.flatMap { $0 < 0 ? $0 : nil } ?? -2) - 30
            }
        }
        for (i, p) in m.outs.enumerated() { p.y = m.sukrara.y + (m.outs.count == 1 ? 0 : i == 0 ? -row : row) }
        for p in m.puts { p.above = p.y < 0 && !p.beside }
        if m.outs.count == 2 { m.outs[0].above = true }
    }

    // MARK: how a way runs

    /// The height at `u` of the line from one end of `t` to the other, bowed by `by` in the middle: one even arc.
    private static func bowed(_ t: Twin, _ by: Double, _ u: Double, _ turned: Bool) -> Double {
        let a = turned ? t.from.at.swapped : t.from.at
        let b = turned ? t.to.at.swapped : t.to.at
        let k = (u - a.x) / (b.x - a.x)
        return a.y + (b.y - a.y) * k + 4 * by * k * (1 - k)
    }

    /// A way, from the middle of a circle to the middle of the next, cut at the circles: it goes on behind them. Along =
    /// the way the map runs (right, or down when `turned`). `side`: how far the bow goes when turned.
    private static func arc(_ m: Graph, _ l: Leg, _ turned: Bool, _ side: Double) -> [FlowPoint] {
        let a = turned ? l.a.at.swapped : l.a.at
        let b = turned ? l.b.at.swapped : l.b.at
        let s = (b.y - a.y) / (b.x - a.x)
        let whole: [FlowPoint]
        if let t = m.twin, t.has(l) || (l === t.direct && !turned) {
            // over a long way from below the direct one bows less, so three ways reach Sukrara apart
            let by = l !== t.direct ? (turned ? side : -bow) : m.lower.isEmpty ? bow : 0.8 * bow
            whole = (0...80).map { i in
                let u = a.x + (b.x - a.x) * Double(i) / 80
                return FlowPoint(u, bowed(t, by, u, turned))
            }
        } else if s == 0 {
            whole = [a, b]
        } else if !turned, l.b.col - l.a.col > 1, !m.ends.contains(l.b) {
            // past the others: level, then to its height in the last column; steeper when it meets two more there
            let last = m.puts.filter { $0.col == l.b.col - 1 }.map(\.x).max()!
            let k = FlowPoint(m.twin == nil ? last : max(last, b.x - 2 * abs(b.y - a.y) / 0.95), a.y)
            whole = [a] + cubic(k, b, 0, 2 * (b.y - k.y) / (b.x - k.x))
        } else if m.ends.contains(l.b) || m.outs.contains(l.b) || l.a === m.fork || (l.a === m.fan && !turned) {
            // out of one sensor, or out of Sukrara
            whole = cubic(a, b, 1.7 * s, 0.3 * s)
        } else if m.into(l.b).count > 1, l.b !== m.sukrara {
            // two ways meet and go on as one
            whole = cubic(a, b, 0.75 * s, 1.25 * s)
        } else {
            // on from a level line
            whole = cubic(a, b, 0, 2 * s)
        }
        let all = even(whole)
        let from = (all.lastIndex { ($0 - a).length < l.a.r + gap } ?? -1) + 1
        let hit = all.firstIndex { ($0 - b).length < l.b.r + gap }
        let to = hit.flatMap { $0 > from + 1 ? $0 : nil } ?? all.count
        let seen = Array(all[min(from, all.count - 2)..<to])
        return even(turned ? seen.map(\.swapped) : seen)
    }

    /// From `a` to `b` with the slope `m0` at the start and `m1` at the end: a Bézier with its handles at the thirds.
    private static func cubic(_ a: FlowPoint, _ b: FlowPoint, _ m0: Double, _ m1: Double) -> [FlowPoint] {
        let third = (b.x - a.x) / 3
        let c = FlowPoint(a.x + third, a.y + m0 * third)
        let d = FlowPoint(b.x - third, b.y - m1 * third)
        return (0...60).map { i in
            let t = Double(i) / 60
            let n = 1 - t
            let start = a * (n * n * n) + c * (3 * n * n * t)
            return start + d * (3 * n * t * t) + b * (t * t * t)
        }
    }

    /// The same line with its points evenly apart, about one a pt.
    private static func even(_ p: [FlowPoint]) -> [FlowPoint] {
        var at = [0.0]
        for (a, b) in zip(p, p.dropFirst()) { at.append(at.last! + (b - a).length) }
        let n = max(12, Int(at.last!))
        var j = 0
        return (0...n).map { i in
            let want = at.last! * Double(i) / Double(n)
            while j < p.count - 2, at[j + 1] < want { j += 1 }
            let len = at[j + 1] - at[j]
            return p[j] + (p[j + 1] - p[j]) * (len > 0 ? min(max((want - at[j]) / len, 0), 1) : 0)
        }
    }

    // MARK: signs and discs

    /// Where the names are.
    private struct Boxes {
        let texts: [FlowText]
        let wide: (String) -> Double
        let lineHeight: Double

        /// A disc of radius `r` at `o` would touch a name.
        func under(_ o: FlowPoint, _ r: Double) -> Bool {
            texts.contains { t in
                let w = wide(t.text)
                let left = t.start ? t.x : t.x - w / 2
                return o.x + r > left && o.x - r < left + w && o.y + r > t.y && o.y - r < t.y + lineHeight
            }
        }

        /// A sign `half` as wide, at `o`, would touch a name.
        func hit(_ o: FlowPoint, _ half: Double) -> Bool {
            texts.contains { t in
                let w = wide(t.text)
                let left = t.start ? t.x : t.x - w / 2
                guard o.x + half + 2 > left, o.x - half - 2 < left + w else { return false }
                return o.y + 6 > t.y && o.y - 6 < t.y + lineHeight
            }
        }
    }

    /// How many signs a way has: `either` shows both.
    public static func signs(_ w: FlowWay) -> Int { w.via == .either ? 2 : 1 }

    private static func tracks(
        _ m: Graph, _ turned: Bool, _ side: Double, _ middle: Double, _ names: Boxes
    ) -> [FlowTrack] {
        let ways = m.legs.map { arc(m, $0, turned, side) }
        return m.legs.enumerated().map { i, l in
            let line = ways[i]
            let disc = disc(lengthOf(line))
            let stops = l.w.now == .broken || l.w.now == .held
            // a large name may reach the middle of the way: the disc goes on past it, or stays before it
            var cut = cut(line)
            if stops {
                let last = line.count - 1
                let on = Array(stride(from: cut, through: last * 3 / 4, by: 1))
                let back = Array(stride(from: cut, through: last / 4, by: -1))
                cut = (on + back).first { !names.under(line[$0], disc / 2 + 1) } ?? cut
            }
            let half = Double(signs(l.w)) * 7
            func free(_ o: FlowPoint) -> Bool {
                if m.puts.contains(where: { (o - $0.at).length < $0.r + 9 }) || names.hit(o, half) { return false }
                if stops, (o - line[cut]).length <= disc / 2 + half + 1 { return false }
                return !ways.indices.contains { k in k != i && ways[k].contains { ($0 - o).length < 8 } }
            }
            // outside: under the long way and what is under the middle, over the rest; turned, at the left of the long way
            let mid = turned ? line[line.count / 2].x : line[line.count / 2].y
            let long = l === m.twin?.direct || (!m.ends.isEmpty && l.b === m.sukrara && l.b.col - l.a.col > 1)
            let out = long || (!turned && mid > middle + 1) ? -1.0 : 1.0
            let off = !turned ? 10.5 : signs(l.w) == 2 ? 20.0 : 13.0
            // on a stopped way the sign says how it came, so it goes before the disc
            let places = stops ? [0.24, 0.18, 0.3, 0.12] : [0.5, 0.42, 0.58, 0.34, 0.66, 0.26, 0.74]
            var sign: FlowPoint?
            for (o, f) in [out, -out].flatMap({ o in places.map { (o, $0) } }) where sign == nil && !l.faint {
                let k = max(2, Int(f * Double(line.count - 1)))
                let t = line[k] - line[k - 2]
                let n = t * (1 / max(t.length, 0.01))
                let at = line[k] + FlowPoint(n.y, -n.x) * (off * o)
                if free(at) { sign = at }
            }
            return FlowTrack(way: l.w, faint: l.faint, points: line, cut: cut, disc: disc, sign: sign)
        }
    }

    /// Where the disc of a broken or held way stands: in the middle, on a very short way further on, so some red shows.
    private static func cut(_ p: [FlowPoint]) -> Int {
        let long = lengthOf(p)
        let disc = disc(long)
        return Int(max(long / 2, min(7 + (disc + 3) / 2, long - disc / 2)) / long * Double(p.count - 1))
    }

    /// A smaller disc on a short way.
    private static func disc(_ length: Double) -> Double { length < 38 ? 14 : 17 }

    private static func wrap(_ text: String, _ room: Double, _ wide: (String) -> Double) -> [String] {
        text.split(separator: " ").reduce(into: [String]()) { out, w in
            if let last = out.last, wide(last + " " + w) <= room {
                out[out.count - 1] = last + " " + w
            } else {
                out.append(String(w))
            }
        }
    }

    // MARK: turned

    /// The same map from top to bottom: a row a stop, the ways side by side, the names at the right at full size.
    private static func turned(_ m: Graph, _ width: Double, _ ink: some FlowInk) -> FlowPlan {
        heights(m, ink.lineHeight) { Double($0.col) }
        let lh = ink.lineHeight
        // a listener goes twice as far when the same sensor also feeds a pump beside it
        let twice = m.ends.filter { e in
            e.place.kind == .app && m.into(e).contains { l in m.out(l.a).contains { $0.b !== e && $0.b !== m.sukrara } }
        }
        // the long way runs straight down at the left, the other stops at its right, by their names
        let right = m.upper.count > m.lower.count || !m.ends.isEmpty ? m.upper : m.lower
        let first = m.outs.count == 2 ? m.outs[0] : nil
        func lane(_ p: Put) -> Double {
            if twice.contains(p) { return 2 }
            return right.contains(p) || m.ends.contains(p) || p === first ? 1 : 0
        }
        let widest = max(m.puts.map(lane).max()!, m.twin == nil ? 0 : right.isEmpty ? 1 : 1.5)
        let words = m.puts.flatMap { $0.name.split(separator: " ") + ($0.note?.split(separator: " ") ?? []) }
        let longest = words.map { ink.width(String($0)) }.max()!
        let apart = min(max((width - 48 - longest) / max(widest, 1), 34), 52)
        let names = 48 + apart * widest
        for p in m.puts { p.x = 20 + apart * lane(p) }
        // what only listens comes right after its sensor, Sukrara after everything that leads to it
        let rows = m.puts.filter { !m.ends.contains($0) }.enumerated()
            .sorted { ($0.element.col, $0.offset) < ($1.element.col, $1.offset) }.map(\.element)
        let order = rows.flatMap { p in [p] + m.ends.filter { m.into($0).first?.a === p } }
        var y = 0.0
        for p in order {
            p.lines = wrap(p.name, width - names, ink.width)
            p.notes = p.note.map { wrap($0, width - names, ink.width) } ?? []
            let h = max(tall, lh * p.rows + 8)
            p.y = y + h / 2
            y += h
        }
        if let t = m.twin { for p in t.on { p.x = bowed(t, apart, p.y, true) } }
        for p in m.puts { p.y += 10 }
        let texts = m.puts.flatMap { p -> [FlowText] in
            let top = p.y - lh * p.rows / 2
            return (p.lines + p.notes).enumerated().map { i, t in
                FlowText(
                    place: p.place, text: t, x: names, y: top + lh * Double(i), start: true, note: i >= p.lines.count)
            }
        }
        let tracks = tracks(m, true, apart, 0, Boxes(texts: texts, wide: ink.width, lineHeight: lh))
        return plan(m, width, y + 20, true, 1, lh, texts, tracks)
    }
}
