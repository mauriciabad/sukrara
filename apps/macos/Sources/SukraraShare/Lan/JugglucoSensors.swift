// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore

/// One Juggluco reading with the sensor it came from: its short name and the sensor's own minute counter (-1 = not said).
public struct JugglucoEntry: Sendable, Equatable {
    public var reading: Reading
    public var serial: String
    public var life: Int
}

/// Whose readings counted and from when (epoch s), oldest first: it survives a restart between two sensors, and keeps the
/// other one's values out of every history read later.
public struct JugglucoTurns: Codable, Equatable, Sendable {
    public struct Turn: Codable, Equatable, Sendable {
        public var serial: String
        public var from: Double

        public init(serial: String, from: Double) {
            self.serial = serial
            self.from = from
        }
    }

    public var turns: [Turn]
    /// The turns kept: a change every some days, years of them.
    static let kept = 100
    /// A sensor Juggluco's answers don't name: `#` and Juggluco's number for it.
    static let unnamed = "#"

    public init(_ turns: [Turn] = []) { self.turns = turns }

    public var serial: String? { turns.last?.serial }

    /// Whether a reading of `sensor` at `t` counts. Before the first turn Juggluco gave one sensor at a time: all do.
    public func counts(_ sensor: String, at t: Double) -> Bool {
        guard let turn = turns.last(where: { $0.from <= t }) else { return true }
        return turn.serial == sensor || turn.serial.hasPrefix(Self.unnamed)
    }

    /// `sensor`'s turn from `from` on.
    func next(_ sensor: String, from: Double) -> JugglucoTurns {
        JugglucoTurns(Array((turns.filter { $0.from < from } + [Turn(serial: sensor, from: from)]).suffix(Self.kept)))
    }
}

/// The sensor whose readings Sukrara takes from Juggluco, and the other one Juggluco reads now (nil = only one).
public struct JugglucoPair: Sendable, Equatable {
    public var counts: String
    public var other: String?

    public init(counts: String, other: String?) {
        self.counts = counts
        self.other = other
    }
}

/// What Juggluco's answers told of its sensors in this run, and whose readings count (`TwoSensors`). Android's
/// `JugglucoSensors` is the same.
struct JugglucoSensors: Sendable {
    /// Another start than this (s) is another sensor (the counter's minute, and a reading's way to the phone).
    private static let sameStart: Double = 240
    /// A sensor's first reading comes about this long after its start (s): the usual warm-up.
    private static let firstReading: Double = 3600
    /// Readings remembered per sensor: a day of minutes.
    private static let kept = 1500

    private struct Seen {
        var start: Double = 0
        /// The start on this Mac's clock (epoch s).
        var startEpoch: Double = 0
        var life = -1
        /// Its newest reading's time as Juggluco's clock had it (epoch s).
        var newest = -Double.infinity
        var times: [Double] = []
    }

    private var seen: [String: Seen] = [:]
    /// Juggluco's number of a sensor (its live events have only that): its name.
    private var names: [Int: String] = [:]
    var turns: JugglucoTurns
    /// Whose life the snapshot has.
    var told: String?

    init(_ turns: JugglucoTurns = JugglucoTurns()) { self.turns = turns }

    /// The sensor whose readings count, nil = none known yet.
    var counts: String? { turns.serial }

    func pair(_ at: Clock) -> JugglucoPair? {
        guard let counts, !counts.hasPrefix(JugglucoTurns.unnamed) else { return nil }
        let other = seen.filter { $0.key != counts && at.steady - ($0.value.times.last ?? 0) <= TwoSensors.changeAfter }
        return JugglucoPair(
            counts: counts, other: other.max { ($0.value.times.last ?? 0) < ($1.value.times.last ?? 0) }?.key)
    }

    /// Now: the Mac's clock (epoch s) and one that never jumps (s).
    struct Clock: Sendable {
        var wall: Double
        var steady: Double

        init(_ time: any TimeSource) {
            wall = time.now.timeIntervalSince1970
            steady = time.monotonic ?? wall
        }
    }

    /// Takes `entries` in: the ones not seen before (newer by their sensor's own counter), oldest first. After the phone's clock
    /// is set back, old values are still ahead of it: only the counter tells them. A transmitter's next session counts from 0
    /// again: its values are new by their time, and only a `live` one says so.
    @discardableResult
    mutating func learn(_ entries: [JugglucoEntry], live: Bool = false, _ at: Clock) -> [JugglucoEntry] {
        var new: [JugglucoEntry] = []
        for e in entries.sorted(by: { $0.reading.t < $1.reading.t }) {
            let t = e.reading.t.timeIntervalSince1970
            let when = at.steady - max(0, at.wall - t)
            var s = seen[e.serial] ?? Seen()
            if e.life >= 0, e.life <= s.life, !(live && t > s.newest) { continue }
            s.newest = t
            if e.life >= 0 {
                s.life = e.life
                s.start = when - Double(e.life) * 60
                s.startEpoch = t - Double(e.life) * 60
            } else if s.times.isEmpty {
                s.start = when
                s.startEpoch = t
            }
            // on the clock that never jumps, never back
            s.times.append(max(when, s.times.last ?? when))
            if s.times.count > Self.kept { s.times.removeFirst() }
            seen[e.serial] = s
            new.append(e)
        }
        return new
    }

    /// Juggluco didn't give its list of both now: the sensor that counts is taken as heard, so nothing changes for want of an
    /// answer. The other's turn comes when it stays silent from here on.
    mutating func heard(_ at: Clock) {
        guard let counts else { return }
        seen[counts, default: Seen(start: at.steady, startEpoch: at.wall)].times.append(at.steady)
    }

