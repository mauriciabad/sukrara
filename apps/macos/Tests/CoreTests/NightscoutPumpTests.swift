// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The site's pump read against contracts/sources/nightscout devicestatus.json and treatments.json `pump` (the cases
/// Android's NsPumpContractTest passes too): each uploader's own sample mapped into the pump model.
@Suite struct NightscoutPumpTests {
    typealias J = [String: Any]

    func json(_ path: String) throws -> J {
        let data = try Data(contentsOf: Contracts.url(path))
        return try #require(try JSONSerialization.jsonObject(with: data) as? J)
    }

    @Test func devicestatusBecomesThePumpsStatusUploaderByUploader() throws {
        let d = try json("sources/nightscout/devicestatus.json")
        try run(#require(d["cases"] as? [J]), now: Int64(try #require(d["now"] as? Int)))
    }

    @Test func treatmentsBecomeThePumpsDeliveryDosesModesAndParts() throws {
        let d = try json("sources/nightscout/treatments.json")
        try run(#require(d["pump"] as? [J]), now: Int64(try #require(d["pumpNow"] as? Int)))
    }

    func run(_ cases: [J], now: Int64) throws {
        #expect(!cases.isEmpty)
        for c in cases {
            let name = c["name"] as? String ?? ""
            let read = NightscoutPump.read(
                statuses: c["devicestatus"] as? [J] ?? [], treatments: c["treatments"] as? [J] ?? [],
                profile: c["profile"] as? J, now: now, windowFrom: (c["windowFrom"] as? Int).map(Int64.init))
            guard let expect = c["expect"] as? J else {
                #expect(read == nil, "\(name): no pump expected")
                continue
            }
            guard let read else {
                Issue.record("\(name): a pump expected, got none")
                continue
            }
            for problem in Self.match(expect, Self.dump(read), "") { Issue.record("\(name): \(problem)") }
        }
    }

    /// Every key of `want` matches `got` (null = absent); lists element by element; numbers to 1e-6.
    static func match(_ want: Any, _ got: Any?, _ path: String) -> [String] {
        let g = got ?? NSNull()
        if want is NSNull { return g is NSNull ? [] : ["\(path): want null, got \(g)"] }
        if let w = want as? J {
            guard let o = g as? J else { return ["\(path): want \(w), got \(g)"] }
            return w.keys.sorted().flatMap { match(w[$0]!, o[$0], "\(path).\($0)") }
        }
        if let w = want as? [Any] {
            guard let a = g as? [Any], a.count == w.count else { return ["\(path): want \(w), got \(g)"] }
            return w.indices.flatMap { match(w[$0], a[$0], "\(path)[\($0)]") }
        }
        if let w = want as? NSNumber, CFGetTypeID(w) != CFBooleanGetTypeID() {
            guard let n = g as? Double ?? (g as? NSNumber)?.doubleValue ?? (g as? Int).map(Double.init) else {
                return ["\(path): want \(w), got \(g)"]
            }
            return abs(n - w.doubleValue) < 1e-6 ? [] : ["\(path): want \(w), got \(g)"]
        }
        if let w = want as? NSNumber {
            return (g as? Bool) == w.boolValue ? [] : ["\(path): want \(w.boolValue), got \(g)"]
        }
        if let w = want as? String { return (g as? String) == w ? [] : ["\(path): want \(w), got \(g)"] }
        return ["\(path): unreadable \(want)"]
    }

    static func n<T>(_ v: T?) -> Any { v.map { $0 as Any } ?? NSNull() }

    static func battery(_ b: PumpBattery) -> J { ["pct": b.pct, "charging": n(b.charging), "t": b.t] }

    static func dump(_ r: NightscoutPump.Read) -> J {
        let i = r.info
        var out: J = [
            "uploader": r.uploader.rawValue,
            "info": [
                "model": n(i.model), "algorithm": i.algorithm.rawValue, "liveRate": i.caps.liveRate,
                "separatesAutoBoluses": i.caps.separatesAutoBoluses, "sendsIob": i.caps.sendsIob,
                "sendsMinus": i.caps.sendsMinus, "sendsMax": i.caps.sendsMax, "liveBolus": i.caps.liveBolus,
                "rank": i.rank.rawValue, "everyS": i.everyS, "delayS": i.delayS, "bolusWindowMin": n(i.bolusWindowMin),
            ] as J,
        ]
        let u = r.update
        if let s = u.status {
            var st: J = ["t": s.t, "model": n(s.model)]
            if let a = s.automation {
                st["automation"] = ["state": a.state.rawValue, "name": n(a.name), "since": n(a.since), "t": a.t] as J
            }
            if let d = s.delivery {
                st["delivery"] =
                    [
                        "kind": d.kind.rawValue, "why": n(d.why?.rawValue), "rate": n(d.rate), "until": n(d.until),
                        "t": d.t,
                    ]
                    as J
            }
            if let o = s.iob { st["iob"] = ["units": o.units, "counts": o.counts.rawValue, "t": o.t] as J }
            if let o = s.insulin { st["insulin"] = ["units": n(o.units), "atLeast": n(o.atLeast), "t": o.t] as J }
            if let b = s.battery { st["battery"] = battery(b) }
            if let b = s.controller { st["controller"] = battery(b) }
            out["status"] = st
        }
        out["iob"] = u.iob.map { [$0.t, $0.units] as [Any] }
        out["doses"] = u.doses.map { [$0.t, $0.units, $0.bolus] as [Any] }
        out["intervals"] = u.intervals.map { v -> J in
            [
                "kind": v.kind.rawValue, "start": v.start, "end": n(v.end), "expectedEnd": n(v.expectedEnd),
                "rate": n(v.rate), "percent": n(v.percent), "why": n(v.why?.rawValue),
            ]
        }
        out["modes"] = u.modes.map { m -> J in
            [
                "id": m.id, "kind": m.kind.rawValue, "name": n(m.name), "target": n(m.target), "percent": n(m.percent),
                "start": m.start, "expectedEnd": n(m.expectedEnd), "end": n(m.end), "by": m.by.rawValue,
            ]
        }
        out["parts"] = u.parts.map { p -> J in
            [
                "kind": p.kind.rawValue, "look": n(p.look?.rawValue), "type": n(p.type), "lifeDays": n(p.lifeDays),
                "start": p.start, "by": p.by.rawValue,
            ]
        }
        out["covers"] = u.covers.map { [$0.from, $0.to] } ?? NSNull()
        return out
    }
}
