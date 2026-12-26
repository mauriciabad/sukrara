// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The automatic history fill (#299) against contracts/history/fill.json; Android's `HistoryFillTest` passes the same.
@Suite struct HistoryFillTests {
    nonisolated(unsafe) static let root: [String: Any] = {
        let data = FileManager.default.contents(atPath: Contracts.url("history/fill.json").path) ?? Data()
        return (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
    }()

    static func list(_ key: String) -> [[String: Any]] { root[key] as? [[String: Any]] ?? [] }

    static func date(_ iso: String) -> Date { ISO8601DateFormatter().date(from: iso) ?? .distantPast }

    /// Epoch hour → 5-minute stretches held, from a case's `held` runs and `holes`.
    static func slots(_ c: [String: Any]) -> [Int: Int] {
        let zone = TimeZone(identifier: c["zone"] as? String ?? "UTC") ?? .gmt
        var out: [Int: Int] = [:]
        for run in c["held"] as? [[String]] ?? [] {
            let a = Int(HistoryFill.start(run[0], zone).timeIntervalSince1970 / 3600)
            let b = Int(HistoryFill.start(HistoryFill.shift(run[1], by: 1, zone), zone).timeIntervalSince1970 / 3600)
            for h in a..<b { out[h] = 12 }
        }
        for hole in c["holes"] as? [[Any]] ?? [] {
            let local = hole[0] as? String ?? ""
            let day = String(local.prefix(10))
            let hh = Int(local.dropFirst(11).prefix(2)) ?? 0
            let mm = Int(local.dropFirst(14).prefix(2)) ?? 0
            var cal = Calendar(identifier: .gregorian)
            cal.timeZone = zone
            let p = day.split(separator: "-").compactMap { Int($0) }
            let start = cal.date(from: DateComponents(year: p[0], month: p[1], day: p[2], hour: hh, minute: mm))!
            let first = Int(start.timeIntervalSince1970 / 3600)
            let left = hole[2] as? Int ?? 0
            for i in 0..<(hole[1] as? Int ?? 0) { out[first + i] = left == 0 ? nil : left }
        }
        return out
    }

    @Test func theRulesAreTheContracts() {
        let r = Self.root["rules"] as? [String: Any] ?? [:]
        #expect(HistoryFill.live == Double(r["liveHours"] as? Int ?? 0) * 3600)
        #expect(HistoryFill.minCover == r["minCover"] as? Double)
        #expect(HistoryFill.settleAfter == Double(r["settleAfterHours"] as? Int ?? 0) * 3600)
        #expect(HistoryFill.backOff == (r["backOffHours"] as? [Int] ?? []).map { Double($0) * 3600 })
        #expect(HistoryFill.minGap == Double(r["minGapMinutes"] as? Int ?? 0) * 60)
        #expect(HistoryFill.retryOpen == Double(r["retryOpenHours"] as? Int ?? 0) * 3600)
    }

    @Test func whichDaysAreMissing() {
        for c in Self.list("missing") {
            let zone = TimeZone(identifier: c["zone"] as! String)!
            let got = HistoryFill.missing(
                now: Self.date(c["now"] as! String), zone: zone, slots: Self.slots(c),
                settled: c["settled"] as? [String: Int] ?? [:], days: c["days"] as! Int,
                leftOut: (c["liveFrom"] as? String).map(Self.date),
                asked: (c["asked"] as? [String: String] ?? [:]).mapValues { Self.date($0).timeIntervalSince1970 })
            let x = c["expect"] as! [String: Any]
            var want = x["days"] as? [String] ?? []
            if let range = x["range"] as? [String] {
                var d = range[0]
                want = []
                while d <= range[1] {
                    want.append(d)
                    d = HistoryFill.shift(d, by: 1, zone)
                }
            }
            #expect(got == want, "\(c["name"] ?? "")")
        }
    }

    @Test func whenItMayStartByItself() {
        let now = Self.date("2026-12-13T12:00:00Z")
        for c in Self.list("due") {
            let m = c["memory"] as! [String: Any]
            let ago = m["triedAgoMinutes"] as? Int
            let memory = FillMemory(
                account: "https://ns.example.org", off: m["off"] as! Bool, failures: m["failures"] as! Int,
                triedAt: ago.map { now.timeIntervalSince1970 - Double($0) * 60 } ?? 0)
            #expect(HistoryFill.due(memory, now: now) == c["expect"] as! Bool, "\(c["name"] ?? "")")
        }
    }

    @Test func whatAFillReadsNext() {
        let now = Self.date("2026-12-13T12:00:00Z")
        for c in Self.list("plan") {
            let m = c["memory"] as! [String: Any]
            let ago = m["triedAgoMinutes"] as? Int
            var memory = FillMemory(
                account: "https://ns.example.org", off: m["off"] as! Bool, failures: m["failures"] as! Int,
                triedAt: ago.map { now.timeIntervalSince1970 - Double($0) * 60 } ?? 0, whole: m["whole"] as! Bool,
                wholeTo: (m["wholeTo"] as? String).map { Self.date($0).timeIntervalSince1970 } ?? 0)
            if c["ask"] as? Bool == true { memory = HistoryFill.ask(memory, now: now) }
            let x = c["expect"] as! [String: Any]
            let want: FillPlan =
                switch x["read"] as! String {
                case "none": .none
                case "missing": .missing
                default: .whole(until: Self.date(x["until"] as! String))
                }
            #expect(HistoryFill.plan(memory, own: c["own"] as! Bool, now: now) == want, "\(c["name"] ?? "")")
        }
    }

    @Test func aReadBackOfEverythingKeepsWhereItGotTo() {
        let m = HistoryFill.reached(FillMemory(account: "s"), Date(timeIntervalSince1970: 1_700_000_000.123))
        #expect(m.wholeTo == 1_700_000_001)
        #expect(
            HistoryFill.reached(FillMemory(account: "s"), Date(timeIntervalSince1970: 1_700_000_000)).wholeTo
                == 1_700_000_000)
        var failed = m
        failed.failures = 2
        #expect(HistoryFill.wholeDone(failed) == FillMemory(account: "s", whole: true))
        // its failures are forgotten once it got further, never by a start where it was
        let at = Date(timeIntervalSince1970: m.wholeTo)
        #expect(HistoryFill.reached(failed, at).failures == 2)
        #expect(HistoryFill.reached(failed, at.addingTimeInterval(-60)).failures == 0)
        failed.wholeTo = 0
        #expect(HistoryFill.reached(failed, at).failures == 2)
    }