    /// Juggluco's numbers, at a new connection: they may be another Juggluco's now.
    mutating func forgetNumbers() { names = [:] }

    /// Juggluco's number `id` is the sensor `serial`; what was known of the number alone is the sensor's.
    mutating func name(_ id: Int, _ serial: String) {
        names[id] = serial
        let unnamed = "\(JugglucoTurns.unnamed)\(id)"
        if let known = seen.removeValue(forKey: unnamed), seen[serial] == nil { seen[serial] = known }
        for i in turns.turns.indices where turns.turns[i].serial == unnamed { turns.turns[i].serial = serial }
    }

    /// Whose live value it is: a number already known, or the sensor with the same start by its minute counter; nil = ask
    /// Juggluco.
    mutating func name(of reading: Reading, id: Int, life: Int) -> String? {
        if let name = names[id] { return name }
        guard life >= 0 else { return nil }
        let start = reading.t.timeIntervalSince1970 - Double(life) * 60
        let same = seen.filter {
            !$0.key.hasPrefix(JugglucoTurns.unnamed) && $0.value.life >= 0
                && abs($0.value.startEpoch - start) <= Self.sameStart
        }
        guard same.count == 1, let name = same.first?.key else { return nil }
        names[id] = name
        return name
    }

    /// The sensor whose turn it is by `TwoSensors` when it isn't the one that counts; nil = nothing changes.
    func due(_ at: Clock) -> String? {
        let next = TwoSensors.next(
            counts, seen.mapValues { SensorSeen(start: $0.start, times: $0.times) }, now: at.steady)
        return next == counts ? nil : next
    }

    /// `sensor`'s turn begins: `byHand` at once, else a step after the last one's end that no trend goes over.
    mutating func change(to sensor: String, byHand: Bool = false, _ at: Clock) {
        func wall(_ steady: Double?) -> Double? { steady.map { at.wall - (at.steady - $0) } }
        let from: Double =
            if let last = counts.flatMap({ wall(seen[$0]?.times.last) }) {
                last + (byHand ? 1 : TwoSensors.handOver)
            } else {
                // the first one known, or nothing known of the last one: its own first reading
                wall(seen[sensor]?.times.first) ?? at.wall
            }
        turns = turns.next(sensor, from: from)
    }

    /// The first sensor's turn began with its first reading, long before what was seen of it: an hour after its start.
    mutating func sinceItsStart() {
        guard turns.turns.count == 1, let own = seen[turns.turns[0].serial], own.life >= 0 else { return }
        turns.turns[0].from = min(turns.turns[0].from, own.startEpoch + Self.firstReading)
    }

    /// None of `serials` was ever read: another Juggluco (set up anew, say), so nothing remembered holds.
    func another(_ serials: Set<String>) -> Bool {
        !serials.isEmpty && !turns.turns.isEmpty && !turns.turns.contains { serials.contains($0.serial) }
    }
}

extension JugglucoApi {
    /// Every value of every sensor from `from` on (epoch s), in mg/dL whatever Juggluco shows: Juggluco's own list, the only
    /// answer with two sensors' values side by side (watchserver.cpp `x/stream`).
    public static func streamURL(_ base: URL, from: Double, now: Double) -> URL {
        base.appending(path: "x/stream").appending(queryItems: [
            URLQueryItem(name: "header", value: nil), URLQueryItem(name: "mg/dL", value: nil),
            URLQueryItem(name: "starttime", value: String(max(1, Int(from)))),
            URLQueryItem(name: "endtime", value: String(Int(now) + 60)),
        ])
    }

    /// That list (tab-separated, exports.cpp `currentheader`), read by its columns' names; nil when it isn't it, or not in
    /// mg/dL.
    public static func stream(_ data: Data, now: Date) -> [JugglucoEntry]? {
        let lines = String(decoding: data, as: UTF8.self).split(whereSeparator: \.isNewline)
        guard let head = lines.first?.split(separator: "\t", omittingEmptySubsequences: false).map(String.init),
            let name = head.firstIndex(of: "Sensorid"), let time = head.firstIndex(of: "UnixTime"),
            let minute = head.firstIndex(of: "Min"), let value = head.firstIndex(of: "mg/dL")
        else { return nil }
        let rate = head.firstIndex(of: "Rate")
        return lines.dropFirst().compactMap { line in
            let c = line.split(separator: "\t", omittingEmptySubsequences: false).map(String.init)
            guard c.count > max(name, time, minute, value), !c[name].isEmpty, let t = Double(c[time]),
                let mgdl = Double(c[value]), let life = Int(c[minute]),
                let r = reading(
                    t: t, mgdl: mgdl, rate: rate.flatMap { $0 < c.count ? Double(c[$0]) : nil }, now: now)
            else { return nil }
            return JugglucoEntry(reading: r, serial: c[name], life: life)
        }
    }

    /// The entries that name their sensor (`_id` = "3MH00ABCDE#1234"), as `entries` reads them.
    static func named(_ data: Data, now: Date) -> [JugglucoEntry] {
        guard let list = (try? JSONSerialization.jsonObject(with: data)) as? [[String: Any]] else { return [] }
        return list.compactMap { e in
            guard let id = e["_id"] as? String, let mark = id.lastIndex(of: "#"), mark > id.startIndex,
                let reading = reading(entry: e, now: now)
            else { return nil }
            return JugglucoEntry(
                reading: reading, serial: String(id[..<mark]), life: Int(id[id.index(after: mark)...]) ?? -1)
        }
    }

    /// A live event's `recordId`, the sensor's minute (-1 = not said).
    static func liveLife(_ data: Data) -> Int {
        guard let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return -1 }
        return (obj["recordId"] as? NSNumber)?.intValue ?? -1
    }
}
