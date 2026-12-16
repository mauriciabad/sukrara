// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraTesting
import Testing

/// The hub's rules against contracts/pump/cases/hub.json (the cases Android's `PumpHubContractTest` passes), plus
/// the merge and the A1 logic wired.
@Suite struct PumpHubTests {
    typealias J = [String: Any]
    let doc = PumpTests.doc("cases/hub.json")
    let now: Int64 = 1_797_249_600
    static let all = PumpCaps(
        liveRate: true, separatesAutoBoluses: true, sendsIob: true, sendsMinus: true, sendsMax: true, liveBolus: true)

    func info(
        _ id: String = "s", rank: PumpRank = .online, every: Int64 = 300, delay: Int64 = 60, caps: PumpCaps = all
    ) -> PumpSourceInfo {
        PumpSourceInfo(id: id, model: nil, algorithm: .pump, caps: caps, rank: rank, everyS: every, delayS: delay)
    }

    func i64(_ v: Any?) -> Int64 { (v as! NSNumber).int64Value }

    @Test func freshness() {
        #expect(PumpFresh.floorS == i64(doc["floor_s"]))
        #expect(PumpFresh.marginS == i64(doc["margin_s"]))
        #expect(PumpFresh.lostS == i64(doc["lost_s"]))
        for c in doc["fresh"] as! [J] {
            let stale = PumpFresh.staleAfterS(everyS: i64(c["every"]), delayS: i64(c["delay"]))
            #expect(stale == i64(c["stale"]), "\(c["name"]!)")
            #expect(PumpFresh.lostAfterS(stale) == i64(c["lost"]), "\(c["name"]!)")
        }
        for c in doc["link"] as! [J] {
            let got = PumpFresh.link(
                now, t: now - i64(c["age"]), info: info(every: i64(c["every"]), delay: i64(c["delay"])))
            #expect(got.rawValue == c["expect"] as? String, "\(c["name"]!)")
        }
    }

    @Test func pick() {
        for c in doc["pick"] as! [J] {
            let feeds = (c["sources"] as! [J]).map { s in
                PumpFeed(
                    info: info(s["id"] as! String, rank: PumpRank(rawValue: s["rank"] as! String)!),
                    status: (s["age"] as? NSNumber).map { PumpStatus(t: now - $0.int64Value) })
            }
            #expect(PumpPick.pick(now, feeds: feeds)?.info.id == c["expect"] as? String, "\(c["name"]!)")
            #expect(PumpState.of(now, feeds: feeds).source?.id == c["expect"] as? String, "\(c["name"]!)")
        }
    }

    @Test func history() {
        let cases = (doc["history"] as! J)["cases"] as! [J]
        func ages(_ o: J, _ k: String) -> [Int64] { (o[k] as! [NSNumber]).map { now - $0.int64Value } }
        func spans(_ o: J) -> [[Int64]] { (o["intervals"] as! [[NSNumber]]).map { $0.map { now - $0.int64Value } } }
        func feed(_ o: J, _ info: PumpSourceInfo, _ status: PumpStatus?) -> PumpFeed {
            var f = PumpFeed(info: info, status: status)
            f.iob = ages(o, "iob").map { IobPoint(t: $0, units: 1) }
            f.doses = ages(o, "doses").map { AutoDose(t: $0, units: 0.1, bolus: true) }
            f.intervals = spans(o).map { DeliveryInterval(kind: .automated, start: $0[0], end: $0[1], rate: 1) }
            f.alarms = ages(o, "alarms").map { PumpAlarm(kind: .occlusion, t: $0, cleared: $0) }
            f.parts = ages(o, "parts").map { PumpPart(kind: .insulin, start: $0) }
            return f
        }
        for c in cases {
            let name = c["name"] as! String
            let read = feed(c["read"] as! J, info("ns"), PumpStatus(t: now))
            // one history, or several (each with its id)
            let imported =
                (c["imported"] as? [J])?.map { feed($0, info($0["id"] as! String, rank: .imported), nil) }
                ?? [feed(c["imported"] as! J, info("tidepool", rank: .imported), nil)]
            let e = c["expect"] as! J
            for st in [
                PumpState.of(now, feeds: [read] + imported), PumpState.of(now, feeds: imported.reversed() + [read]),
            ] {
                #expect(st.source?.id == "ns", "\(name)")
                #expect(st.intervals.map { [$0.start, $0.end!] } == spans(e), "\(name)")
                #expect(st.iob.map(\.t) == ages(e, "iob"), "\(name)")
                #expect(st.doses.map(\.t) == ages(e, "doses"), "\(name)")
                #expect(st.alarms.map(\.t) == ages(e, "alarms"), "\(name)")
                #expect(st.parts.map(\.start) == ages(e, "parts"), "\(name)")
            }
        }
    }

