// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import Synchronization

/// Phones with Juggluco on a home network, by their address: each with its sensors, a reading a minute from each, and the
/// history it keeps of them all (`_id` = "<sensor>#<n>", newest first, as watchserver.cpp answers).
public final class JugglucoPhones: Sendable {
    public struct Phone: Sendable {
        /// Oldest first: its short name, and the epoch second it started at. One ends where the next one starts.
        public var sensors: [(name: String, start: Int)]
        public var mgdl: Int
        /// The second of the minute it reads at.
        public var second: Int
        /// The epoch second of its last reading: it is on the network and reads no sensor any more (nil = it reads on).
        public var until: Int?
        /// An older server that doesn't name its sensors.
        public var names = true

        public init(sensors: [(name: String, start: Int)], mgdl: Int, second: Int = 0) {
            self.sensors = sensors
            self.mgdl = mgdl
            self.second = second
        }
    }

    private let phones = Mutex<[String: Phone]>([:])
    private let clock: FakeClock

    public init(_ clock: FakeClock) { self.clock = clock }

    public subscript(_ address: String) -> Phone? {
        get { phones.withLock { $0[address] } }
        set { phones.withLock { $0[address] = newValue } }
    }

    public var http: FakeLanHTTP {
        FakeLanHTTP(
            answer: { url, _ in
                guard let phone = url.host().flatMap({ self[$0] }) else { return nil }
                let path = url.path()
                if path.hasSuffix("status.json") { return (200, Data(#"{"name": "Juggluco"}"#.utf8)) }
                let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
                func item(_ name: String) -> Int? { items.first { $0.name == name }?.value.flatMap { Int($0) } }
                let before = item("find[date][$lt]").map { $0 / 1000 } ?? Int(self.clock.now.timeIntervalSince1970) + 1
                if path.hasSuffix("entries.json") {
                    return (
                        200, Self.list(phone, before: before, count: item("count") ?? 0, every: item("interval") ?? 0)
                    )
                }
                return path.hasSuffix("sgv.json")
                    ? (200, Self.list(phone, before: before, count: 1, every: 0)) : (404, Data())
            },
            live: { url in url.host().flatMap { self[$0] } == nil ? nil : (200, []) })
    }

    private static func list(_ phone: Phone, before: Int, count: Int, every: Int) -> Data {
        guard let first = phone.sensors.first?.start else { return Data("[]".utf8) }
        let before = min(before, phone.until.map { $0 + 1 } ?? before)
        var t = (before - 1 - phone.second) / 60 * 60 + phone.second
        let step = max(60, (every + 59) / 60 * 60)
        var out: [String] = []
        while t >= first, out.count < count {
            if let sensor = phone.sensors.last(where: { $0.start <= t }) {
                let id = phone.names ? #""_id":"\#(sensor.name)#\#(t / 60)","# : ""
                out.append(
                    #"{\#(id)"date":\#(t * 1000),"sgv":\#(phone.mgdl + t / 60 % 7),"delta":0,"direction":"Flat"}"#)
            }
            t -= step
        }
        return Data(("[" + out.joined(separator: ",") + "]").utf8)
    }
}
