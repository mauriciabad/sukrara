// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// contracts/sources/medtrum: EasyView's calls, whose pump, the pump mapping and the polling (Android's
/// `EasyViewContractTest`).
@Suite struct EasyViewTests {
    func doc(_ name: String) throws -> [String: Any] {
        let data = try Data(contentsOf: Contracts.url("sources/medtrum/\(name)"))
        return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    /// A case's body as the bytes EasyView would send (an object as JSON, a string as is, null as nothing).
    func bytes(_ body: Any?) throws -> Data? {
        switch body {
        case let s as String: Data(s.utf8)
        case let o as [String: Any]: try JSONSerialization.data(withJSONObject: o)
        default: nil
        }
    }

    @Test func theLoginForm() throws {
        let ex = try #require((try doc("calls.json")["request"] as? [String: Any])?["encodedExample"] as? [String: Any])
        #expect(
            EasyView.form(user: ex["user"] as? String ?? "", password: ex["password"] as? String ?? "")
                == ex["body"] as? String)
        let req = try #require(try doc("calls.json")["request"] as? [String: Any])
        let headers = try #require(req["headers"] as? [String: String])
        #expect(headers["AppTag"] == EasyView.appTag)
        let login = try #require(req["login"] as? [String: Any])
        #expect(login["path"] as? String == EasyView.loginPath)
        let status = try #require(req["status"] as? [String: Any])
        #expect(status["path"] as? String == "\(EasyView.statusPath)?\(EasyView.statusQuery)")
    }

