// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The floor line and the pump's band against contracts/graph/pump/floor.json (Android's PumpFloorFixtureTest runs the
/// same file): the hub's data → segments, their layout on a plot, the band's room rule on every card surface, what
/// VoiceOver says.
@Suite struct PumpFloorFixtureTests {
    static let root = GraphFixtures.object("pump/floor.json")
    static let now = Int64((root["now"] as? NSNumber)?.int64Value ?? 0)

    static func list(_ key: String) -> [JSON] { (root[key] as? [[String: Any]] ?? []).map(JSON.init) }
    static func t(_ a: Any?) -> Int64 { now + ((a as? NSNumber)?.int64Value ?? 0) }
    static func tn(_ a: Any?) -> Int64? { (a as? NSNumber).map { now + $0.int64Value } }

    static func segs(_ a: Any?) -> [FloorSegment] {
        (a as? [[Any]] ?? []).map { x in
            FloorSegment(
                kind: FloorKind(rawValue: x[0] as! String)!, start: t(x[1]), end: t(x[2]), icon: x[3] as! Bool,
                percent: x.count > 4 ? (x[4] as? NSNumber)?.intValue : nil)
        }
    }
    static func spans(_ a: Any?) -> [ExtendedSpan] {
        (a as? [[Any]] ?? []).map { ExtendedSpan(start: t($0[0]), end: t($0[1]), running: $0[2] as! Bool) }
    }

    /// A case's hub data (bands.json "states" reads the same).
    static func hub(_ c: JSON) -> (PumpStatus, [AutoSlot], [DeliveryInterval], [PumpMode], [IobPoint]) {
        let st = c.child("status")
        let auto = st["automation"] as? [String: Any]
        let b = st["bolus"] as? [String: Any]
        let status = PumpStatus(
            t: Self.t(st["t"]),
            automation: auto.map {
                PumpAutomation(
                    state: Automation(rawValue: $0["state"] as! String)!, since: Self.tn($0["since"]),
                    t: Self.t(st["t"]))
            },
            bolus: b.map {
                PumpBolus(
                    phase: BolusPhase(rawValue: $0["phase"] as! String)!,
                    extMinutes: ($0["extMinutes"] as? NSNumber)?.intValue, end: Self.tn($0["end"]),
                    ended: ($0["ended"] as? String).flatMap(BolusEnd.init(rawValue:)), t: Self.t($0["t"]))
            })
        var slots: [AutoSlot] = []
        var iob: [IobPoint] = []
        if let p = c["pattern"] as? [String: Any] {
            let from = Self.t(p["from"])
            for (i, ch) in (p["slots"] as! String).enumerated() {
                let s = from + 300 * Int64(i)
                if ch == "x" { slots.append(AutoSlot(start: s, basal: 0.05, count: 1)) }
                if ch != " " { iob.append(IobPoint(t: s, units: 1)) }
            }
        }
        let intervals = (c["intervals"] as? [[String: Any]] ?? []).map { o in
            DeliveryInterval(
                kind: DeliveryKind(rawValue: o["kind"] as! String)!, start: Self.t(o["start"]),
                end: Self.tn(o["end"]),
                expectedEnd: Self.tn(o["expectedEnd"]), rate: (o["rate"] as? NSNumber)?.doubleValue,
                percent: (o["percent"] as? NSNumber)?.doubleValue,
                why: (o["why"] as? String).flatMap(SuspendWhy.init(rawValue:)))
        }
        let modes = (c["modes"] as? [[String: Any]] ?? []).enumerated().map { i, o in
            PumpMode(
                id: "m\(i)", kind: ModeKind(rawValue: o["kind"] as! String)!,
                percent: (o["percent"] as? NSNumber)?.doubleValue, start: Self.t(o["start"]),
                expectedEnd: Self.tn(o["expectedEnd"]), end: Self.tn(o["end"]))
        }
        return (status, slots, intervals, modes, iob)
    }

