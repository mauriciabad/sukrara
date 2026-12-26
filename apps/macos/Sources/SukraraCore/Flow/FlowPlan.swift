// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation

/// A point of the map, in pt from its top left.
public struct FlowPoint: Equatable, Sendable {
    public var x: Double
    public var y: Double

    public init(_ x: Double, _ y: Double) {
        self.x = x
        self.y = y
    }

    public static func + (a: FlowPoint, b: FlowPoint) -> FlowPoint { FlowPoint(a.x + b.x, a.y + b.y) }
    public static func - (a: FlowPoint, b: FlowPoint) -> FlowPoint { FlowPoint(a.x - b.x, a.y - b.y) }
    public static func * (a: FlowPoint, k: Double) -> FlowPoint { FlowPoint(a.x * k, a.y * k) }

    public var length: Double { hypot(x, y) }

    var swapped: FlowPoint { FlowPoint(y, x) }
}

/// A stop in its place: the middle of its circle and its radius.
public struct FlowSpot: Equatable, Sendable {
    public let stop: FlowStop
    public let at: FlowPoint
    public let radius: Double
}

/// One line of a name or a note: `x` is its middle, or its start when `start`; `y` its top.
public struct FlowText: Equatable, Sendable {
    public let place: FlowPlace
    public let text: String
    public let x: Double
    public let y: Double
    public let start: Bool
    /// A note (`FlowStop.note`), under the name.
    public let note: Bool
}

/// A way to draw: its `points` (evenly apart, the last one is the arrow's tip), the middle of its `sign` (nil = no room),
/// and where the disc of a broken or held way stands: the point `cut`, `disc` wide.
public struct FlowTrack: Equatable, Sendable {
    public let way: FlowWay
    public let faint: Bool
    public let points: [FlowPoint]
    public let cut: Int
    public let disc: Double
    public let sign: FlowPoint?

    public var length: Double { lengthOf(points) }
}

/// The drop's run through one way, each time it leaves: from `start` to `end` (ms), as far as the point `until`.
public struct FlowRun: Equatable, Sendable {
    public let track: Int
    public var start: Double
    public var end: Double
    public let until: Int

    public init(track: Int, start: Double, end: Double, until: Int) {
        self.track = track
        self.start = start
        self.end = end
        self.until = until
    }
}

/// How often the drops leave, and how fast they go (#363; contracts/sources/flow.json `beat` and `pace`, Android's the same): every `every` ms, so the maps
/// of one page move together and rest together. The rest is long enough to read a row's title and its line under it
/// (about 15 words) with nothing moving beside them, and a run longer than usual keeps `rest` ms of it.
///
/// Within one phone a drop is fastest, over the internet slowest, and over the air nearby (Bluetooth, Wi-Fi) in between: a
/// hop to the next device, with no server in it. What may go over the internet is dashed as it, and as slow.
public enum FlowBeat {
    public static let every = 9000.0
    public static let rest = 4000.0

    /// The still time after drops that ran for `ran` ms.
    public static func rest(after ran: Double) -> Double { max(every - ran, rest) }

    /// The ms for each pt of a way.
    public static func pace(_ via: FlowVia) -> Double {
        switch via {
        case .phone: 4
        case .bluetooth, .network: 8
        case .internet, .either: 16
        }
    }

    /// No way is gone in a blink, and none holds the round up.
    public static let shortest = 120.0
    public static let longest = 1800.0

    /// How long a drop takes for `length` pt of a way that goes by `via` (ms).
    public static func took(_ via: FlowVia, _ length: Double) -> Double {
        min(max(pace(via) * length, shortest), longest)
    }
}

/// Everything to draw, in pt. `textScale`: the names are this much of their size, so that the longest word fits.
public struct FlowPlan: Equatable, Sendable {
    public let width: Double
    public let height: Double
    public let turned: Bool
    public let textScale: Double
    public let lineHeight: Double
    public let spots: [FlowSpot]
    public let texts: [FlowText]
    public let tracks: [FlowTrack]

    /// One reading leaves each device and goes the whole way as one drop, each way at its own pace (`FlowBeat.took`): it
    /// goes into a stop and comes out of it after the time it takes to cross it (`crossing`), splits where the ways fork,
    /// waits for no other and stops where nothing goes on.
    public func runs() -> [FlowRun] {
        // when it leaves each stop
        var leaves: [FlowPlace: Double] = [:]
        for s in spots where s.stop.place.kind == .device && !s.stop.grey {
            if !tracks.contains(where: { $0.way.to == s.stop.place }) { leaves[s.stop.place] = 0 }
        }
        var out: [FlowRun] = []
        var left = tracks.indices.filter { !tracks[$0].faint }
        while true {
            let ready = left.compactMap { i in leaves[tracks[i].way.from].map { (i, $0) } }
            guard let (next, start) = ready.min(by: { $0.1 < $1.1 }) else { break }
            left.removeAll { $0 == next }
            let t = tracks[next]
            let through = t.way.now == .works
            let last = t.points.count - 1
            let until = through ? last : t.cut
            let end = start + FlowBeat.took(t.way.via, t.length * Double(until) / Double(last))
            out.append(FlowRun(track: next, start: start, end: end, until: until))
            if through { leaves[t.way.to] = min(leaves[t.way.to] ?? .infinity, end + crossing(t)) }
        }
        return out
    }

    /// The time inside the stop `into` leads to (ms): from its tip to as far on the other side, half at the pace it came
    /// with and half at the pace it leaves with. A fork has one time, at its ways' mean pace, so that they start together.
    private func crossing(_ into: FlowTrack) -> Double {
        let on = tracks.filter { !$0.faint && $0.way.from == into.way.to }.map { FlowBeat.pace($0.way.via) }
        guard !on.isEmpty, let spot = spots.first(where: { $0.stop.place == into.way.to }), let tip = into.points.last
        else { return 0 }
        return (spot.at - tip).length * (FlowBeat.pace(into.way.via) + on.reduce(0, +) / Double(on.count))
    }
}

/// How wide a text is at full size, and how high a line is (pt, at the person's text size).
public protocol FlowInk {
    var lineHeight: Double { get }
    func width(_ text: String) -> Double
}

func lengthOf(_ p: [FlowPoint]) -> Double { zip(p, p.dropFirst()).reduce(0) { $0 + ($1.1 - $1.0).length } }
