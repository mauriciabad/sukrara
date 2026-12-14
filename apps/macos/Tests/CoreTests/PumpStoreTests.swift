// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The pump stores against contracts/pump/cases/store.json (the cases Android's `PumpStoreContractTest` passes):
/// `PumpFileStore` as written, and again after it is opened anew (the log folded, the old rows moved into months).
@Suite struct PumpStoreTests {
    typealias J = [String: Any]
    let doc = PumpTests.doc("cases/store.json")
    let now: Int64 = 1_797_249_600

    func folder() -> URL { FileManager.default.temporaryDirectory.appending(path: "sukrara-pump-\(UUID().uuidString)") }
    func clock() -> FakeClock { FakeClock(Date(timeIntervalSince1970: TimeInterval(now))) }

    @Test func keepIsTheHubs() { #expect(PumpFeed.keepS == (doc["keep_s"] as! NSNumber).int64Value) }

    @Test func recordIds() {
        for c in (doc["record"] as! J)["cases"] as! [J] {
            #expect(PumpRecord.id(source: c["source"] as! String, record: c["record"] as! String) == c["id"] as? String)
        }
    }

    @Test func cases() async throws {
        for c in doc["cases"] as! [J] {
            let dir = folder()
            defer { try? FileManager.default.removeItem(at: dir) }
            let store = PumpFileStore(directory: dir, clock: clock())
            try await run(c, store)
            try await check(c, store, "as written")
            // opened anew: what the log held is folded in and rows the hub no longer keeps live in their months
            try await check(c, PumpFileStore(directory: dir, clock: clock()), "reopened")
        }
    }

    /// Hundreds of updates over weeks: the log folds every `compactEvery` lines, months fill, nothing is lost.
    @Test func weeksOfUpdatesFoldIntoMonths() async throws {
        let dir = folder()
        defer { try? FileManager.default.removeItem(at: dir) }
        let start = now - 40 * 86_400
        let clock = FakeClock(Date(timeIntervalSince1970: TimeInterval(start)))
        let store = PumpFileStore(directory: dir, clock: clock)
        let info = self.info("a", nil)
        let steps = 40 * 24
        for i in 0..<steps {
            let t = start + Int64(i) * 3600
            if i > 0 { clock.advance(by: 3600) }
            try await store.store(info, PumpUpdate(status: PumpStatus(t: t), iob: [IobPoint(t: t, units: Double(i))]))
        }
        let months = try FileManager.default.contentsOfDirectory(
            atPath: dir.appending(path: "pump-months").path)
        #expect(!months.isEmpty)
        #expect(try await store.rows("a")?.iob.count == steps)
        let reopened = PumpFileStore(directory: dir, clock: clock)
        #expect(try await reopened.rows("a")?.iob.count == steps)
        let last = start + Int64(steps - 1) * 3600
        #expect(try await reopened.replay("a", now: last)?.iob.first?.t == last - 15 * 86_400)
        #expect(try await reopened.replay("a", now: last)?.status?.t == last)
        try await reopened.removeAll()
        #expect(try await PumpFileStore(directory: dir, clock: clock).rows("a") == nil)
    }

    // MARK: - the cases

    func info(_ id: String, _ caps: J?) -> PumpSourceInfo {
        func b(_ k: String) -> Bool { (caps?[k] as? Bool) ?? true }
        return PumpSourceInfo(
            id: id, model: nil, algorithm: .pump,
            caps: PumpCaps(
                liveRate: b("liveRate"), separatesAutoBoluses: b("separatesAutoBoluses"), sendsIob: b("sendsIob"),
                sendsMinus: b("sendsMinus"), sendsMax: b("sendsMax"), liveBolus: b("liveBolus")),
            rank: .online, everyS: 300, delayS: 60)
    }

    func t(_ v: Any?) -> Int64? { (v as? NSNumber).map { now + $0.int64Value } }
    func n(_ v: Any?) -> Double? { (v as? NSNumber)?.doubleValue }
    func rows(_ o: J, _ k: String) -> [[Any]] { (o[k] as? [[Any]]) ?? [] }

    func update(_ o: J) -> PumpUpdate {
        var u = PumpUpdate()
        if let s = o["status"] as? J {
            let at = t(s["t"])!
            u.status = PumpStatus(t: at, insulin: n(s["insulin"]).map { PumpInsulin(units: $0, t: at) })
        }
        u.iob = rows(o, "iob").map { IobPoint(t: t($0[0])!, units: n($0[1])!) }
        u.doses = rows(o, "doses").map { AutoDose(t: t($0[0])!, units: n($0[1])!, bolus: $0[2] as! Bool) }
        u.intervals = rows(o, "intervals").map {
            DeliveryInterval(
                kind: DeliveryKind(rawValue: $0[0] as! String)!, start: t($0[1])!, end: t($0[2]), rate: n($0[3]))
        }
        u.modes = rows(o, "modes").map {
            PumpMode(id: $0[0] as! String, kind: ModeKind(rawValue: $0[1] as! String)!, start: t($0[2])!, end: t($0[3]))
        }
        u.parts = rows(o, "parts").map { PumpPart(kind: PartKind(rawValue: $0[0] as! String)!, start: t($0[1])!) }
        u.alarms = rows(o, "alarms").map {
            PumpAlarm(kind: AlarmKind(rawValue: $0[0] as! String)!, t: t($0[1])!, cleared: t($0[2]))
        }
        u.maxBasal = n(o["maxBasal"])
        u.covers = (o["covers"] as? [Any]).map { PumpSpan(from: t($0[0])!, to: t($0[1])!) }
        return u
    }

    func bolus(_ o: J, record: String) -> PumpBolusDetail {
        let ext = o["ext"] as? [Any]
        return PumpBolusDetail(
            treatment: o["treatment"] as! String, source: o["source"] as! String, record: record,
            programmed: n(o["programmed"]), extUnits: ext.flatMap { n($0[0]) },
            extMinutes: ext.map { ($0[1] as! NSNumber).intValue },
            ended: (o["ended"] as? String).flatMap(BolusEnd.init(rawValue:)),
            unconfirmed: (o["unconfirmed"] as? Bool) ?? false)
    }

    func run(_ c: J, _ store: PumpFileStore) async throws {
        let caps = c["caps"] as? J
        for step in c["steps"] as! [J] {
            if let u = step["update"] as? J {
                try await store.store(info((step["source"] as? String) ?? "a", caps), update(u))
            } else if let id = step["attach"] as? String {
                try await store.attach(info(id, caps))
            } else if let id = step["detach"] as? String {
                try await store.detach(id)
            } else if step["deleteAll"] != nil {
                try await store.removeAll()
            } else if let b = step["bolus"] as? J {
                let record = PumpRecord.id(source: b["source"] as! String, record: b["record"] as! String)
                try await store.putBolus(bolus(b, record: record))
            }
        }
    }

    func check(_ c: J, _ store: PumpFileStore, _ how: String) async throws {
        let name = "\(c["name"] as! String) (\(how))"
        let expect = c["expect"] as! J
        if let a = expect["attached"] as? [String] {
            #expect(try await store.attached().map(\.id) == a, "\(name)")
        }
        for (id, rows) in (expect["stored"] as? J) ?? [:] {
            #expect(written(try await store.rows(id)) == wanted(rows), "\(name): stored \(id)")
        }
        for (id, rows) in (expect["replay"] as? J) ?? [:] {
            #expect(written(try await store.replay(id, now: now)) == wanted(rows), "\(name): replay \(id)")
        }
        for (treatment, b) in (expect["boluses"] as? J) ?? [:] {
            let got = try await store.bolus(treatment)
            if let o = b as? J {
                #expect(
                    got == bolus(o.merging(["treatment": treatment]) { a, _ in a }, record: o["record"] as! String),
                    "\(name)")
            } else {
                #expect(got == nil, "\(name): bolus \(treatment)")
            }
        }
        for (record, treatment) in (expect["byRecord"] as? J) ?? [:] {
            #expect(try await store.bolusOf(record: record) == treatment as? String, "\(name)")
        }
    }

