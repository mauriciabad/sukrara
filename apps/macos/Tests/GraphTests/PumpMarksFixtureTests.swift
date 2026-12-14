// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The pump's marks on the treatment row against contracts/graph/pump/marks.json (Android's PumpMarksFixtureTest runs
/// the same file): each alarm kind's icon and their rank, the status's entries (the ball pile, a meal's level), the
/// alarms drawn, carbs riding on a bolus, an entry's own words, and the icons' place on a plot.
@Suite struct PumpMarksFixtureTests {
    static let root = GraphFixtures.object("pump/marks.json")
    static let now: Int64 = 1_800_000_000

    static func list(_ key: String) -> [JSON] { (root[key] as? [[String: Any]] ?? []).map(JSON.init) }
    static func n(_ a: Any?) -> Double? { (a as? NSNumber)?.doubleValue }

    @Test func iconsAndRank() throws {
        #expect(PumpMarks.rideS == Self.n(Self.root["rideS"]))
        #expect(Double(PumpMarks.iconDp) == Self.n(Self.root["iconDp"]))
        let icons = try #require(Self.root["icons"] as? [String: Any])
        #expect(Set(icons.keys) == Set(AlarmKind.allCases.map(\.rawValue)))
        for (k, v) in icons {
            #expect(AlarmKind(rawValue: k).flatMap(AlarmIcon.of)?.rawValue == v as? String, "\(k)")
        }
        #expect(AlarmIcon.allCases.sorted { $0.rank > $1.rank }.map(\.rawValue) == Self.root["rank"] as? [String])
    }

    @Test func entries() {
        for c in Self.list("entries") {
            let bolus = (c["bolus"] as? [String: Any]).map { b in
                PumpBolus(
                    phase: BolusPhase(rawValue: b["phase"] as! String)!, delivered: Self.n(b["delivered"]),
                    programmed: Self.n(b["programmed"]), estimated: b["estimated"] as? Bool ?? false,
                    ended: (b["ended"] as? String).flatMap(BolusEnd.init), t: Self.now + Int64(Self.n(b["t"])!),
                    meal: (b["meal"] as? String).flatMap(MealSize.init))
            }
            let boluses = (c["boluses"] as? [[Any]] ?? []).map { r in
                PumpBolusDetail(
                    record: r[0] as! String, t: Self.now + Int64(Self.n(r[1])!), treatment: r[2] as? String,
                    delivered: Self.n(r[4]), programmed: Self.n(r[3]), unconfirmed: (r[5] as? Bool) ?? false)
            }
            let got = PumpMarks.entries(PumpStatus(t: Self.now, bolus: bolus), boluses: boluses).map {
                "\($0.look.rawValue) \($0.t - Self.now) \($0.units.map { "\($0)" } ?? "nil")"
            }
            let want = (c["expect"] as? [[Any]] ?? []).map {
                "\($0[0]) \(Int64(Self.n($0[1])!)) \(Self.n($0[2]).map { "\($0)" } ?? "nil")"
            }
            #expect(got == want, "\(c.string("name") ?? "?")")
        }
    }

    static func alarm(_ e: [Any]) -> PumpAlarm {
        PumpAlarm(kind: AlarmKind(rawValue: e[0] as! String)!, code: e[0] as? String, t: now + Int64(n(e[1])!))
    }

    @Test func alarms() {
        for c in Self.list("alarms") {
            let got = PumpMarks.alarms(
                (c["alarms"] as? [[Any]] ?? []).map(Self.alarm), status: (c["status"] as? [Any]).map(Self.alarm))
            let want = (c["expect"] as? [[Any]] ?? []).map {
                ChartAlarm(t: Self.now + Int64(Self.n($0[0])!), icon: AlarmIcon(rawValue: $0[1] as! String)!)
            }
            #expect(got == want, "\(c.string("name") ?? "?")")
        }
    }

    @Test func rides() {
        for c in Self.list("rides") {
            let marks = c["marks"] as? [[String: Any]] ?? []
            var looks: [String: MarkLook] = [:]
            for o in marks { if let l = o["look"] as? String { looks[o["id"] as! String] = MarkLook(rawValue: l) } }
            let list = marks.map {
                GraphMark(
                    t: TimeInterval(Self.now) + Self.n($0["t"])!, k: $0["k"] as! String, a: 1, id: $0["id"] as! String)
            }
            let got = list.filter { PumpMarks.rides($0, list, looks: looks) }.map(\.id)
            #expect(got == c["expect"] as? [String], "\(c.string("name") ?? "?")")
        }
    }

    @Test func text() {
        for c in Self.list("text") {
            let look = MarkLook(rawValue: c.string("look")!)!
            let m = GraphMark(t: 0, k: look.kind, a: c.number("units") ?? 0, id: "e")
            let got = TreatmentMarks.own(m, look, words: c.string("locale") == "es" ? .es : .en)
            #expect(got == c.string("expect"), "\(c.string("look") ?? "?") \(c.string("locale") ?? "?")")
        }
    }

    @Test func place() {
        let plot = Self.root["plot"] as! [String: NSNumber]
        let left = CGFloat(plot["left"]!.doubleValue), right = CGFloat(plot["right"]!.doubleValue)
        let from = plot["from"]!.int64Value, end = plot["end"]!.int64Value
        func x(_ t: Int64) -> CGFloat { left + CGFloat(t - from) / CGFloat(end - from) * (right - left) }
        let cases = Self.list("place")
        #expect(cases.count >= 6)
        for c in cases {
            let alarms = (c["alarms"] as? [[Any]] ?? []).map {
                ChartAlarm(t: Int64(Self.n($0[0])!), icon: AlarmIcon(rawValue: $0[1] as! String)!)
            }
            let avoid = (c["avoid"] as? [NSNumber] ?? []).map { x($0.int64Value) }
            let got = PumpMarks.place(alarms, x: x, left: left, right: right, avoid: avoid, d: 1)
            let want = c["expect"] as? [[Any]] ?? []
            #expect(
                want.count == got.count
                    && zip(want, got).allSatisfy { w, g in
                        abs(Self.n(w[0])! - Double(g.x)) <= 0.5 && w[1] as? String == g.icon.rawValue
                    }, "\(c.string("name") ?? "?"): \(got)")
        }
    }
}