    @Test func kin() {
        let cases = (doc["kin"] as! J)["cases"] as! [J]
        #expect(!cases.isEmpty)
        func ages(_ o: J, _ k: String) -> [Int64] { (o[k] as! [NSNumber]).map { now - $0.int64Value } }
        func spans(_ o: J) -> [[Int64]] { (o["intervals"] as! [[NSNumber]]).map { $0.map { now - $0.int64Value } } }
        func feed(_ o: J) -> PumpFeed {
            var i = info(o["id"] as! String, rank: PumpRank(rawValue: o["rank"] as! String)!)
            i.system = o["system"] as? String
            let t = now - i64(o["age"])
            var st = PumpStatus(t: t)
            if let a = o["automation"] as? [Any] {
                st.automation = PumpAutomation(
                    state: Automation(rawValue: a[0] as! String)!, t: now - (a[1] as! NSNumber).int64Value)
            }
            if let u = o["insulin"] as? NSNumber { st.insulin = PumpInsulin(units: u.doubleValue, t: t) }
            var f = PumpFeed(info: i, status: st)
            f.iob = ages(o, "iob").map { IobPoint(t: $0, units: 1) }
            f.doses = ages(o, "doses").map { AutoDose(t: $0, units: 0.1, bolus: true) }
            f.intervals = spans(o).map { DeliveryInterval(kind: .automated, start: $0[0], end: $0[1], rate: 1) }
            f.alarms = ages(o, "alarms").map { PumpAlarm(kind: .occlusion, t: $0, cleared: $0) }
            f.parts = ages(o, "parts").map { PumpPart(kind: .insulin, start: $0) }
            return f
        }
        for c in cases {
            let name = c["name"] as! String
            let feeds = (c["feeds"] as! [J]).map(feed)
            let e = c["expect"] as! J
            for st in [PumpState.of(now, feeds: feeds), PumpState.of(now, feeds: feeds.reversed())] {
                #expect(st.source?.id == e["source"] as? String, "\(name)")
                #expect(st.intervals.map { [$0.start, $0.end!] } == spans(e), "\(name)")
                #expect(st.iob.map(\.t) == ages(e, "iob"), "\(name)")
                #expect(st.doses.map(\.t) == ages(e, "doses"), "\(name)")
                #expect(st.alarms.map(\.t) == ages(e, "alarms"), "\(name)")
                #expect(st.parts.map(\.start) == ages(e, "parts"), "\(name)")
                #expect(st.status?.automation?.state.rawValue == e["automation"] as? String, "\(name)")
                #expect(st.status?.insulin?.units == (e["insulin"] as? NSNumber)?.doubleValue, "\(name)")
            }
        }
    }