    @Test func whichDaysAnAskSettles() {
        for c in Self.list("settle") {
            let zone = TimeZone(identifier: c["zone"] as! String)!
            let got = HistoryFill.settle(
                FillMemory(account: "https://ns.example.org", settled: c["before"] as? [String: Int] ?? [:]),
                asked: c["asked"] as! [String], now: Self.date(c["now"] as! String), zone: zone, slots: Self.slots(c),
                days: c["days"] as! Int)
            #expect(got.settled == c["expect"] as! [String: Int], "\(c["name"] ?? "")")
        }
    }

    @Test func whatThePersonSees() {
        for c in Self.list("status") {
            let s = FillStatus.of(
                online: c["online"] as! Bool, running: c["running"] as! Bool,
                memory: FillMemory(off: c["off"] as! Bool, failures: c["failures"] as! Int))
            #expect(s.rawValue == c["expect"] as! String, "\(c["name"] ?? "")")
            #expect(s.needsHand == c["needsHand"] as! Bool, "\(c["name"] ?? "")")
        }
    }

    @Test func anotherSiteStartsOver() {
        let m = FillMemory(account: "a", settled: ["2026-12-01": 2], off: true, failures: 2, triedAt: 5)
        #expect(HistoryFill.memory(m, for: "a") == m)
        #expect(HistoryFill.memory(m, for: "b") == FillMemory(account: "b"))
        #expect(HistoryFill.memory(nil, for: "b") == FillMemory(account: "b"))
    }
}
