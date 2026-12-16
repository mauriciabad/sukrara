// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The written forms of contracts/sources/carelink's pump fields, compared as canonical text (numbers as numbers).
enum CareLinkPumpForms {
    static func canon(_ v: Any?) -> String {
        switch v {
        case nil, is NSNull: return "null"
        case let o as [String: Any?]:
            return "{" + o.keys.sorted().map { "\($0):\(canon(o[$0] ?? nil))" }.joined(separator: ",") + "}"
        case let o as [String: Any]:
            return "{" + o.keys.sorted().map { "\($0):\(canon(o[$0]))" }.joined(separator: ",") + "}"
        case let a as [Any?]: return "[" + a.map { canon($0) }.joined(separator: ",") + "]"
        case let a as [Any]: return "[" + a.map { canon($0) }.joined(separator: ",") + "]"
        case let s as String: return "\"\(s)\""
        case let n as NSNumber where CFGetTypeID(n) == CFBooleanGetTypeID(): return n.boolValue ? "true" : "false"
        // a JSON 1 is also a Bool to Swift: the number first
        case let n as NSNumber: return num(n.doubleValue)
        case let b as Bool: return b ? "true" : "false"
        case let d as Double: return num(d)
        case let i as Int: return num(Double(i))
        case let i as Int64: return num(Double(i))
        default: return "\(v!)"
        }
    }

    static func num(_ d: Double) -> String { d == d.rounded() && abs(d) < 1e15 ? "\(Int64(d))" : "\(d)" }

    static func pump(_ p: CareLinkPump?) -> Any? {
        guard let p else { return nil }
        return [
            "t": p.t, "iob": p.iob, "iobT": p.iobT, "shield": p.shield,
            "banners": p.banners.map { [$0.type, $0.minutes] as [Any?] }, "suspended": p.suspended,
            "reservoir": p.reservoir, "pumpBattery": p.pumpBattery, "phoneBattery": p.phoneBattery,
        ] as [String: Any?]
    }

    static func bolus(_ b: PumpBolusDetail) -> [Any?] {
        [
            b.record, b.t, b.treatment, b.delivered, b.programmed,
            b.extUnits.map { [$0, b.extMinutes] as [Any?] }, b.ended?.rawValue, b.unconfirmed,
        ]
    }

    static func update(_ u: PumpUpdate?) -> Any? {
        guard let u, let s = u.status else { return nil }
        let status: [String: Any?] = [
            "t": s.t,
            "automation": s.automation.map { [$0.state.rawValue, $0.name, $0.t] as [Any?] },
            "delivery": s.delivery.map { [$0.kind.rawValue, $0.why?.rawValue, $0.t] as [Any?] },
            "iob": s.iob.map { [$0.units, $0.t] as [Any] },
            "insulin": s.insulin.map { [$0.units, $0.t] as [Any?] },
            "battery": s.battery.map { [$0.pct, $0.t] as [Any] },
            "controller": s.controller.map { [$0.pct, $0.t] as [Any] },
            "alarm": s.alarm.map { [$0.kind.rawValue, $0.t] as [Any] },
        ]
        return [
            "status": status,
            "iob": u.iob.map { [$0.t, $0.units] as [Any] },
            "doses": u.doses.map { [$0.t, $0.units, $0.bolus] as [Any] },
            "intervals": u.intervals.map { [$0.kind.rawValue, $0.start, $0.end, $0.why?.rawValue] as [Any?] },
            "modes": u.modes.map {
                [$0.id, $0.kind.rawValue, $0.name, $0.target, $0.start, $0.expectedEnd, $0.end, $0.by.rawValue]
                    as [Any?]
            },
            "parts": u.parts.map { [$0.kind.rawValue, $0.start] as [Any] },
            "alarms": u.alarms.map { [$0.kind.rawValue, $0.t, $0.cleared] as [Any?] },
            "boluses": u.boluses.map(bolus),
            "maxBasal": u.maxBasal,
            "covers": u.covers.map { [$0.from, $0.to] },
        ] as [String: Any?]
    }
}

/// contracts/sources/carelink/pump.json: CareLink's answers → the MiniMed source's pump updates, timeline by timeline
/// (Android's `MiniMedPumpTest`).
@Suite struct CareLinkPumpTests {
    @Test func everyTimeline() throws {
        let data = try Data(contentsOf: Contracts.url("sources/carelink/pump.json"))
        let doc = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        for c in try #require(doc["cases"] as? [[String: Any]]) {
            let name = c["name"] as? String ?? ""
            var clocks = CareLinkClocks()
            var memory = CareLinkPumpMemory()
            for (i, step) in (c["steps"] as? [[String: Any]] ?? []).enumerated() {
                let d = try #require(
                    CareLink.display(step["payload"] as? [String: Any] ?? [:], previous: nil, clocks: clocks))
                clocks = d.clocks
                let (u, m) = CareLinkPumpMap.update(d, memory: memory)
                memory = m
                #expect(
                    CareLinkPumpForms.canon(CareLinkPumpForms.update(u)) == CareLinkPumpForms.canon(step["expect"]),
                    "\(name), step \(i + 1)")
            }
        }
    }
}