    var update: PumpUpdate {
        PumpUpdate(
            status: PumpStatus(
                t: now, delivery: PumpDeliveryNow(kind: .automated, rate: 1.0, t: now),
                iob: PumpIob(units: -0.4, counts: .net, t: now),
                bolus: PumpBolus(phase: .delivering, delivered: 1, programmed: 3, t: now)),
            iob: [IobPoint(t: now, units: -0.4)],
            doses: [
                AutoDose(t: now - 300, units: 0.05, bolus: false), AutoDose(t: now - 300, units: 0.2, bolus: true),
            ],
            intervals: [DeliveryInterval(kind: .automated, start: now - 600, rate: 0.8)],
            maxBasal: 3)
    }

    @Test func capabilities() {
        let cases = (doc["caps"] as! J)["cases"] as! [J]
        #expect(!cases.isEmpty)
        for c in cases {
            let name = c["name"] as! String
            let k = c["caps"] as! J
            func cap(_ key: String) -> Bool { k[key] as? Bool ?? true }
            let caps = PumpCaps(
                liveRate: cap("liveRate"), separatesAutoBoluses: cap("separatesAutoBoluses"), sendsIob: cap("sendsIob"),
                sendsMinus: cap("sendsMinus"), sendsMax: cap("sendsMax"), liveBolus: cap("liveBolus"))
            let f = PumpFeed(info: info(caps: caps)).apply(update, now: now)
            let e = c["expect"] as! J
            PumpTests.near(PumpTests.num(e["rate"]), f.status?.delivery?.rate, name)
            PumpTests.near(PumpTests.num(e["intervalRate"]), f.intervals.first?.rate, name)
            let doses = (e["doses"] as! [[Any]]).map { "\(PumpTests.num($0[0])!) \($0[1] as! Bool)" }
            #expect(doses == f.doses.map { "\($0.units) \($0.bolus)" }, "\(name)")
            if let iob = PumpTests.num(e["iob"]) {
                PumpTests.near(iob, f.status?.iob?.units, name)
                PumpTests.near(iob, f.iob.first?.units, name)
            } else {
                #expect(f.status?.iob == nil && f.iob.isEmpty, "\(name)")
            }
            #expect((f.status?.bolus != nil) == (e["bolus"] as! Bool), "\(name)")
            PumpTests.near(PumpTests.num(e["maxBasal"]), f.maxBasal, name)
        }
    }

    /// A status that carries her usual and peak (a follower's `sukrara` source) gives them as sent (hub.json `said`).
    @Test func sentUsualAndPeak() {
        let said = doc["said"] as! J
        let at = i64(said["now"])
        let doses = (said["doses"] as! [[Any]]).map {
            AutoDose(t: i64($0[0]), units: PumpTests.num($0[1])!, bolus: $0[2] as! Bool)
        }
        let none = PumpCaps(
            liveRate: false, separatesAutoBoluses: false, sendsIob: false, sendsMinus: false, sendsMax: false,
            liveBolus: false)
        let cases = said["cases"] as! [J]
        #expect(!cases.isEmpty)
        for c in cases {
            let name = c["name"] as! String
            var s = PumpState()
            s.source = info(every: 300, delay: 0, caps: none)
            s.status = PumpStatus(t: at, usual: PumpTests.num(c["usual"]), peak: PumpTests.num(c["peak"]))
            s.doses = doses
            s.slots = PumpRate.slots(doses)
            let n = s.now(at, params: PumpParams(scale: Self.longestTip(PumpTests.num(c["tipFixed"]))))!
            let e = c["expect"] as! J
            #expect((n.usual == nil) == (e["usual"] is NSNull), "\(name)")
            PumpTests.near(PumpTests.num(e["usual"]), n.usual, name)
            #expect((n.full == nil) == (e["full"] is NSNull), "\(name)")
            PumpTests.near(PumpTests.num(e["full"]), n.full, name)
            PumpTests.near(PumpTests.num(e["peak"]), n.peak, name)
            PumpTests.near(PumpTests.num(e["rate"]), n.rate.uh, name)
        }
    }

