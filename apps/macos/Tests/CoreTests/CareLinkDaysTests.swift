// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraTesting
import Testing

@testable import SukraraCore

/// Hours of a MiniMed pump through the CareLink rules, poll by poll (contracts/sources/carelink/days.json): whatever its
/// clock, the delays, missed polls and clock changes, what the Mac holds is what happened. The whole range of clocks over
/// days runs in `simulate.py`.
struct CareLinkDaysTests {
    private struct Days: Decodable {
        var day0: Int
        var cases: [Day]
    }

    private struct Expect: Decodable {
        var offsets: [Int]
        var readings: [[Int]]
        var boluses: [[Double]]
    }

    private struct Poll: Decodable {
        var upload: Int
        var delay: Int
        var status: Int
        var offline: Bool
        /// The last time the pump was in the phone's reach, and the server time of its status then.
        var told: Int
        var heard: Int

        init(from decoder: Decoder) throws {
            var c = try decoder.unkeyedContainer()
            upload = try c.decode(Int.self)
            delay = try c.decode(Int.self)
            status = try c.decode(Int.self)
            offline = try c.decode(Bool.self)
            told = try c.decode(Int.self)
            heard = try c.decode(Int.self)
        }
    }

    private struct Day: Decodable {
        var name: String
        var stamps: String
        var minute: Bool
        var pump: [[Int]]
        var phone: [[Int]]
        var slots: [Int]
        var readings: [[Int]]
        var boluses: [[Double]]
        var polls: [Poll]
        var expect: Expect
    }

    private static func days() throws -> Days {
        try JSONDecoder().decode(Days.self, from: Data(contentsOf: Contracts.url("sources/carelink/days.json")))
    }

    /// `2026-12-13T00:00:00`, by hand: a formatter per stamp takes minutes over these answers.
    private static func stamp(_ t: Int) -> String {
        func two(_ x: Int) -> String { x < 10 ? "0\(x)" : "\(x)" }
        let s = t % 86_400
        return "\(date(t / 86_400))T\(two(s / 3600)):\(two(s / 60 % 60)):\(two(s % 60))"
    }

    private static let dates = (20_700..<20_900).map {
        Date(timeIntervalSince1970: TimeInterval($0 * 86_400)).formatted(.iso8601.year().month().day())
    }

    private static func date(_ day: Int) -> String { dates[day - 20_700] }

    private static func at(_ clock: [[Int]], _ t: Int) -> Int { (clock.last { t >= $0[0] } ?? clock[0])[1] }

    /// The answer of days.json's `_about` at `p`, `lead` more seconds on the pump's clock.
    private static func answer(_ d: Day, _ p: Poll, _ lead: Int, day0: Int) -> [String: Any] {
        let now = at(d.pump, p.told)
        func raw(_ t: Int) -> Int {
            let x = day0 + t + lead + (d.stamps == "rewritten" ? now : at(d.pump, t))
            return d.minute ? x / 60 * 60 : x
        }
        func listed<T>(_ rows: [(t: Int, v: T)]) -> [(t: Int, v: T)] {
            d.stamps == "sorted" ? rows.sorted { raw($0.t) < raw($1.t) } : rows.sorted { $0.t < $1.t }
        }
        func seen(_ t: Int) -> Bool { t > p.upload - 86_400 && t <= p.told - 60 }
        let have = d.readings.map { (t: $0[0], v: $0[1]) }.filter { seen($0.t) }
        let filled = Set(have.map { ($0.t + day0) / 300 })
        let empty = (0..<d.slots[1]).map { (t: d.slots[0] + 300 * $0, v: 0) }
            .filter { seen($0.t) && !filled.contains(($0.t + day0) / 300) }
        let sgs: [[String: Any]] = listed(have + empty).map { ["sg": $0.v, "timestamp": stamp(raw($0.t))] }
        func marker(_ type: String, _ t: Int, _ values: [String: Any]) -> [String: Any] {
            ["type": type, "timestamp": stamp(raw(t)), "data": ["dataValues": values]]
        }
        let given = d.boluses.filter { Int($0[0]) > p.upload - 86_400 && Int($0[2]) <= p.told - 20 }
            .map { (t: Int($0[0]), v: $0[1]) }
        let markers =
            listed(given).map {
                marker(
                    "INSULIN", $0.t,
                    [
                        "activationType": "MANUAL", "programmedFastAmount": "\($0.v)", "deliveredFastAmount": "\($0.v)",
                        "completed": true,
                    ])
            }
            + have.enumerated().filter { $0.offset % 3 == 0 }.map {
                marker("AUTO_BASAL_DELIVERY", $0.element.t + 20, ["bolusAmount": "0.1"])
            }
        let last = have.last.flatMap { p.upload - $0.t < 1200 && !p.offline ? $0 : nil }
        let server = (day0 + p.upload + p.delay) * 1000
        return [
            "patientData": [
                "lastConduitUpdateServerDateTime": server,
                "lastMedicalDeviceDataUpdateServerTime": (day0 + p.heard) * 1000,
                "lastConduitDateTime": stamp(day0 + p.upload + at(d.phone, p.upload)),
                "medicalDeviceTime": (day0 + p.told - p.status + now + lead) * 1000, "sgs": sgs,
                "lastSG": last.map { ["sg": $0.v, "timestamp": stamp(raw($0.t))] as [String: Any] } ?? ["sg": 0],
                "lastSGTrend": "NONE", "markers": markers,
            ] as [String: Any]
        ]
    }

