// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The badge stack against contracts/graph/pump/badges.json (Android's PumpBadgesFixtureTest runs the same file):
/// parts → items, their order, texts (English and Spanish), colours, fills and spoken words; and the dent's cases of
/// contracts/graph/place/place.json.
@Suite struct PumpBadgesFixtureTests {
    static func part(_ o: [String: Any]) -> PumpCard.Part {
        func n(_ k: String) -> Double? { (o[k] as? NSNumber)?.doubleValue }
        return PumpCard.Part(
            kind: PartKind(rawValue: o["kind"] as! String)!, look: (o["look"] as? String).flatMap(SiteLook.init),
            days: (o["days"] as? NSNumber)?.intValue, units: n("units"), atLeast: n("atLeast"), pct: n("pct"),
            charging: o["charging"] as? Bool ?? false, leftS: (o["leftS"] as? NSNumber)?.int64Value,
            alarm: (o["alarm"] as? String).flatMap(CareLevel.init))
    }

    static func items(_ c: JSON, _ w: CardWords) -> [PumpBadges.Item] {
        let parts = (c["parts"] as? [[String: Any]] ?? []).map(part)
        let format = BadgeFormat(stored: c["format"] as? String ?? "both")
        let all = PumpBadges.items(parts, words: w, reservoir: format, battery: format)
        return c.number("room").map { PumpBadges.pick(all, room: Int($0)) } ?? all
    }

    static func dump(_ c: JSON) -> String {
        let en = items(c, .en), es = items(c, .es)
        let it = en.map {
            "{\"kind\": \"\($0.kind.rawValue)\", \"icon\": \"\($0.icon.rawValue)\", \"text\": \"\($0.text)\", \"level\": "
                + "\"\($0.level.rawValue)\", \"charging\": \($0.charging), \"fill\": \(($0.fill * 100).rounded() / 100)}"
        }
        func q(_ a: [String]) -> String { "[" + a.map { "\"\($0)\"" }.joined(separator: ", ") + "]" }
        return "{\"items\": [\(it.joined(separator: ", "))], \"es\": \(q(es.map(\.text))), \"spoken\": {\"en\": "
            + "\(q(en.map(\.spoken))), \"es\": \(q(es.map(\.spoken)))}}"
    }

    @Test(arguments: GraphFixtures.cases("pump/badges.json"))
    func items(_ c: JSON) {
        guard c["expect"] != nil else {
            Issue.record("no expect; got \(Self.dump(c))")
            return
        }
        let e = c.expect
        let en = Self.items(c, .en), es = Self.items(c, .es)
        let want = e["items"] as? [[String: Any]] ?? []
        #expect(want.count == en.count, "\(Self.dump(c))")
        for (w, i) in zip(want, en) {
            #expect(w["kind"] as? String == i.kind.rawValue)
            #expect(w["icon"] as? String == i.icon.rawValue)
            #expect(w["text"] as? String == i.text)
            #expect(w["level"] as? String == i.level.rawValue)
            #expect(w["charging"] as? Bool == i.charging)
            #expect(abs(((w["fill"] as? NSNumber)?.doubleValue ?? -1) - i.fill) <= 0.01)
        }
        #expect(e["es"] as? [String] == es.map(\.text))
        let spoken = e.child("spoken")
        #expect(spoken["en"] as? [String] == en.map(\.spoken))
        #expect(spoken["es"] as? [String] == es.map(\.spoken))
    }

    /// place.json `dent`: the rows the bottom part holds, their tops, and where each dented layer starts again.
    @Test func dent() {
        let cases = (GraphFixtures.object("place/place.json")["dent"] as? [[String: Any]] ?? []).map(JSON.init)
        #expect(cases.count >= 6)
        func r(_ v: CGFloat?) -> Double? { v.map { (Double($0) * 10).rounded() / 10 } }
        for c in cases {
            let chart = c.child("chart")
            let h = CGFloat(chart.number("h") ?? 0)
            let ts = GlucoseGraph.textScale(CGFloat(c.number("fontScale") ?? 1))
            let band = PumpArea.fits(h, d: 1, t: ts)
            let dent = PumpDent.of(
                Self.items(c, .en), minX: 0, maxY: h, lane1: CGFloat(c.number("lane1") ?? 0),
                under: band ? PumpArea.Strip() : nil,
                sensor: c.string("sensor"), d: 1, ts: ts)
            let got =
                "{\"band\": \(band), \"room\": \(dent.room), \"rows\": ["
                + dent.rows.map { "[\"\($0.item.text)\", \(r($0.y)!)]" }.joined(separator: ", ") + "], \"x\": ["
                + [dent.bandX, dent.laneX, dent.hourX].map { r($0).map { "\($0)" } ?? "null" }.joined(separator: ", ")
                + "]}"
            let e = c.expect
            guard c["expect"] != nil else {
                Issue.record("\(c.testDescription): no expect; got \(got)")
                continue
            }
            let rows = e["rows"] as? [[Any]] ?? []
            let xs = e["x"] as? [Any] ?? []
            func near(_ a: Any?, _ b: Double?) -> Bool {
                guard let b else { return a is NSNull || a == nil }
                return ((a as? NSNumber)?.doubleValue).map { abs($0 - b) <= 0.05 } ?? false
            }
            let ok =
                e.bool("band") == band && (e["room"] as? Int) == dent.room && rows.count == dent.rows.count
                && zip(rows, dent.rows).allSatisfy { $0[0] as? String == $1.item.text && near($0[1], r($1.y)) }
                && xs.count == 3 && near(xs[0], r(dent.bandX)) && near(xs[1], r(dent.laneX))
                && near(xs[2], r(dent.hourX))
            #expect(ok, "\(c.testDescription): got \(got)")
        }
    }

