// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

// "One graph everywhere", tested (Android's twin: CardLayoutTest.kt): every registered Mac card surface
// (contracts/graph/surfaces/surfaces.json) is rendered through its style decision (`CardSurface.style`) at each of its
// sizes with every scene and settings variant of layout/scenes.json. The card reports what it laid out (`CardLayout`)
// layout/rules.json says what each element may depend on (never the surface), and the shared rules' answers must match
// layout/expect.json, which Android generates from its own surfaces. Disagreements are never fixed by editing
// expect.json: they are a renderer bug on one side.

private let now = GraphFixtures.now

/// One surface × size × scene × settings render.
private struct Render: CustomStringConvertible {
    var surface: CardSurface
    var size: String
    var scene: String
    var settings: String
    var unit: GlucoseUnit = .mgdl
    var layouts: [CardLayout]
    var faces: [GlucoseLook]
    var description: String { "\(surface.rawValue) \(size) (\(scene)/\(settings))" }
}

private struct Scene {
    var id: String
    var readings: [GraphReading]
    var marks: [GraphMark]
    var sensor: SensorInfo?
    /// scenes.json `pause`: LibreView's maintenance, `until` relative to now ({} = no end known).
    var pause: CardPause?
    /// scenes.json `pump`: a pump card's input (as pump/slots.json).
    var pump: PumpCard?
}

/// The alert decision the layout scenes are drawn with: the alert engine's default rules (contracts/alerts/SPEC.md §3:
/// very low at or below 55, low below 70, high 180, very high 250, extremely high 300; carbs quiet lows 15 min, rapid insulin quiets
/// every high 60 min), as Android does for these fixtures.
enum DefaultAlertRules {
    private static let levels: [(kind: String, side: AlertStatus.Side, low: Bool, mgdl: Double)] = [
        ("very_low", .low, true, 55), ("extremely_high", .high, false, 300), ("very_high", .high, false, 250),
        ("low", .low, true, 70), ("high", .high, false, 180),
    ]

    static func muteEnd(_ m: GraphMark) -> TimeInterval? {
        switch m.k {
        case "rapid": m.t + 60 * 60
        case "carbs": m.t + 15 * 60
        default: nil
        }
    }

    static func alerts(_ readings: [GraphReading], _ marks: [GraphMark], now: TimeInterval) -> CardAlerts {
        var ends: [String: TimeInterval] = [:]
        for m in marks { if let e = muteEnd(m) { ends[m.id] = e } }
        let status = status(readings.max { $0.t < $1.t }, marks, now: now)
        return CardAlerts(status: status, last: last(marks, status, now: now), muteEnds: ends)
    }

    private static func status(_ r: GraphReading?, _ marks: [GraphMark], now: TimeInterval) -> AlertStatus {
        guard let r, now - r.t <= 15 * 60,
            let level = levels.first(where: {
                $0.kind == "low" ? r.v < $0.mgdl : $0.low ? r.v <= $0.mgdl : r.v >= $0.mgdl
            })
        else { return .none }
        let by = level.side == .low ? "carbs" : "rapid"
        let cover = marks.filter { $0.k == by && $0.t <= now }
            .compactMap { m in muteEnd(m).map { (m, $0) } }
            .filter { $0.1 > now }
            .max { $0.0.t < $1.0.t }
        if let cover { return .taken(level.side, treatment: cover.0, until: cover.1) }
        return .needed(level.side)
    }

    private static func keep(_ m: GraphMark) -> TimeInterval? {
        switch m.k {
        case "rapid": 4 * 3600
        case "carbs": min(max(m.a * 180, 30 * 60), 3 * 3600)
        default: nil
        }
    }

    private static func last(_ marks: [GraphMark], _ status: AlertStatus, now: TimeInterval) -> LastTreatment.Info? {
        let live = marks.filter { $0.t <= now }
        let tr: GraphMark
        if let r = live.filter({ $0.k == "rapid" && (muteEnd($0) ?? 0) > now }).max(by: { $0.t < $1.t }) {
            tr = r
        } else if case let .taken(_, t, _) = status {
            tr = t
        } else {
            func key(_ m: GraphMark) -> (Int, Int) { (Int((m.t / 60).rounded(.down)), m.k == "rapid" ? 1 : 0) }
            guard let t = live.filter({ m in keep(m).map { now - m.t < $0 } == true }).max(by: { key($0) < key($1) })
            else { return nil }
            tr = t
        }
        let until = muteEnd(tr)
        var carbs: LastTreatment.Companion?
        if tr.k == "rapid", (until ?? 0) > now,
            let c = live.filter({ m in m.k == "carbs" && keep(m).map { now - m.t < $0 } == true })
                .max(by: { $0.t < $1.t })
        {
            carbs = LastTreatment.Companion(tr: c, until: muteEnd(c))
        }
        return LastTreatment.Info(tr: tr, until: until, carbs: carbs)
    }
}

/// Serialized (the matrix is heavy); each pass draws its variant's clock (`Clock.$hour24Source`, a task-local).
@Suite(.serialized) struct LayoutTests {
    private static func num(_ a: Any?) -> Double { (a as? NSNumber)?.doubleValue ?? 0 }