    // MARK: - comparing

    /// One value as the comparison writes it: whole numbers without a fraction (times and units alike).
    func v(_ x: Any?) -> String {
        switch x {
        case nil, is NSNull: return "nil"
        case let b as Bool where !(x is NSNumber) || CFGetTypeID(x as CFTypeRef) == CFBooleanGetTypeID(): return "\(b)"
        case let s as String: return s
        case let n as NSNumber:
            let d = n.doubleValue
            return d == d.rounded() ? "\(Int64(d))" : "\(d)"
        case let d as Double: return d == d.rounded() ? "\(Int64(d))" : "\(d)"
        case let i as Int64: return "\(i)"
        default: return "\(x!)"
        }
    }

    func list(_ rows: [[Any?]]) -> [String] { rows.map { $0.map(v).joined(separator: ",") }.sorted() }

    func wanted(_ e: Any) -> String {
        guard let o = e as? J else { return "nil" }
        let status = (o["status"] as? J).map { "\(v($0["t"])),\(v($0["insulin"]))" } ?? "nil"
        let keys = ["iob", "doses", "intervals", "modes", "parts", "alarms"]
        return
            ([status] + keys.map { list(rows(o, $0).map { $0.map { $0 as Any? } }).joined(separator: ";") } + [
                v(o["maxBasal"])
            ])
            .joined(separator: " | ")
    }

    func written(_ u: PumpUpdate?) -> String {
        guard let u else { return "nil" }
        func rel(_ t: Int64?) -> Any? { t.map { $0 - now } }
        let status = u.status.map { "\(v(rel($0.t))),\(v($0.insulin?.units))" } ?? "nil"
        let all: [[[Any?]]] = [
            u.iob.map { [rel($0.t), $0.units] },
            u.doses.map { [rel($0.t), $0.units, $0.bolus] },
            u.intervals.map { [$0.kind.rawValue, rel($0.start), rel($0.end), $0.rate] },
            u.modes.map { [$0.id, $0.kind.rawValue, rel($0.start), rel($0.end)] },
            u.parts.map { [$0.kind.rawValue, rel($0.start)] },
            u.alarms.map { [$0.kind.rawValue, rel($0.t), rel($0.cleared)] },
        ]
        return ([status] + all.map { list($0).joined(separator: ";") } + [v(u.maxBasal)]).joined(separator: " | ")
    }
}