    /// `PumpCard.parts` from the hub's state: the site's days, insulin's time from a pod's own life counted from the
    /// status's time, the battery's drop since the part's start, the pump's own alarms as levels.
    @Test func partsFromTheHub() throws {
        let t: Int64 = 1_800_000_000, now = t + 3600
        var s = PumpState()
        s.status = PumpStatus(
            t: t, insulin: PumpInsulin(units: 112, t: t), battery: PumpBattery(pct: 80, charging: false, t: t),
            controller: PumpBattery(pct: 46, t: t))
        s.parts = [
            PumpPart(kind: .site, look: .pod, lifeDays: 3, start: t - 86_400),
            PumpPart(kind: .battery, start: t - 5 * 86_400),
        ]
        s.alarms = [
            PumpAlarm(kind: .insulinLow, t: t - 60), PumpAlarm(kind: .batteryLow, t: t - 600, cleared: t - 300),
        ]
        let p = PumpCard.parts(s, now: now, params: PumpParams(zone: TimeZone(identifier: "UTC")!))
        #expect(p.map(\.kind) == [.site, .insulin, .battery, .controller])
        #expect(p[0].look == .pod && p[0].days == 2 && p[0].alarm == nil)
        #expect(p[1].units == 112 && p[1].leftS == 2 * 86_400 - 3600 && p[1].alarm == .warning)
        let battery = try #require(p[2].leftS)
        #expect(abs(battery - (1_728_000 - 3600)) <= 60 && p[2].alarm == nil)
        #expect(p[3].pct == 46)
    }

    /// A *Set changed* entry (this Mac's, or the phone's synced over the link) resets the site badge's clock; a
    /// deleted one gives it back; a reservoir alone never moves it (S3).
    @Test func aSetChangedEntryResetsTheSite() {
        let t: Int64 = 1_800_000_000, now = t + 3600
        let utc = TimeZone(identifier: "UTC")!
        var s = PumpState()
        s.status = PumpStatus(t: t, model: "minimed_780g", insulin: PumpInsulin(units: 112, t: t))
        s.parts = [
            PumpPart(kind: .site, look: .set, type: nil, lifeDays: nil, start: t - 4 * 86_400, by: .pump),
            PumpPart(kind: .insulin, start: t - 600, by: .pump),
        ]
        let params = PumpParams(zone: utc, sets: SetConfig([MySet(id: "minimed-mio-advance", days: 3)]))
        let before = PumpCard.parts(s, now: now, params: params)
        #expect(before.first?.kind == .site && (before.first?.days ?? 0) < 0)
        let synced = Treatment(k: .site, a: 0, t: now - 60, u: 1, o: .phone, st: "minimed-extended", sd: 7)
        let after = PumpCard.parts(s, now: now, params: params, sites: [SiteEntry(synced)!])
        #expect(after.first?.days == 7)
        var deleted = synced
        deleted.del = true
        #expect(
            PumpCard.parts(s, now: now, params: params, sites: [SiteEntry(deleted)!]).first?.days == before.first?.days)
    }

    /// A set only the pump reported has the wearer's own days here too: the part comes with them, and this Mac's own list
    /// says nothing about someone else's set.
    @Test func aSetThroughSukraraHasTheWearersDays() {
        let t: Int64 = 1_800_000_000
        var s = PumpState()
        s.status = PumpStatus(t: t, model: "minimed_780g")
        s.parts = [PumpPart(kind: .site, start: t - 2 * 86_400, by: .pump)]
        var hers = PumpParams(dayStartMin: 0, zone: TimeZone(identifier: "UTC")!)
        hers.sets = SetConfig([MySet(id: "own-1a2b3c4d", days: 4, name: "The blue one", look: "grip")])
        #expect(PumpCard.parts(s, now: t, params: hers).first?.days == 2)
        s.parts = PumpSets.told(parts: s.parts, entries: [], now: t, config: hers.sets)
        s.source = PumpSourceInfo(
            id: "sukrara", model: "minimed_780g", algorithm: .pump,
            caps: PumpCaps(
                liveRate: false, separatesAutoBoluses: true, sendsIob: true, sendsMinus: false, sendsMax: false,
                liveBolus: false), rank: .sukrara, everyS: 300,
            delayS: 0)
        var mine = hers
        mine.sets = SetConfig([MySet(id: "own-1a2b3c4d", days: 9, name: "Mine", look: "pod")])
        #expect(PumpCard.parts(s, now: t, params: mine).first?.days == 2)
    }
}