    @Test func everyLoginAnswer() throws {
        for c in try #require(try doc("calls.json")["login"] as? [[String: Any]]) {
            let name = c["name"] as? String ?? ""
            let (o, cookie) = EasyView.login(
                http: c["http"] as? Int ?? 0, body: try bytes(c["body"]), setCookies: c["cookies"] as? [String] ?? [])
            #expect(o.rawValue == c["outcome"] as? String, "\(name)")
            #expect(cookie == c["cookie"] as? String, "\(name)")
        }
    }

    @Test func everyStatusAnswer() throws {
        for c in try #require(try doc("calls.json")["status"] as? [[String: Any]]) {
            let o = EasyView.status(http: c["http"] as? Int ?? 0, body: try bytes(c["body"]))
            #expect(o.rawValue == c["outcome"] as? String, "\(c["name"] ?? "")")
        }
    }

    @Test func whosePump() throws {
        for c in try #require(try doc("monitor.json")["cases"] as? [[String: Any]]) {
            let name = c["name"] as? String ?? ""
            let body = try #require(c["body"] as? [String: Any])
            let people = EasyView.people(body)
            let want = (c["people"] as? [[Any]] ?? []).map {
                EasyView.Person(
                    uid: $0[0] as? String ?? "", name: $0[1] as? String ?? "", pump: $0[2] as? Bool ?? false)
            }
            #expect(people == want, "\(name)")
            let pick = EasyView.pick(people, saved: c["saved"] as? String)
            #expect(pick == c["pick"] as? String, "\(name)")
            let ps = pick.flatMap { EasyView.pumpStatus(body, uid: $0) }
            #expect(EasyView.num(ps, "updateTime") == (c["pumpUpdateTime"] as? NSNumber)?.doubleValue, "\(name)")
        }
    }

    /// An update as pump.json writes it.
    static func written(_ u: PumpUpdate?) -> Any? {
        guard let u, let s = u.status else { return nil }
        let status: [String: Any?] = [
            "t": s.t, "model": s.model,
            "delivery": s.delivery.map { [$0.kind.rawValue, $0.why?.rawValue, $0.t] as [Any?] },
            "iob": s.iob.map { [$0.units, $0.counts.rawValue, $0.t] as [Any] },
            "insulin": s.insulin.map { [$0.units, $0.t] as [Any?] },
            "alarm": s.alarm.map { [$0.kind.rawValue, $0.code, $0.t] as [Any?] },
        ]
        return [
            "status": status,
            "iob": u.iob.map { [$0.t, $0.units] as [Any] },
            "modes": u.modes.map { [$0.id, $0.kind.rawValue, $0.start, $0.end, $0.by.rawValue] as [Any?] },
            "alarms": u.alarms.map { [$0.kind.rawValue, $0.code, $0.t, $0.cleared] as [Any?] },
            "intervals": u.intervals.map { [$0.kind.rawValue, $0.why?.rawValue, $0.start, $0.end] as [Any?] },
            "parts": u.parts.map {
                [$0.kind.rawValue, $0.look?.rawValue, $0.type, $0.lifeDays, $0.start, $0.by.rawValue] as [Any?]
            },
        ] as [String: Any?]
    }

    @Test func everyTimeline() throws {
        for c in try #require(try doc("pump.json")["cases"] as? [[String: Any]]) {
            let name = c["name"] as? String ?? ""
            var memory = EasyViewPumpMemory()
            for (i, step) in (c["steps"] as? [[String: Any]] ?? []).enumerated() {
                let (u, m) = EasyViewPumpMap.update(step["pump_status"] as? [String: Any] ?? [:], memory: memory)
                memory = m
                #expect(
                    CareLinkPumpForms.canon(Self.written(u)) == CareLinkPumpForms.canon(step["expect"]),
                    "\(name), step \(i + 1)")
            }
        }
    }

    @Test func everyCode() throws {
        let base = try #require(
            ((try doc("pump.json")["cases"] as? [[String: Any]])?.first?["steps"] as? [[String: Any]])?.first?[
                "pump_status"] as? [String: Any])
        for c in try #require(try doc("pump.json")["codes"] as? [[String: Any]]) {
            let code = c["code"] as? Int ?? -1
            var ps = base
            ps["status"] = code
            ps["state"] = code
            let u = try #require(EasyViewPumpMap.update(ps, memory: EasyViewPumpMemory()).0)
            let s = try #require(u.status)
            let delivery: Any? = s.delivery.map { [$0.kind.rawValue, $0.why?.rawValue] as [Any?] }
            #expect(CareLinkPumpForms.canon(delivery) == CareLinkPumpForms.canon(c["delivery"]), "code \(code)")
            #expect(u.modes.map(\.kind.rawValue) == c["mode"] as? [String], "code \(code)")
            let alarm: Any? = s.alarm.map { [$0.kind.rawValue, $0.code] as [Any?] }
            #expect(CareLinkPumpForms.canon(alarm) == CareLinkPumpForms.canon(c["alarm"]), "code \(code)")
            #expect(!u.intervals.isEmpty == c["interval"] as? Bool, "code \(code)")
            #expect(!u.parts.isEmpty == c["patch"] as? Bool, "code \(code)")
        }
    }

    @Test func whoTheSourceIs() throws {
        let info = try #require(try doc("pump.json")["info"] as? [String: Any])
        let i = EasyViewPumpMap.info
        #expect(i.id == info["id"] as? String)
        #expect(i.model == info["model"] as? String)
        #expect(i.algorithm.rawValue == info["algorithm"] as? String)
        #expect(i.rank.rawValue == info["rank"] as? String)
        #expect(i.everyS == Int64(info["everyS"] as? Int ?? 0))
        #expect(i.delayS == Int64(info["delayS"] as? Int ?? 0))
        let caps = try #require(info["caps"] as? [String: Bool])
        #expect(caps["liveRate"] == i.caps.liveRate)
        #expect(caps["separatesAutoBoluses"] == i.caps.separatesAutoBoluses)
        #expect(caps["sendsIob"] == i.caps.sendsIob)
        #expect(caps["sendsMinus"] == i.caps.sendsMinus)
        #expect(caps["sendsMax"] == i.caps.sendsMax)
        #expect(caps["liveBolus"] == i.caps.liveBolus)
    }

    @Test func polling() throws {
        let poll = try doc("poll.json")
        #expect(poll["every_s"] as? Double == EasyViewPoll.every)
        #expect((poll["backoff_s"] as? [Double]) == EasyViewPoll.backoff)
        #expect(poll["hosts"] as? [String: String] == EasyView.hosts)
        for c in try #require(poll["cases"] as? [[String: Any]]) {
            let w = EasyViewPoll.wait(
                outcome: c["outcome"] as? String ?? "", failures: c["failures"] as? Int ?? 0,
                retryAfter: c["retryAfter_s"] as? Double)
            #expect(w == c["wait_s"] as? Double, "\(c["name"] ?? "")")
        }
    }
}