    @Test func segments() {
        let cases = Self.list("segments")
        #expect(cases.count >= 20)
        for c in cases {
            let name = c.string("name") ?? "?"
            let (status, slots, intervals, modes, iob) = Self.hub(c)
            let ex = c.expect
            #expect(
                PumpFloor.segments(status, slots: slots, intervals: intervals, modes: modes, iob: iob, now: Self.now)
                    == Self.segs(ex["segments"]), "\(name)")
            #expect(PumpFloor.extended(status.bolus, now: Self.now) == Self.spans(ex["extended"]), "\(name) extended")
        }
    }

    @Test func layout() {
        for c in Self.list("layout") {
            let name = c.string("name") ?? "?"
            let w = c["window"] as! [NSNumber], p = c["plot"] as! [NSNumber]
            let from = Self.t(w[0]), end = Self.t(w[1])
            let left = CGFloat(p[0].doubleValue), right = CGFloat(p[1].doubleValue)
            let drawn = PumpFloor.layout(
                Self.segs(c["segments"]), from: from, end: end, left: left, right: right, d: 1)
            let want = c.expect["drawn"] as? [[Any]] ?? []
            #expect(drawn.count == want.count, "\(name): \(drawn)")
            for (d, e) in zip(drawn, want) {
                #expect(d.kind.rawValue == e[0] as? String, "\(name)")
                #expect(abs(d.a - CGFloat((e[1] as! NSNumber).doubleValue)) < 0.01, "\(name) a")
                #expect(abs(d.b - CGFloat((e[2] as! NSNumber).doubleValue)) < 0.01, "\(name) b")
                if let ix = e[3] as? NSNumber {
                    #expect(d.iconX.map { abs($0 - CGFloat(ix.doubleValue)) < 0.01 } == true, "\(name) icon")
                } else {
                    #expect(d.iconX == nil, "\(name) icon")
                }
            }
            let stretches = PumpFloor.stretches(
                Self.spans(c["extended"]), from: from, end: end, left: left, right: right, d: 1)
            let ws = c.expect["stretches"] as? [[Any]] ?? []
            #expect(stretches.count == ws.count, "\(name): \(stretches)")
            for (s, e) in zip(stretches, ws) {
                #expect(abs(s.a - CGFloat((e[0] as! NSNumber).doubleValue)) < 0.01, "\(name)")
                #expect(abs(s.b - CGFloat((e[1] as! NSNumber).doubleValue)) < 0.01, "\(name)")
                #expect(s.running == e[2] as? Bool, "\(name)")
            }
        }
    }

    @Test func band() {
        for c in Self.list("band") {
            let t = GlucoseGraph.textScale(CGFloat(c.number("fontScale")!))
            let under = PumpArea.Strip(area: c.bool("area") ?? true, line: c.bool("line") ?? true)
            #expect(
                PumpArea.fits(CGFloat(c.number("h")!), d: 1, t: t, under: under) == c.bool("fits"),
                "\(c.string("name") ?? "?")")
        }
    }

    @Test func spoken() {
        // basal at 0 is said once it is on her line
        let every = PumpLook.lineDefaults.union([.holding])
        for (lang, w) in [("en", CardWords.en), ("es", CardWords.es)] {
            for c in Self.list("spoken") {
                let chart = PumpChart(
                    iob: (c["iob"] as? [[NSNumber]] ?? []).map {
                        IobPoint(t: Self.now + $0[0].int64Value, units: $0[1].doubleValue)
                    },
                    floor: Self.segs(c["floor"]), extended: Self.spans(c["extended"]))
                let card = PumpCard(
                    t: Self.now - Int64(c.number("age") ?? 0), iob: c.number("iobNow"), rate: nil, stale: 360,
                    chart: chart)
                let want = (c.expect[lang] as? String)
                #expect(
                    PumpArea.spoken(card, now: Self.now, words: w, line: every) == want,
                    "\(c.string("name") ?? "?") \(lang)")
            }
        }
    }

    /// The band on every registered card surface size of the Mac, the iPhone and the Apple Watch: drawn where the chart's area leaves the plot 56 dp beside
    /// it (`PumpArea.fits`), else it gives way, and never a plot under 56 dp; the answers are floor.json `surfaces.mac`,
    /// `surfaces.iphone` and `surfaces.applewatch`.
    @Test(arguments: ["mac", "iphone", "applewatch"]) func bandFollowsTheRoomRuleOnEverySurface(platform: String) {
        let entries = GraphFixtures.surfaces([platform])
        let tt = TimeInterval(Self.now)
        let readings = (0..<144).map { i in
            GraphReading(t: tt - Double(143 - i) * 300, v: 120 + 40 * sin(Double(i) / 12), rate: 0.4)
        }
        let iob = (0...144).map { IobPoint(t: Self.now - Int64($0) * 300, units: 1 + Double($0 % 7)) }
        let pump = PumpCard(
            t: Self.now, iob: 2.4, rate: 0.5,
            chart: PumpChart(
                iob: iob, floor: [FloorSegment(kind: .holding, start: Self.now - 3600, end: Self.now, icon: true)]))
        var got: [String: Bool] = [:]
        for s in CardSurface.allCases where s != .test && !s.glyph {
            let e = entries.first { $0["id"] as? String == s.rawValue }
            for size in (e?["sizes"] as? [[NSNumber]] ?? []).map({
                CGSize(width: $0[0].doubleValue, height: $0[1].doubleValue)
            }) {
                let st = s.style(GraphConfig(), sensor: nil, pump: pump)
                // a surface that draws its chart in a box of its own (the card guide) draws the chart part there
                let parts = e?["parts"] as? [String] ?? []
                let lay = GlucoseCard.draw(
                    cardContext(size), size: size, readings: readings, marks: [], now: tt, st,
                    GraphPalette.of(dark: false),
                    surface: s, part: parts.contains("all") || !parts.contains("graph") ? .all : .graph, alerts: .none)
                guard let chart = lay.first("chart")?.box, let band = lay.first("chart.pump.band") else { continue }
                let name = "\(s.rawValue) \(Int(size.width))x\(Int(size.height))"
                let drawn = band.box != nil
                got[name] = drawn
                #expect(drawn == PumpArea.fits(chart.height, d: 1, t: 1), "\(name): band \(drawn) against the rule")
                if drawn, let plot = lay.first("chart.plot")?.box {
                    #expect(plot.height >= PumpArea.minPlotDp - 0.01, "\(name): plot \(plot.height)")
                }
            }
        }
        let want = (Self.root["surfaces"] as? [String: Any])?[platform] as? [String: Bool] ?? [:]
        #expect(
            want == got,
            "floor.json surfaces.\(platform) should be: \(got.sorted { $0.key < $1.key }.map { "\"\($0.key)\": \($0.value)" }.joined(separator: ", "))"
        )
    }
}