    /// The scenes' readings: the same integer maths as CardLayoutTest.
    private static func scene(_ o: [String: Any]) -> Scene {
        var rs: [GraphReading] = []
        let days = Int(num(o["days"]))
        if days > 0 {
            let lo = Int64(num(o["lo"])), hi = Int64(num(o["hi"])), period = Int64(num(o["period"])), half = period / 2
            let first = Int64(now) - Int64(days) * 86400, last = Int64(now) - Int64(num(o["age"]))
            var t = first
            while t < last {
                let k = ((t - first) % period + period) % period
                let tri = k <= half ? k : period - k
                rs.append(GraphReading(t: TimeInterval(t), v: Double(lo + (hi - lo) * tri / half)))
                t += 300
            }
            rs.append(
                GraphReading(t: TimeInterval(last), v: num(o["last"]), rate: (o["rate"] as? NSNumber)?.doubleValue))
        }
        let marks = (o["treatments"] as? [[String: Any]] ?? []).map {
            GraphMark(
                t: now + num($0["t"]), k: $0["k"] as? String ?? "", a: num($0["a"]), n: $0["n"] as? String ?? "",
                id: $0["id"] as? String ?? "")
        }
        let sensor = (o["sensor"] as? [String: Any]).map {
            SensorInfo(start: now + num($0["start"]), end: now + num($0["end"]), warmupEnd: now + num($0["warmupEnd"]))
        }
        let pause = (o["pause"] as? [String: Any]).map { p in
            CardPause(until: (p["until"] as? NSNumber).map { now + $0.doubleValue })
        }
        let pump = (o["pump"] as? [String: Any]).map { PumpFixture.card(JSON($0), now: Int64(now)) }
        return Scene(
            id: o["id"] as? String ?? "?", readings: rs, marks: marks, sensor: sensor, pause: pause, pump: pump)
    }

    private static func config(_ o: [String: Any]) -> GraphConfig {
        var c = GraphConfig()
        if let v = o["sensorTime"] as? Bool { c.sensorTime = v }
        if let v = o["side"] as? Bool { c.side = v }
        if let v = o["slots"] as? String, let s = GraphConfig.parseSlots(v) { c.slots = s }
        if let v = o["metrics"] as? String { c.metricsShown = Int(v)! }
        c.metricsSmaller = o["metricsFit"] as? String == "smaller"
        c.mainLeft = o["metricsSide"] as? String == "left"
        c.temporaryBefore = o["temporary"] as? String == "before"
        if let v = o["lines"] as? [NSNumber] { c.lines = v.map(\.intValue) }
        if let v = o["gridHours"] as? NSNumber { c.gridHours = v.intValue }
        if let v = o["high"] as? NSNumber { c.bands.high = v.intValue }
        if let v = o["arrows"] as? String { c.arrows = ArrowStyle(stored: v) }
        if o["marks"] != nil { c.marks = LabelFixtureTests.marksOf(o["marks"]) }
        return c
    }

    @Test func surfacesMatchTheRegistry() {
        let ids = Set(GraphFixtures.surfaces().compactMap { $0["id"] as? String }).sorted()
        #expect(CardSurface.allCases.filter { $0 != .test }.map(\.rawValue).sorted() == ids)
    }

    @Test func everySurfaceLaysOutLikeEveryOtherAndLikeAndroid() throws {
        let expect = try #require(GraphFixtures.object("layout/expect.json")["answers"] as? [String: String])
        try checkAllSurfaces(words: .en, android: expect)
    }

    /// The same matrix with the card's Spanish words (#77: longer pills, "45 min", "8 d", "Calentando · 40 min"): every
    /// surface still lays out like every other with the same facts, the columns keep their margins, the sensor badge
    /// moves nothing and the warm-up stays labelled. Android's answers (expect.json) are English, so they aren't
    /// compared here.
    @Test func spanishWordsLayOutTheSameOnEverySurface() throws {
        try checkAllSurfaces(words: .es, android: nil)
    }

    /// A card in little height (rules.json `lowCard`; the iPhone's rectangular Lock Screen widget is the lowest): its line is
    /// there whatever was logged, instead of an empty strip, and words in the value's place never stand beside a metric's number.
    @Test func aLowCardKeepsItsLine() throws {
        let rule = try #require(GraphFixtures.object("layout/rules.json")["lowCard"] as? [String: Any])
        #expect(CGFloat(Self.num(rule["beside"])) == GlucoseCard.besideChart)
        #expect(CGFloat(Self.num(rule["minPlot"])) == GlucoseGraph.minPlot)
        let scenes = (GraphFixtures.object("layout/scenes.json")["scenes"] as? [[String: Any]] ?? []).map(Self.scene)
        for c in try #require(rule["cases"] as? [[String: Any]]) {
            let size = CGSize(width: Self.num(c["w"]), height: Self.num(c["h"])), beside = c["beside"] as? Bool == true
            let narrow = beside && size.width * 0.32 < GlucoseCard.besideChart
            var values = 0, words = 0
            for sc in scenes {
                let lay = GlucoseCard.draw(
                    cardContext(size), size: size, readings: sc.readings, marks: sc.marks, now: now,
                    CardSurface.widgetCombined.style(
                        GraphConfig(), sensor: sc.sensor, pause: sc.pause, pump: sc.pump, words: .en),
                    GraphPalette.of(dark: false), surface: .widgetCombined, part: .all,
                    alerts: DefaultAlertRules.alerts(sc.readings, sc.marks, now: now))
                let at = Comment(rawValue: "\(c["name"] ?? "") · \(sc.id)")
                if let chart = lay.first("chart")?.box {
                    #expect((lay.first("chart.plot")?.box?.height ?? 0) >= GlucoseGraph.minPlot, at)
                    #expect(beside ? chart.minX >= GlucoseCard.besideChart : chart.minX == 0, at)
                    if beside { #expect(lay.all("slot").isEmpty, at) }
                }
                if lay.first("value.number") != nil {
                    values += 1
                    #expect(lay.first("chart") != nil, at)
                } else if narrow {
                    words += 1
                    #expect(lay.first("chart") == nil && lay.all("slot").isEmpty, at)
                }
            }
            let seen = Comment(rawValue: "\(c["name"] ?? ""): \(values) with a value, \(words) with words")
            #expect(values > 10 && (words > 2 || !narrow), seen)
        }
    }