    private struct Held {
        var offsets: [Int] = []
        var readings: [Int: Int] = [:]
        var boluses: [String: CareLinkTreatment] = [:]

        var line: [[Int]] { readings.keys.sorted().map { [$0, readings[$0] ?? 0] } }
        var given: [CareLinkTreatment] { boluses.values.sorted { $0.t < $1.t } }
    }

    /// Every answer through the rules and dedup.json's; after each, the newest reading held is the pump's newest.
    private static func run(_ d: Day, day0: Int, lead: Int = 0) throws -> Held {
        var held = Held()
        var clocks = CareLinkClocks()
        var sensor: CareLinkSensor?
        var line: [Reading] = []
        for p in d.polls {
            let a = try #require(
                CareLink.display(answer(d, p, lead, day0: day0), previous: sensor, clocks: clocks))
            clocks = a.clocks
            sensor = a.sensor ?? sensor
            held.offsets.append(a.offset)
            for r in ReadingRank.freshSlots(stored: line, incoming: a.readings) {
                line.removeAll { $0.t == r.t }
                line.append(r)
            }
            held.boluses = CareLink.reconcile(held.boluses, a, keepFrom: .min).kept
            let newest = try #require(d.readings.last { $0[0] <= p.told - 60 })
            if p.offline || p.upload - newest[0] >= 1200 { continue }
            let got = try #require(line.max { $0.t < $1.t })
            #expect(got.mgdl == newest[1], "\(d.name), \(lead) s, upload \(p.upload): the newest")
            let off = abs(Int(got.t.timeIntervalSince1970) - day0 - newest[0])
            #expect(off <= 400, "\(d.name), \(lead) s, upload \(p.upload): its time")
        }
        for r in line { held.readings[Int(r.t.timeIntervalSince1970) - day0] = r.mgdl }
        return held
    }

    @Test func bothAppsPlaceEveryAnswerOfAPumpsDayTheSame() throws {
        let days = try Self.days()
        for d in days.cases {
            let got = try Self.run(d, day0: days.day0)
            #expect(got.offsets == d.expect.offsets, "\(d.name)")
            #expect(got.line == d.expect.readings, "\(d.name)")
            #expect(got.given.map { [Double($0.t - days.day0), $0.amount] } == d.expect.boluses, "\(d.name)")
        }
    }

    @Test func from15MinutesBehindTo15MinutesAheadNothingIsLostNothingIsThereTwice() throws {
        // the first case is a pump 220 s ahead: other clocks from there, as MiniMed Mobile uploads in two hours (Android
        // runs them finer, simulate.py over days)
        let days = try Self.days()
        var d = days.cases[0]
        d.polls = Array(d.polls.prefix(24))
        let last = d.polls[d.polls.count - 1].upload
        let from = d.polls[0].upload - 86_400
        for lead in stride(from: -900 - 220, through: 900 - 220, by: 120) {
            let got = try Self.run(d, day0: days.day0, lead: lead)
            #expect(
                got.line.map { $0[1] } == d.readings.filter { $0[0] > from && $0[0] <= last - 60 }.map { $0[1] },
                "\(lead) s")
            let boluses = d.boluses.filter { $0[0] > Double(from) && $0[0] <= Double(last - 20) }
            #expect(got.given.map(\.amount) == boluses.map { $0[1] }, "\(lead) s")
            #expect(
                zip(got.given, boluses).allSatisfy { abs(Double($0.t - days.day0) - $1[0]) <= 120 },
                "\(lead) s: their times")
        }
    }
}