    /// A scale whose longest tip is `uh` u/h, whatever her usual is; nil = the automatic one.
    static func longestTip(_ uh: Double?) -> PumpScale {
        uh.map { PumpScale(auto: false, tipTimes: 0, tipExtra: $0) } ?? PumpScale()
    }

    @Test func mergeUpsertsByKeyCoversItsSpanAndKeepsFifteenDays() {
        var src = info()
        src.caps.liveRate = false
        var f = PumpFeed(info: src).apply(
            PumpUpdate(
                iob: [
                    IobPoint(t: now - 600, units: 1), IobPoint(t: now - 300, units: 1.2),
                    IobPoint(t: now - 16 * 86_400, units: 3),
                ],
                modes: [PumpMode(id: "m", kind: .less, start: now - 900)],
                parts: [PumpPart(kind: .site, start: now - 20 * 86_400)]),
            now: now)
        // older than 15 days goes, except each part's newest session
        #expect(f.iob.map(\.t) == [now - 600, now - 300])
        #expect(f.parts.count == 1)
        f = f.apply(
            PumpUpdate(
                iob: [IobPoint(t: now - 300, units: 1.3)],
                modes: [PumpMode(id: "m", kind: .less, start: now - 900, end: now - 60)]),
            now: now)
        #expect(f.iob.map(\.units) == [1, 1.3])
        #expect(f.modes.map(\.end) == [now - 60])
        // an answer that mirrors its span: the doses and bolus details there that it no longer holds go; active
        // insulin, modes and alarms are said as seen and stay
        f = f.apply(
            PumpUpdate(
                doses: [
                    AutoDose(t: now - 600, units: 0.1, bolus: false), AutoDose(t: now - 300, units: 0.1, bolus: false),
                ],
                boluses: [PumpBolusDetail(record: "r1", t: now - 300, unconfirmed: true)]), now: now)
        f = f.apply(
            PumpUpdate(
                iob: [IobPoint(t: now, units: 0.9)], doses: [AutoDose(t: now, units: 0.1, bolus: false)],
                covers: PumpSpan(from: now - 450, to: now)), now: now)
        #expect(f.iob.map(\.t) == [now - 600, now - 300, now])
        #expect(f.doses.map(\.t) == [now - 600, now])
        #expect(f.boluses.isEmpty)
        #expect(f.modes.count == 1)
        let st = PumpStatus(t: now)
        f = f.apply(PumpUpdate(status: st), now: now)
        #expect(f.status == st)
        #expect(f.apply(PumpUpdate(), now: now).status == st)
    }

    @Test func theA1LogicIsWiredWithTheSourcesBolusWindow() {
        // a Control-IQ-like rate source: its automatic boluses count over 60 min, not the 30-min window
        var src = info()
        src.bolusWindowMin = 60
        let f = PumpFeed(info: src).apply(
            PumpUpdate(
                status: PumpStatus(
                    t: now, automation: PumpAutomation(state: .automatic, t: now),
                    delivery: PumpDeliveryNow(kind: .automated, rate: 1, t: now)),
                doses: [AutoDose(t: now - 45 * 60, units: 1.2, bolus: true)],
                intervals: [DeliveryInterval(kind: .automated, start: now - 3600, rate: 1)]),
            now: now)
        let utc = PumpParams(zone: TimeZone(identifier: "UTC")!)
        let n = PumpState.of(now, feeds: [f]).now(now, params: utc)!
        #expect(n.rate.flow == .flowing)
        PumpTests.near(2.2, n.rate.uh, "bolus window")
        #expect(n.link == .fresh)
        PumpTests.near(
            1, PumpState.of(now, feeds: [f]).now(now, params: PumpParams(corrections: false))!.rate.uh, "off")
        #expect(n.usual == nil && n.full == nil)
        PumpTests.near(
            3, PumpState.of(now, feeds: [f]).now(now, params: PumpParams(scale: Self.longestTip(3)))!.full, "fixed")
        #expect(n.peak == PumpPeak.untilWeek)
        // old data: the last rate known, struck; nothing heard → no PumpNow
        let old = PumpState.of(now + 1200, feeds: [f]).now(now + 1200)!
        #expect(old.link == .old)
        PumpTests.near(2.2, old.rate.uh, "old")
        #expect(PumpState.of(now, feeds: [PumpFeed(info: src)]).now(now) == nil)
        #expect(PumpState.none.now(now) == nil)
    }