    /// The widgets look like the PoC's (#181, contracts/graph/widgets/poc.json, the PoC's own widget cards): each case
    /// drawn with the Mac widget's style at the same card size, scene and settings shows the same value, time, trend,
    /// slots (their numbers without "%"), chart window and % column. The boxes are Android's to match (SF Pro is
    /// narrower than Google Sans Flex); `differences` name what deliberately differs from the PoC.
    @Test func widgetsLookLikeThePoc() throws {
        let file = GraphFixtures.object("widgets/poc.json")
        let cases = try #require(file["cases"] as? [[String: Any]])
        // field → the scenes where the PoC's answer no longer holds, on purpose (with `numbers`: only its numbers)
        let differences: [(String, Set<String>, Bool)] = (file["differences"] as? [[String: Any]] ?? []).flatMap { o in
            ((o["fields"] as? [String]) ?? []).map {
                ($0, Set((o["scenes"] as? [String]) ?? []), (o["numbers"] as? Bool) ?? false)
            }
        }
        func masked(_ s: String) -> String {
            s.replacingOccurrences(of: "[0-9]+", with: "#", options: .regularExpression)
        }
        let variants = (file["settings"] as? [String: [String: Any]] ?? [:]).mapValues(Self.config)
        let scenesRoot = GraphFixtures.object("layout/scenes.json")
        let scenes = Dictionary(
            uniqueKeysWithValues: (scenesRoot["scenes"] as? [[String: Any]] ?? []).map(Self.scene).map { ($0.id, $0) })
        let surfaces: [String: CardSurface] = [
            "widget-value": .widgetValue, "widget-graph": .widgetGraph, "widget-combined": .widgetCombined,
        ]
        try #require(!cases.isEmpty)
        var problems: [String] = []
        for c in cases {
            let surface = try #require(surfaces[c["surface"] as? String ?? ""])
            let card = try #require(c["card"] as? [NSNumber])
            let size = CGSize(width: card[0].doubleValue, height: card[1].doubleValue)
            let sc = try #require(scenes[c["scene"] as? String ?? ""])
            let cfg = try #require(variants[c["settings"] as? String ?? ""])
            let want = try #require(c["expect"] as? [String: Any])
            let data = CardData(
                readings: sc.readings, marks: sc.marks, sensor: sc.sensor,
                alerts: DefaultAlertRules.alerts(sc.readings, sc.marks, now: now), now: now)
            let lay = GlucoseCard.draw(
                cardContext(size), size: size, readings: data.readings, marks: data.marks, now: now,
                surface.style(cfg, sensor: sc.sensor, pause: sc.pause, pump: sc.pump, words: .en),
                GraphPalette.of(dark: false),
                surface: surface,
                part: .all, alerts: data.alerts)
            let got: [String: Any] = [
                "value": lay.first("value.number")?.info ?? NSNull(),
                "time": lay.all("value.time").contains { !$0.info.contains("(no room)") },
                "trend": lay.first("value.trend")?.info ?? NSNull(),
                "slots": lay.all("slot").map(\.info),
                "chart": lay.first("chart")?.info ?? NSNull(),
                "pct": lay.all("chart.pct.label").map(\.info),
                "rings": lay.all("slot.text").map(\.info),
            ]
            for field in got.keys.sorted() {
                let differs = differences.filter { $0.0 == field && $0.1.contains(sc.id) }
                if differs.contains(where: { !$0.2 }) { continue }
                var a = Self.canonical(want[field]), b = Self.canonical(got[field])
                if !differs.isEmpty { (a, b) = (masked(a), masked(b)) }
                if a != b {
                    problems.append(
                        "\(c["surface"] ?? "") \(card) \(sc.id) \(c["settings"] ?? ""): \(field) PoC \(a), now \(b)")
                }
            }
        }
        #expect(
            problems.isEmpty,
            "\(problems.count) of \(cases.count) PoC widget cases differ:\n\(problems.prefix(40).joined(separator: "\n"))"
        )
    }

    /// A fixture or layout value as one comparable string: lists joined with " | ", booleans as true / false.
    private static func canonical(_ v: Any?) -> String {
        switch v {
        case nil, is NSNull: return "null"
        case let a as [Any]: return "[" + a.map { canonical($0) }.joined(separator: " | ") + "]"
        case let b as Bool: return b ? "true" : "false"
        case let n as NSNumber where CFGetTypeID(n) == CFBooleanGetTypeID(): return n.boolValue ? "true" : "false"
        default: return "\(v!)"
        }
    }

    /// Renders every registered surface × size × scene × settings variant in `words` and checks the rules; `android` =
    /// expect.json's answers for the shared rules (nil = not compared).
    private func checkAllSurfaces(words: CardWords, android expect: [String: String]?) throws {
        let scenesRoot = GraphFixtures.object("layout/scenes.json")
        let rulesRoot = GraphFixtures.object("layout/rules.json")
        let rules = try #require(rulesRoot["rules"] as? [[String: Any]])
        let entries = GraphFixtures.surfaces()
        var failures = 0
        func fail(_ s: String) {
            failures += 1
            if failures <= 40 { Issue.record(Comment(rawValue: s)) }
        }

        let scenes = (scenesRoot["scenes"] as? [[String: Any]] ?? []).map(Self.scene)
        var hour24Of: [String: Bool] = [:]
        var unitOf: [String: GlucoseUnit] = [:]
        let settings: [(String, GraphConfig)] = (scenesRoot["settings"] as? [[String: Any]] ?? []).map { o in
            hour24Of[o["id"] as? String ?? "?"] = o["hour24"] as? Bool ?? true
            unitOf[o["id"] as? String ?? "?"] = (o["unit"] as? String).flatMap(GlucoseUnit.init(rawValue:)) ?? .mgdl
            return (o["id"] as? String ?? "?", Self.config(o))
        }
        // an empty or moved scenes file must fail, not pass with nothing rendered
        try #require(!scenes.isEmpty && !settings.isEmpty && !entries.isEmpty)
        func sizes(_ s: CardSurface) -> [CGSize] {
            let all = entries.filter { $0["id"] as? String == s.rawValue }
                .flatMap { $0["sizes"] as? [[NSNumber]] ?? [] }
                .map { CGSize(width: $0[0].doubleValue, height: $0[1].doubleValue) }
            // a size both apps have is drawn once
            return all.isEmpty
                ? [.zero] : all.enumerated().filter { !all[..<$0.offset].contains($0.element) }.map(\.element)
        }
        /// Is a drawn clock time 24-hour? nil = no hour in it (a date).
        func cycleOf(_ t: String) -> Bool? {
            if t.range(of: "(?i)\\b(am|pm|a\\.\\s?m\\.|p\\.\\s?m\\.)", options: .regularExpression) != nil {
                return false
            }
            return t.range(of: "\\d{1,2}:\\d{2}", options: .regularExpression) != nil ? true : nil
        }
        let pal = GraphPalette.of(dark: false)

        var renders: [Render] = []
        var clockShown = 0
        for (sid, cfg) in settings {
            let hour24 = hour24Of[sid] ?? true
            let unit = unitOf[sid] ?? .mgdl
            // this variant's clock for this task only: tests running beside it keep the Mac's
            Clock.$hour24Source.withValue({ hour24 }) {
                for sc in scenes {
                    let data = CardData(
                        readings: sc.readings, marks: sc.marks, sensor: sc.sensor,
                        alerts: DefaultAlertRules.alerts(sc.readings, sc.marks, now: now), now: now, pause: sc.pause)
                    for s in CardSurface.allCases where s != .test {
                        if s.glyph {
                            guard sid == "default" || sid == "mmol" || sid.hasPrefix("clock") else { continue }
                            renders.append(
                                Render(
                                    surface: s, size: "-", scene: sc.id, settings: sid, unit: unit, layouts: [],
                                    faces: sc.readings.isEmpty
                                        ? []
                                        : [GlucoseCard.face(data, unit: unit, surface: .menubarTitle, words: words)]))
                            continue
                        }
                        for size in sizes(s) {
                            var st = s.style(cfg, sensor: sc.sensor, pause: sc.pause, pump: sc.pump, words: words)
                            st.unit = unit
                            // a surface that puts its parts in boxes of its own (the card guide, Android's
                            // CardLayoutTest `guide` shape): each part in its box, else the whole card at the size
                            let parts: [(CardPart, CGSize)] =
                                switch s {
                                case .guide:
                                    [
                                        (.value, Guide.valueSize),
                                        (.slots, CGSize(width: Guide.slotsWidth(3), height: Guide.slotsHeight)),
                                        (.graph, Guide.graphSize),
                                    ]
                                // the registered sizes are the graph's; the other two are what the camera leaves on each
                                // side of the narrowest opened Island: (371 - 125) / 2 less its margin
                                case .island:
                                    [
                                        (.value, CGSize(width: 103, height: 44)),
                                        (.slots, CGSize(width: 103, height: 44)), (.graph, size),
                                    ]
                                // the registered sizes are the graph's: beside the value in the large complication, or alone
                                case .watchAlert: [(.graph, size)]
                                case .watchFace: [(.value, CGSize(width: 78, height: 69)), (.graph, size)]
                                // the smallest value, over the graph
                                case .watchNumber: [(.value, CGSize(width: size.width, height: 66)), (.graph, size)]
                                // the value of a small one, beside the graph
                                case .activitySmall: [(.value, CGSize(width: 69, height: 54)), (.graph, size)]
                                default: [(.all, size)]
                                }
                            let lays = parts.map { part, box in
                                GlucoseCard.draw(
                                    cardContext(box), size: box, readings: data.readings, marks: data.marks, now: now,
                                    st, pal, surface: s, part: part, alerts: data.alerts, fontScale: s.textScale)
                            }
                            let r = Render(
                                surface: s, size: "\(Int(size.width))x\(Int(size.height))", scene: sc.id, settings: sid,
                                unit: unit, layouts: lays, faces: [])
                            // one clock: every time drawn is in that variant's 24-hour setting
                            if let bad = lays.flatMap({ $0.all("time.text") }).first(where: {
                                cycleOf($0.info).map { $0 != hour24 } ?? false
                            }),
                                clockShown < 10
                            {
                                fail("clock: \(r) shows \"\(bad.info)\", want \(hour24 ? 24 : 12)-hour time")
                                clockShown += 1
                            }
                            renders.append(r)
                        }
                    }
                }
            }
        }
        for v in ["clock12", "clock24"]
        where !renders.contains(where: { $0.settings == v && $0.layouts.contains { !$0.all("time.text").isEmpty } }) {
            fail("clock: no render in \(v) shows a time")
        }
        // each card surface draws exactly the parts it is registered with, its value among them (or says why not)
        for s in CardSurface.allCases where s != .test && !s.glyph {
            let entry = entries.first { $0["id"] as? String == s.rawValue }
            let want = Set((entry?["parts"] as? [String]) ?? [])
            let drawn = Set(renders.filter { $0.surface == s }.flatMap { $0.layouts.map(\.part.rawValue) })
            if drawn != want { fail("\(s.rawValue): draws the parts \(drawn.sorted()), registered \(want.sorted())") }
            if entry?["no_value"] == nil, !want.contains(where: { ["all", "header", "value"].contains($0) }) {
                fail("\(s.rawValue): draws \(want) but not its value, or set \"no_value\" with the reason")
            }
        }

        checkRules(renders, rules, expect, fail)
        checkGaps(renders, rulesRoot, fail)
        checkBadge(renders, rulesRoot, fail)
        checkDistribution(renders, rulesRoot, fail)
        checkWarmup(renders, rulesRoot, language: words.language, fail)
        checkLastSlot(renders, rulesRoot, fail)
        #expect(failures == 0, "\(failures) layout failure(s) over \(renders.count) renders (\(words.language))")
    }

    // MARK: - Rules (layout/rules.json) and Android's answers (expect.json)

    private func strip(_ s: String) -> String {
        s.replacingOccurrences(of: "\\s*\\[[^]]*]", with: "", options: .regularExpression)
            .replacingOccurrences(of: "\\s*\\(no room\\)", with: "", options: .regularExpression)
            .trimmingCharacters(in: .whitespaces)
    }

    private func faceElements(_ f: GlucoseLook) -> [(String, String)] {
        switch f.state {
        case .value:
            return [
                ("value.number", (f.text ?? "") + (f.strike ? " struck" : "")),
                (
                    "value.trend",
                    f.trend == .arrow ? f.band.map { TrendAngle.layoutInfo(band: $0, .turning) } ?? "ring" : "ring"
                ),
            ]
        case .warmingUp: return [("value.warmup", f.warmup ?? "")]
        case .ended: return [("value.ended", "")]
        default: return [("value.none", f.state.layoutName)]
        }
    }

    private func ringsSignature(_ st: CardStyle) -> String {
        st.rings.map { "\($0.kind.rawValue):\(Int($0.window)):\($0.range.rawValue):\($0.marks ? 1 : 0)" }
            .joined(separator: ",") + "|\(st.byPump ? "by pump" : "own")|\(st.last ? "last" : "-")"
    }

    private func facts(_ r: Render) -> [String: String] {
        let st = r.layouts.first?.style
        let chart = r.layouts.lazy.compactMap { l in l.first("chart")?.box.map { (l, $0) } }.first
        let slots = r.layouts.first { $0.first("slots") != nil }
        // a low, narrow card whose chart gave way to words (rules.json `lowCard`) is a card without one
        let graph = r.layouts.contains { $0.first("chart.gone") != nil } ? nil : st?.graph
        func wh(_ w: CGFloat, _ h: CGFloat, _ d: CGFloat) -> String {
            "\(Int((w / d).rounded()))x\(Int((h / d).rounded()))"
        }
        func b(_ x: Bool?) -> String { x.map { "\($0)" } ?? "-" }
        // an alert's look on the watch has the value and its time beside this graph, as text (surfaces.json `no_value`)
        let face =
            r.surface == .watchAlert
            ? "beside"
            : st.map { "\($0.value || ($0.graph != nil && chart == nil && r.layouts.contains { $0.part == .all }))" }
                ?? "\(!r.faces.isEmpty)"
        return [
            "scene": r.scene, "settings": r.settings, "unit": r.unit.rawValue, "face": face,
            // a glyph surface draws the face's mark in the person's style; the matrix renders them in the default
            "arrows": (st?.arrows ?? .turning).rawValue,
            "value": st.map { "\($0.value)" } ?? "glyph",
            "graph": "\(graph != nil)",
            "labels": b(graph?.axisLabels), "side": b(graph?.side),
            // the hours that the watch's number page leaves out: no other surface has a graph without them under a value
            "hours": graph.map {
                "\(Int($0.window / 3600))" + (r.surface == .watchNumber && !$0.axisLabels ? " unlabelled" : "")
            } ?? "-",
            "sensorTime": b(st?.sensorTime), "badge": b(st?.badge),
            // what the pills sit on (a surface that paints the card itself) and whether its title says the range;
            // Android writes the ground as Integer.toHexString(argb)
            "ground": st?.ground.map { c in
                "ff" + PillContrast.rgba(c).prefix(3).map { String(format: "%02x", Int(($0 * 255).rounded())) }.joined()
            } ?? "-",
            "rangeSaid": b(st?.rangeSaid),
            "rings": st.map(ringsSignature) ?? "-",
            "chart": chart.map { wh($0.1.width, $0.1.height, $0.0.d) } ?? "-",
            "pctWide": chart.map { $0.1.width / $0.0.d >= GlucoseGraph.pctMinWidth ? "1" : "0" } ?? "-",
            "lane2": "\(r.layouts.contains { $0.first("chart.lane2") != nil })",
            "sensorShown":
                "\(r.layouts.contains { $0.all("chart.sensor").contains { !$0.info.contains("(no room)") } })",
            "part": slots?.part.rawValue ?? "-",
            "box": slots.flatMap { l in l.first("slots.box")?.box.map { wh($0.width, $0.height, l.d) } } ?? "-",
        ]
    }

    private func descriptor(_ r: Render, _ rule: [String: Any]) -> [String] {
        let names = Set(rule["elements"] as? [String] ?? [])
        let box = rule["box"] as? Bool ?? false
        let chart = r.layouts.lazy.compactMap { $0.first("chart")?.box }.first
        let els = r.layouts.flatMap { l in l.elements.filter { names.contains($0.name) }.map { (l, $0) } }
        if rule["mode"] as? String == "subset" {
            return els.sorted { ($0.1.box?.minX ?? 0) < ($1.1.box?.minX ?? 0) }.map { strip($0.1.info) }
        }
        var out = els.map { (l, e) -> String in
            var s = "\(e.name) \(strip(e.info))".trimmingCharacters(in: .whitespaces)
            if box, let b = e.box, let c = chart {
                s +=
                    " @\(CardLayout.dp(b.minX - c.minX, l.d)),\(CardLayout.dp(c.maxY - b.minY, l.d)),"
                    + "\(CardLayout.dp(b.width, l.d))x\(CardLayout.dp(b.height, l.d))"
            }
            return s
        }
        out += r.faces.flatMap(faceElements).filter { names.contains($0.0) }
            .map { "\($0.0) \($0.1)".trimmingCharacters(in: .whitespaces) }
        return Array(Set(out)).sorted()
    }

    private func isSubsequence(_ a: [String], _ b: [String]) -> Bool {
        var j = 0
        for x in a {
            while j < b.count && b[j] != x { j += 1 }
            if j == b.count { return false }
            j += 1
        }
        return true
    }

    private func checkRules(
        _ renders: [Render], _ rules: [[String: Any]], _ expect: [String: String]?, _ fail: (String) -> Void
    ) {
        for rule in rules {
            let name = rule["name"] as? String ?? "?", by = rule["by"] as? [String] ?? []
            let subset = rule["mode"] as? String == "subset"
            let shared = (rule["shared"] as? Bool ?? false) && expect != nil
            var groups: [String: [Render]] = [:]
            for r in renders where !r.layouts.isEmpty || !r.faces.isEmpty {
                let f = facts(r)
                groups[by.map { "\($0)=\(f[$0] ?? "?")" }.joined(separator: ";"), default: []].append(r)
            }
            for (key, rs) in groups.sorted(by: { $0.key < $1.key }) {
                let ds = rs.map { ($0, descriptor($0, rule)) }
                let golden = expect?["\(name)|\(key)"]
                // a look that only the Apple Watch has: Android has no twin to hold it to (`WatchCardTests` do)
                let watchOnly = rs.allSatisfy { $0.surface.onWatch }
                if subset {
                    let longest = ds.max { $0.1.count < $1.1.count }!.1
                    for (r, d) in ds where !isSubsequence(d, longest) {
                        fail("\(name) [\(key)]: \(r) shows \(d), not a cut of \(longest)")
                    }
                    guard shared else { continue }
                    if let g = golden.map({ $0.isEmpty ? [] : $0.components(separatedBy: " | ") }) {
                        if !isSubsequence(longest, g) && !isSubsequence(g, longest) {
                            fail("\(name) [\(key)]: the Mac shows \(longest), Android (expect.json) \(g)")
                        }
                    } else if !watchOnly {
                        fail("\(name) [\(key)]: not in expect.json (Android never renders it): \(longest)")
                    }
                } else {
                    let distinct = Dictionary(grouping: ds, by: { $0.1 })
                    if distinct.count > 1 {
                        fail(
                            "\(name) [\(key)] differs between Mac surfaces: "
                                + distinct.map { d, who in "\(d) ← \(who.map(\.0.description).prefix(4))" }
                                .joined(separator: "; "))
                    }
                    guard shared, let d = ds.first?.1 else { continue }
                    let mine = d.joined(separator: " | ")
                    if let g = golden {
                        if g != mine { fail("\(name) [\(key)]: the Mac shows \(mine), Android (expect.json) \(g)") }
                    } else if !watchOnly {
                        fail("\(name) [\(key)]: not in expect.json (Android never renders it): \(mine)")
                    }
                }
            }
        }
    }

    // MARK: - Gaps, the sensor badge, the distribution's outline

    /// A column is its widest drawn label plus one constant margin on each side.
    private func checkGaps(_ renders: [Render], _ root: JSON, _ fail: (String) -> Void) {
        for g in root["gaps"] as? [[String: Any]] ?? [] {
            let colName = g["column"] as? String ?? "?", labName = g["labels"] as? String ?? "?"
            let gap = Self.num(g["gap"]), alignRight = g["align"] as? String == "right"
            var seen = 0
            for r in renders {
                for l in r.layouts {
                    guard let col = l.first(colName)?.box else { continue }
                    let ls = l.all(labName).compactMap { e in e.box.map { (e.info, $0) } }
                    if ls.isEmpty {
                        fail("\(colName): \(r) draws no \(labName)")
                        continue
                    }
                    seen += 1
                    let widest = Double(
                        (alignRight ? ls.map(\.1.minX).min()! - col.minX : col.maxX - ls.map(\.1.maxX).max()!) / l.d)
                    let sides = ls.map { Double((alignRight ? col.maxX - $0.1.maxX : $0.1.minX - col.minX) / l.d) }
                    if abs(widest - gap) > 0.05 || sides.contains(where: { abs($0 - gap) > 0.05 }) {
                        fail(
                            "\(colName) gaps on \(r): widest label's free side \(widest), aligned sides \(sides); want \(gap)"
                        )
                    }
                }
            }
            if seen == 0 { fail("\(colName): no render shows it (gaps rule untested)") }
        }
    }

    /// The sensor badge never moves a label: with and without it, the same layout.
    private func checkBadge(_ renders: [Render], _ root: JSON, _ fail: (String) -> Void) {
        let badge = root.child("badge")
        guard let cmp = badge["compare"] as? [String], cmp.count == 2 else {
            return fail("rules.json has no \"badge\"")
        }
        let els = Set(badge["elements"] as? [String] ?? [])
        // an hour label the badge covers is left out but laid out as if drawn: compared as one
        let covered = badge["covered"] as? String ?? "?"
        // and so is a first-row treatment label (#216): compared as a drawn one
        let labelCovered = badge["labelCovered"] as? String ?? "?"
        let asDrawn = [covered: "time.text", labelCovered: "chart.label"]
        func desc(_ r: Render) -> [String] {
            r.layouts.flatMap { l in
                l.elements.filter { els.contains($0.name) || asDrawn[$0.name] != nil }.map { e in
                    "\(asDrawn[e.name] ?? e.name) \(e.info)"
                        + (e.box.map { b in
                            " @\(CardLayout.dp(b.minX, l.d)),\(CardLayout.dp(b.minY, l.d)),"
                                + "\(CardLayout.dp(b.maxX, l.d)),\(CardLayout.dp(b.maxY, l.d))"
                        } ?? "")
                }
            }.sorted()
        }
        var compared = 0
        for r in renders
        where r.settings == cmp[0]
            && r.layouts.contains(where: { $0.all("chart.sensor").contains { !$0.info.contains("(no room)") } })
        {
            guard
                let o = renders.first(where: {
                    $0.surface == r.surface && $0.size == r.size && $0.scene == r.scene && $0.settings == cmp[1]
                })
            else { continue }
            compared += 1
            let a = desc(r), b = desc(o)
            if a != b {
                fail(
                    "badge on \(r): the layout changes: with \(a.filter { !b.contains($0) }), without \(b.filter { !a.contains($0) })"
                )
            }
        }
        if compared == 0 { fail("badge: no render shows the sensor badge (rule untested)") }
        // no hour label is drawn under the badge (#71)
        var coveredSeen = 0, labelCoveredSeen = 0
        let cut = GlucoseGraph.badgeCut
        for r in renders {
            for l in r.layouts {
                guard let s = l.first("chart.sensor.drawn")?.box else { continue }
                let erased = s.insetBy(dx: -cut * l.d, dy: -cut * l.d)
                coveredSeen += l.all(covered).count
                for t in l.all("time.text") where t.box.map({ $0.minX < erased.maxX }) == true {
                    fail("badge on \(r): the hour label \"\(t.info)\" is drawn under the sensor badge")
                }
                labelCoveredSeen += l.all(labelCovered).count
                for t in l.all("chart.label") where t.info.hasSuffix("lane0") {
                    if let b = t.box, b.minX < erased.maxX, b.maxY > s.minY, b.minY < s.maxY {
                        fail("badge on \(r): the treatment label \"\(t.info)\" is drawn under the sensor badge")
                    }
                }
            }
        }
        if coveredSeen == 0 { fail("badge: no render has an hour label under the badge (rule untested)") }
        if labelCoveredSeen == 0 { fail("badge: no render has a treatment label under the badge (rule untested)") }
    }

    /// A warming-up sensor's time left is labelled and never at a value's size (rules.json "warmup", #27), in the
    /// words of the render's `language` (`words`, `es`).
    private func checkWarmup(_ renders: [Render], _ root: JSON, language: String, _ fail: (String) -> Void) {
        let warmup = root.child("warmup")
        guard let maxText = warmup.number("maxText"),
            let words = warmup[language == "en" ? "words" : language] as? [String]
        else {
            return fail("rules.json has no \"warmup\"")
        }
        var shown = 0
        for r in renders {
            for l in r.layouts {
                guard let e = l.first("value.warmup") else { continue }
                shown += 1
                let size = Double((e.box?.height ?? .infinity) / l.d)
                if size > maxText + 0.05 { fail("warmup on \(r): text \(size) pt, want ≤ \(maxText)") }
                let text = l.first("value.warmup.text")?.info ?? ""
                if !words.contains(where: { text.hasPrefix($0) }) {
                    fail("warmup on \(r): \"\(text)\" doesn't say \(words) first")
                }
            }
        }
        if shown == 0 { fail("warmup: no render shows a warming-up sensor (rule untested)") }
    }

    /// The last-treatment slot (rules.json "lastSlot", #206): the time since the treatment is the main number in the
    /// middle, the amount under it and smaller, both inside the ring's box, never a "%" (CardLayoutTest on Android).
    private func checkLastSlot(_ renders: [Render], _ root: JSON, _ fail: (String) -> Void) {
        let rule = root.child("lastSlot")
        guard let time = rule["time"] as? String, let amount = rule["amount"] as? String else {
            return fail("rules.json has no \"lastSlot\"")
        }
        var shown = 0
        for r in renders {
            for l in r.layouts {
                let slots = l.all("slot").filter { $0.info.hasPrefix("LAST ") }
                let times = l.all(time), amounts = l.all(amount)
                guard slots.count == times.count, slots.count == amounts.count else {
                    fail(
                        "lastSlot on \(r): \(slots.count) last-treatment slots, \(times.count) \(time), \(amounts.count) \(amount)"
                    )
                    continue
                }
                for (i, s) in slots.enumerated() {
                    shown += 1
                    guard let ring = s.box, let tb = times[i].box, let ab = amounts[i].box else {
                        fail("lastSlot on \(r): an element without its box"); continue
                    }
                    let t = times[i].info, a = amounts[i].info
                    if t.contains("%") || a.contains("%") { fail("lastSlot on \(r): a '%' in \"\(t)\" / \"\(a)\"") }
                    if t.trimmingCharacters(in: .whitespaces).isEmpty { fail("lastSlot on \(r): no time drawn") }
                    if tb.midY >= ab.midY {
                        fail("lastSlot on \(r): the time \"\(t)\" isn't above the amount \"\(a)\"")
                    }
                    if tb.height <= ab.height {
                        fail("lastSlot on \(r): the time \"\(t)\" (\(tb.height / l.d) pt) isn't larger than the amount")
                    }
                    for (what, b) in [(t, tb), (a, ab)] where !ring.insetBy(dx: -0.05, dy: -0.05).contains(b) {
                        fail("lastSlot on \(r): \"\(what)\" \(b) runs out of its ring \(ring)")
                    }
                }
            }
        }
        if shown == 0 { fail("lastSlot: no render shows the last-treatment slot (rule untested)") }
    }

    /// The distribution's erased outline: the dots plus one constant margin, everywhere.
    private func checkDistribution(_ renders: [Render], _ root: JSON, _ fail: (String) -> Void) {
        let dist = root.child("distribution")
        guard let cut = dist.number("cut") else { return fail("rules.json has no \"distribution\"") }
        if abs(Double(GlucoseGraph.profilePitch) - (dist.number("pitch") ?? 0)) > 1e-4
            || abs(Double(GlucoseGraph.profileR) - (dist.number("dot") ?? 0)) > 1e-4
            || abs(Double(GlucoseGraph.profileCut) - cut) > 1e-4
        {
            fail(
                "distribution: GlucoseGraph \(GlucoseGraph.profilePitch)/\(GlucoseGraph.profileR)/\(GlucoseGraph.profileCut)"
            )
        }
        var cuts = 0
        for r in renders {
            for l in r.layouts {
                guard let c = l.first("chart.distribution.cut")?.box, let d = l.first("chart.distribution.dots")?.box
                else { continue }
                cuts += 1
                let right = Double((c.maxX - d.maxX) / l.d), top = Double((d.minY - c.minY) / l.d)
                if abs(right - cut) > 0.05 || abs(top - cut) > 0.05 {
                    fail("distribution cut on \(r): margin right \(right) top \(top), want \(cut)")
                }
            }
        }
        if cuts == 0 { fail("distribution: no render erases its outline (rule untested)") }
    }
}
