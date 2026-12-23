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

/// How often the drops leave (#363; contracts/sources/flow.json `beat`, Android's the same): every `every` ms, so the maps
/// of one page move together and rest together. The rest is long enough to read a row's title and its line under it
/// (about 15 words) with nothing moving beside them, and a run longer than usual keeps `rest` ms of it.
public enum FlowBeat {
    public static let every = 6000.0
    public static let rest = 4000.0

    /// The still time after drops that ran for `ran` ms.
    public static func rest(after ran: Double) -> Double { max(every - ran, rest) }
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

    /// One drop leaves each device, splits where the ways fork, waits for nobody and stops where nothing goes on.
    public func runs() -> [FlowRun] {
        var at: [FlowPlace: Double] = [:]
        for s in spots where s.stop.place.kind == .device && !s.stop.grey {
            if !tracks.contains(where: { $0.way.to == s.stop.place }) { at[s.stop.place] = 0 }
        }
        var out: [FlowRun] = []
        var left = tracks.indices.filter { !tracks[$0].faint }
        while true {
            let ready = left.compactMap { i in at[tracks[i].way.from].map { (i, $0) } }
            guard let (next, start) = ready.min(by: { $0.1 < $1.1 }) else { break }
            left.removeAll { $0 == next }
            let t = tracks[next]
            let end = start + min(max(t.length * 6, 260), 900)
            let through = t.way.now == .works
            out.append(FlowRun(track: next, start: start, end: end, until: through ? t.points.count - 1 : t.cut))
            if through { at[t.way.to] = min(at[t.way.to] ?? .infinity, end) }
        }
        return out
    }
}

/// How wide a text is at full size, and how high a line is (pt, at the person's text size).
public protocol FlowInk {
    var lineHeight: Double { get }
    func width(_ text: String) -> Double
}

func lengthOf(_ p: [FlowPoint]) -> Double { zip(p, p.dropFirst()).reduce(0) { $0 + ($1.1 - $1.0).length } }