    @Test func theHubAttachesPicksAndDetaches() {
        var hub = PumpHub()
        let mm = info("minimed", rank: .phoneApp)
        let ns = info("nightscout", rank: .online)
        func state() -> PumpState { hub.state(now, glucose: nil, madeUp: ["minimed", "nightscout"]) }
        hub.attach(mm)
        hub.attach(ns)
        #expect(state().source?.id == "minimed")
        hub.apply(PumpUpdate(status: PumpStatus(t: now - 600)), from: "minimed", now: now)
        hub.apply(PumpUpdate(status: PumpStatus(t: now - 60)), from: "nightscout", now: now)
        // MiniMed old, Nightscout fresh: Nightscout
        #expect(state().source?.id == "nightscout")
        #expect(state().attached == ["nightscout", "minimed"])
        hub.detach("nightscout")
        #expect(state().source?.id == "minimed")
        // the same id again starts empty
        hub.attach(mm)
        #expect(state().status == nil)
        hub.detach("minimed")
        #expect(state() == .none)
    }

    /// Whose pump (`PumpPerson`): a feed that isn't known to be the person's is never read, alone or beside theirs, and
    /// its rows never fill theirs.
    @Test func anotherPersonsPumpIsNeverRead() {
        var hub = PumpHub()
        for (id, units) in [("medtrum", 4.5), ("nightscout:0000000b", 3.0), ("sukrara", 0.4)] {
            hub.attach(info(id, rank: id == "sukrara" ? .sukrara : .online))
            hub.apply(
                PumpUpdate(
                    status: PumpStatus(t: now - 60, iob: PumpIob(units: units, counts: .bolus, t: now - 60)),
                    iob: [IobPoint(t: now - 60, units: units)]), from: id, now: now)
        }
        let child = hub.state(now, glucose: PumpGlucose(source: .sukrara))
        #expect(child.status?.iob?.units == 0.4)
        #expect(child.iob.map(\.units) == [0.4])
        #expect(child.attached == ["sukrara"])
        #expect(hub.state(now, glucose: PumpGlucose(source: .libreLinkUp)) == .none)
        #expect(hub.state(now, glucose: PumpGlucose(source: .nightscout, site: "nightscout:0000000a")) == .none)
        #expect(hub.state(now, glucose: nil) == .none)
    }

    @Test func theNewestActiveInsulinIsTheNumberNow() throws {
        let cases = try #require((doc["iob"] as? J)?["cases"] as? [J])
        #expect(cases.count == 4)
        for c in cases {
            let name = c["name"] as! String
            let age = i64(c["age"])
            var st = PumpStatus(t: now - age)
            if let own = c["status"] as? [NSNumber] {
                st.iob = PumpIob(units: own[0].doubleValue, counts: .bolus, t: now - own[1].int64Value)
            }
            var f = PumpFeed(info: info("minimed", rank: .online), status: st)
            f.iob = (c["points"] as! [[NSNumber]]).map { IobPoint(t: now - $0[0].int64Value, units: $0[1].doubleValue) }
            let got = try #require(PumpState.of(now, feeds: [f]).status)
            #expect(got.t == now - age, "\(name)")
            let e = c["expect"] as? [NSNumber]
            #expect(got.iob?.units == e?[0].doubleValue, "\(name)")
            #expect(got.iob?.t == e.map { now - $0[1].int64Value }, "\(name)")
        }
    }
}
