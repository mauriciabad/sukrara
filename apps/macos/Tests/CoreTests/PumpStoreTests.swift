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
        let info = self.info("a", [:])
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

    /// #385: the disk is full when the log is folded: the rows on their way to a month are still there for the next time.
    @Test func aFoldTheDiskRefusesLosesNoRow() async throws {
        let dir = folder()
        defer { try? FileManager.default.removeItem(at: dir) }
        let store = PumpFileStore(directory: dir, clock: clock())
        let info = self.info("a", [:])
        let old = now - 40 * 86_400
        try await store.store(info, PumpUpdate(iob: [IobPoint(t: now, units: 1)]))
        try DiskFull.refuse(dir)
        await #expect(throws: (any Error).self) {
            try await store.put(info, PumpUpdate(iob: [IobPoint(t: old, units: 2)]))
        }
        try DiskFull.allow(dir)
        try await store.store(info, PumpUpdate(iob: [IobPoint(t: now - 60, units: 3)]))
        #expect(try await store.rows("a")?.iob.map(\.t).sorted() == [old, now - 60, now])
        #expect(
            try await PumpFileStore(directory: dir, clock: clock()).rows("a")?.iob.map(\.t).sorted()
                == [old, now - 60, now])
    }

    /// `n` minutes from now, as much insulin.
    func row(_ n: Int64) -> PumpUpdate { PumpUpdate(iob: [IobPoint(t: now + n * 60, units: Double(n))]) }

    func units(_ store: PumpFileStore, _ id: String = "a") async throws -> [Double] {
        try await store.rows(id)?.iob.map(\.units).sorted() ?? []
    }

    /// #385: a disk that refuses writes (full): what comes in is there to read all the same, also when Sukrara opens with a log to
    /// fold, and the next write that works puts it all in the files.
    @Test func aRefusedWriteKeepsTheRowsInMemoryUntilOneWorks() async throws {
        let dir = folder()
        defer {
            try? DiskFull.allow(dir)
            try? FileManager.default.removeItem(at: dir)
        }
        let info = self.info("a", [:])
        let store = PumpFileStore(directory: dir, clock: clock())
        try await store.attach(info)
        try await store.store(info, row(1))
        try DiskFull.refuse(dir)
        await #expect(throws: (any Error).self) { try await store.store(info, row(2)) }
        try DiskFull.allow(dir)
        try await store.store(info, row(3))
        try await store.store(info, row(4))
        try DiskFull.refuse(dir)
        let next = PumpFileStore(directory: dir, clock: clock())
        #expect(try await next.attached().map(\.id) == ["a"])
        await #expect(throws: (any Error).self) { try await next.store(info, row(5)) }
        #expect(try await units(next) == [1, 2, 3, 4, 5])
        try DiskFull.allow(dir)
        try await next.store(info, row(6))
        #expect(try await units(PumpFileStore(directory: dir, clock: clock())) == [1, 2, 3, 4, 5, 6])
    }

    /// #385: taken out while the disk is full, the rows of who was followed before don't come back with the next run.
    @Test func rowsTakenOutOnAFullDiskStayOut() async throws {
        let dir = folder()
        defer {
            try? DiskFull.allow(dir)
            try? FileManager.default.removeItem(at: dir)
        }
        let store = PumpFileStore(directory: dir, clock: clock())
        try await store.store(info("a", [:]), row(1))
        try DiskFull.refuse(dir)
        await #expect(throws: (any Error).self) { _ = try await store.take("a") }
        try DiskFull.allow(dir)
        try await store.store(info("b", [:]), row(2))
        let next = PumpFileStore(directory: dir, clock: clock())
        #expect(try await units(next).isEmpty)
        #expect(try await units(next, "b") == [2])
    }

    /// #385: the log's last line was cut short, by a crash or by a disk that took half of it, also in the middle of a letter: the
    /// lines before it are there, and the next one doesn't join it.
    @Test func aLogCutShortLosesOnlyWhatWasCut() async throws {
        let dir = folder()
        defer { try? FileManager.default.removeItem(at: dir) }
        var info = self.info("a", [:])
        info.model = "ö"
        let log = dir.appending(path: "pump-log.jsonl")
        let writer = PumpFileStore(directory: dir, clock: clock())
        try await writer.store(info, row(1))
        let first = try Data(contentsOf: log).count
        try await writer.store(info, row(2))
        let whole = try Data(contentsOf: log)
        let letter = try #require(whole.lastIndex(of: 0xC3)) + 1
        for cut in [first / 2, first - 1, first + 1, letter, whole.count - 2, whole.count - 1] {
            try FileManager.default.removeItem(at: dir)
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            try whole.prefix(cut).write(to: log)
            let store = PumpFileStore(directory: dir, clock: clock())
            try await store.store(info, row(3))
            #expect(await store.issue == nil, "cut at \(cut)")
            let kept = try await units(PumpFileStore(directory: dir, clock: clock()))
            #expect(kept.contains(3) && (kept.contains(1) || cut < first - 1), "cut at \(cut): \(kept)")
        }
    }

    // MARK: - the cases

    func info(_ id: String, _ c: J) -> PumpSourceInfo {
        let caps = c["caps"] as? J
        func b(_ k: String) -> Bool { (caps?[k] as? Bool) ?? true }
        return PumpSourceInfo(
            id: id, model: nil, algorithm: .pump,
            caps: PumpCaps(
                liveRate: b("liveRate"), separatesAutoBoluses: b("separatesAutoBoluses"), sendsIob: b("sendsIob"),
                sendsMinus: b("sendsMinus"), sendsMax: b("sendsMax"), liveBolus: b("liveBolus")),
            rank: (c["rank"] as? String).flatMap(PumpRank.init(rawValue:)) ?? .online, everyS: 300, delayS: 60)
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
        u.boluses = rows(o, "boluses").map { r in
            let ext = r[5] as? [Any]
            return PumpBolusDetail(
                record: r[0] as! String, t: t(r[1])!, treatment: r[2] as? String, delivered: n(r[3]),
                programmed: n(r[4]), extUnits: ext.flatMap { n($0[0]) },
                extMinutes: ext.map { ($0[1] as! NSNumber).intValue },
                ended: (r[6] as? String).flatMap(BolusEnd.init(rawValue:)), unconfirmed: r[7] as! Bool)
        }
        return u
    }

    func run(_ c: J, _ store: PumpFileStore) async throws {
        for step in c["steps"] as! [J] {
            if let u = step["update"] as? J {
                try await store.store(info((step["source"] as? String) ?? "a", c), update(u))
            } else if let id = step["attach"] as? String {
                try await store.attach(info(id, c))
            } else if let id = step["detach"] as? String {
                try await store.detach(id)
            } else if step["deleteAll"] != nil {
                try await store.removeAll()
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
        case let a as [Any?]: return "[" + a.map(v).joined(separator: ",") + "]"
        case let a as [Any]: return "[" + a.map { v($0) }.joined(separator: ",") + "]"
        default: return "\(x!)"
        }
    }

    func list(_ rows: [[Any?]]) -> [String] { rows.map { $0.map(v).joined(separator: ",") }.sorted() }

    func wanted(_ e: Any) -> String {
        guard let o = e as? J else { return "nil" }
        let status = (o["status"] as? J).map { "\(v($0["t"])),\(v($0["insulin"]))" } ?? "nil"
        let keys = ["iob", "doses", "intervals", "modes", "parts", "alarms", "boluses"]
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
            u.boluses.map { b in
                let ext: [Any?]? = b.extUnits.map { [$0, b.extMinutes.map(Double.init)] }
                return [
                    b.record, rel(b.t), b.treatment, b.delivered, b.programmed, ext, b.ended?.rawValue, b.unconfirmed,
                ]
            },
        ]
        return ([status] + all.map { list($0).joined(separator: ";") } + [v(u.maxBasal)]).joined(separator: " | ")
    }
}
