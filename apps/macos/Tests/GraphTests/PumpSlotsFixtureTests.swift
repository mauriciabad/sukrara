// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// A card's pump input as the graph fixtures write it (contracts/graph/pump/slots.json `pump`; status.json,
/// scenes.json; Android's PumpFixture).
enum PumpFixture {
    static func card(_ c: JSON, now: Int64) -> PumpCard {
        let bolus =
            (c["bolus"] as? [NSNumber]).map {
                PumpCard.Bolus(delivered: $0[0].doubleValue, programmed: $0[1].doubleValue)
            }
            ?? (c["bolusPercent"] as? NSNumber).map {
                PumpCard.Bolus(delivered: 0, programmed: 0, percent: $0.doubleValue)
            }
        let ext = (c["extended"] as? [NSNumber]).map {
            PumpCard.Extended(
                end: now + $0[0].int64Value, length: $0[1].int64Value, units: $0.count > 2 ? $0[2].doubleValue : nil)
        }
        let states = (c["states"] as? [[String: Any]] ?? []).map(JSON.init).map { s in
            PumpCard.State(
                OverrideKind(rawValue: s.string("kind")!)!, since: s.number("since").map { now + Int64($0) },
                end: s.number("end").map { now + Int64($0) }, name: s.string("name"), target: s.number("target"),
                percent: s.number("percent"))
        }
        let parts = (c["parts"] as? [[String: Any]] ?? []).map(JSON.init).map { o in
            PumpCard.Part(
                kind: PartKind(rawValue: o.string("kind")!)!, look: o.string("look").flatMap(SiteLook.init(rawValue:)),
                days: o.number("days").map { Int($0) }, units: o.number("units"), pct: o.number("pct"),
                leftS: o.number("left").map { Int64($0) })
        }
        // `iob` / `rate` absent = 2.4u / 0.8 u/h; null = none sent
        return PumpCard(
            t: now - Int64(c.number("age") ?? 60), iob: c["iob"] == nil ? 2.4 : c.number("iob"),
            sendsIob: c.bool("sendsIob") ?? true, rate: c["rate"] == nil ? 0.8 : c.number("rate"),
            flow: c.string("flow").flatMap(PumpFlow.init(rawValue:)) ?? .flowing, usual: 0.6, bolus: bolus,
            extended: ext, states: states, alarm: c.string("alarm").flatMap(AlarmKind.init(rawValue:)),
            chart: c["chart"] == nil ? nil : chart(c.child("chart"), now: now),
            automation: c.string("automation").map { Automation(rawValue: $0)! },
            automationT: c.number("automationAge").map { now - Int64($0) }, parts: parts,
            iobT: c.number("iobAge").map { now - Int64($0) })
    }

    /// scenes.json's `chart`: the stored active insulin every `every` s from `from` (s from now) to now, a triangle wave
    /// `lo`..`hi` over `period`; the floor line's segments and the mode bands' spans (`kind`, `start`, `end` s from now).
    static func chart(_ c: JSON, now: Int64) -> PumpChart {
        let iob = c.child("iob")
        let from = now + Int64(iob.number("from")!)
        let every = Int64(iob.number("every")!)
        let lo = iob.number("lo")!, hi = iob.number("hi")!
        let period = Int64(iob.number("period")!)
        let points = stride(from: from, through: now, by: Int(every)).map { t -> IobPoint in
            let m = (t - from) % period
            let k = Double(m < 0 ? m + period : m) / Double(period)
            return IobPoint(t: t, units: lo + (hi - lo) * (k <= 0.5 ? 2 * k : 2 - 2 * k))
        }
        func spans(_ key: String) -> [JSON] { (c[key] as? [[String: Any]] ?? []).map(JSON.init) }
        return PumpChart(
            iob: points,
            floor: spans("floor").map {
                FloorSegment(
                    kind: FloorKind(rawValue: $0.string("kind")!)!, start: now + Int64($0.number("start")!),
                    end: now + Int64($0.number("end")!), icon: $0.bool("icon") ?? true)
            },
            states: spans("states").map {
                StateSpan(
                    kind: FloorKind(rawValue: $0.string("kind")!)!, start: now + Int64($0.number("start")!),
                    end: now + Int64($0.number("end")!))
            })
    }
}

/// What a card shows beside the glucose against contracts/graph/pump/slots.json (Android's PumpSlotsFixtureTest runs the
/// same file), through the renderer's own decision (`GlucoseCard.arranged`) and order on the card (`Slots.centers`): which
/// metrics and temporary ones, left to right, each status a ring or a square with its words, what is dimmed, and the shape's
/// outside ring only where no slot shows the bolus.
struct PumpSlotsFixtureTests {
    static let root = GraphFixtures.object("pump/slots.json")
    static let now = Int64((root["now"] as? NSNumber)?.int64Value ?? 0)
    static var cases: [JSON] { (root["cases"] as? [[String: Any]] ?? []).map(JSON.init) }

    private func mark(_ t: JSON) -> GraphMark {
        GraphMark(t: TimeInterval(Self.now) - t.number("age")!, k: t.string("k")!, a: t.number("a")!)
    }

    private func last(_ o: JSON?) -> LastTreatment.Info? {
        guard let o else { return nil }
        let carbs =
            o["carbs"] == nil
            ? nil
            : LastTreatment.Companion(
                tr: mark(o.child("carbs")), until: o.child("carbs").number("until").map { TimeInterval(Self.now) + $0 })
        return LastTreatment.Info(
            tr: mark(o), until: o.number("until").map { TimeInterval(Self.now) + $0 }, carbs: carbs)
    }

    static let day: TimeInterval = 86_400
    static let named: [String: RingSpec] = [
        "iob": .insulin, "7d": RingSpec(window: 7 * day, faded: false), "30d": RingSpec(window: 30 * day),
        "1d": RingSpec(window: day), "gmi": RingSpec(window: 14 * day, kind: .gmi),
    ]

    private func metrics(_ covered: Bool) -> GlucoseMetrics {
        GlucoseMetrics(
            tir: TimeInRange(
                veryLow: 0, low: 0, tight: 0.5, target: 0.3, high: 0.2, veryHigh: 0, coverage: covered ? 1 : 0.1),
            mean: 140, sd: 40, readings: 100)
    }

    /// The card's answer for `c` where `n` fit, left to right.
    private func got(_ c: JSON, pump: PumpCard?, last: LastTreatment.Info?, n: Int, pill: Bool?, _ w: CardWords)
        -> [String]
    {
        let noData = (c["noData"] as? [String] ?? []).map { Self.named[$0]!.window }
        var config = GraphConfig()
        config.slots = (c["metrics"] as? [String])?.map { Self.named[$0]! }
        config.mainLeft = c.string("side") == "left"
        config.temporaryBefore = c.string("temporary") == "before"
        config.pump.scale = PumpScale(auto: false, tipTimes: 0, tipExtra: 1.2)
        if let on = c["status"] as? [String] { config.pump.statuses = PumpLook.statuses(on.joined(separator: ",")) }
        var st = config.cardStyle(graph: nil)
        st.pumpModeNames = Dictionary(
            uniqueKeysWithValues: (c["names"] as? [String: String] ?? [:]).map {
                (OverrideKind(rawValue: $0.key)!, $0.value)
            })
        st.maxSlots = Int(c.number("count") ?? 3)
        st.words = w
        st.unit = c.string("unit") == "mmol" ? .mmol : .mgdl
        st.pump = pump
        let now = TimeInterval(Self.now)
        let items = GlucoseCard.arranged(
            st, now: now, last: last, n: min(n, st.maxSlots),
            pill: pill ?? (StatusBadge.pump(pump, now: now, words: w) != nil), GraphPalette.of(dark: false)
        ) { spec, _ in metrics(!noData.contains(spec.window)) }.items
        let cx = Slots.centers(items, right: 1000, size: 60, gap: 8, mainLeft: st.mainLeft)
        return items.indices.sorted { cx[$0] < cx[$1] }.map { i in
            switch items[i] {
            case .pump(let face, _, _): face.ring != nil ? "shape ring" : "shape"
            case .state(let slot, _): slot.describe
            case .last(let info): "treatment \(info.tr.k)"
            case .metric(let spec, _, let emphasis):
                Self.named.first { $0.value.window == spec.window }!.key + (emphasis < 1 ? " dimmed" : "")
            }
        }
    }

    @Test func everyCaseIsHere() {
        #expect(Self.cases.count >= 50)
        #expect(Self.grid.count == 96)
    }

    @Test(arguments: cases)
    func slots(_ c: JSON) {
        let w: CardWords = c.string("lang") == "es" ? .es : .en
        let pump = c["pump"] is [String: Any] ? PumpFixture.card(c.child("pump"), now: Self.now) : nil
        let last = last(c["last"] == nil ? nil : c.child("last"))
        for (n, want) in c["expect"] as? [String: [String]] ?? [:] {
            #expect(got(c, pump: pump, last: last, n: Int(n)!, pill: c.bool("pill"), w) == want, "[\(n)]")
        }
    }

    /// Every mix of where active insulin is, the statuses, a treatment, the sides and the places.
    static var grid: [JSON] { (root["grid"] as? [[String: Any]] ?? []).map(JSON.init) }

    @Test func everyMix() {
        let states = Self.root["gridStates"] as? [[String: Any]] ?? []
        let carbs = last(JSON(["k": "carbs", "a": 20, "age": 900, "until": 1800]))
        for c in Self.grid {
            let pump = PumpFixture.card(
                JSON(["states": Array(states.prefix(Int(c.number("states")!)))]), now: Self.now)
            for (n, want) in c["expect"] as? [String: [String]] ?? [:] {
                let got = got(
                    c, pump: pump, last: c.bool("carbs") == true ? carbs : nil, n: Int(n)!, pill: false, .en
                ).map { $0.contains(" square ") ? String($0.prefix { $0 != " " }) : $0 }
                #expect(got == want, "\(c["metrics"] ?? "") \(c["states"] ?? "") [\(n)]")
            }
        }
    }

    /// status.json's pump cases: the card's one pill, the alert's or the pump's action pill (`StatusBadge.card`; the
    /// alert status itself is the engine's, AppTests `StatusFixtureTests`).
    static var pumpStatusCases: [JSON] { GraphFixtures.cases("status.json").filter { $0["pump"] != nil } }

    @Test func pumpStatusCasesAreHere() { #expect(Self.pumpStatusCases.count >= 10) }

    @Test(arguments: pumpStatusCases)
    func pill(_ c: JSON) {
        let now = GraphFixtures.now
        let e = c.expect
        let parts = (e.string("status") ?? "none").split(separator: ":").map(String.init)
        let side: AlertStatus.Side = parts.count > 1 && parts[1].contains("low") ? .low : .high
        let until = e.number("until").map { now + $0 } ?? AlertStatus.never
        let status: AlertStatus =
            switch parts[0] {
            case "needed": .needed(side)
            case "paused": .paused(side, until: until)
            case "taken":
                .taken(
                    side,
                    treatment: (c["treatments"] as? [[String: Any]] ?? []).map(JSON.init).first {
                        $0.string("id") == parts[2]
                    }.map {
                        GraphMark(t: now + $0.number("t")!, k: $0.string("k")!, a: $0.number("a")!, id: parts[2])
                    }!,
                    until: until)
            case "muted": .muted(until: until)
            default: .none
            }
        let p = PumpFixture.card(c.child("pump"), now: Int64(now))
        let want: StatusBadge.Look? = (e["pill"] as? [String: Any]).map(JSON.init).map {
            StatusBadge.Look(
                kind: $0.string("kind")!, text: $0.string("text")!, short: $0.string("short")!, tonal: $0.bool("tonal")!
            )
        }
        #expect(StatusBadge.card(status, pump: p, now: now, words: .en) == want)
        // what the panel's button goes by: the alert's status only while its own pill is the drawn one
        let alerts = want.map { !$0.kind.hasPrefix("pump-") } ?? false
        let picture = Self.panel(status, sgv: c.child("reading").number("sgv") ?? 120, pump: p, now: now)
        #expect((picture.pill != nil) == (want != nil), "a pill drawn has its place")
        #expect(picture.pillStatus == (alerts ? status : .none))
    }

    static func panel(
        _ status: AlertStatus, sgv: Double, pump: PumpCard? = nil, sensor: SensorInfo? = nil, now: TimeInterval
    ) -> GlucoseCard.Picture {
        let readings = stride(from: 3600.0, through: 60, by: -300).map { GraphReading(t: now - $0, v: sgv, rate: 0) }
        return GlucoseCard.picture(
            surface: .menubarCard, size: CGSize(width: 340, height: 196), config: GraphConfig(),
            data: CardData(
                readings: readings, sensor: sensor, alerts: CardAlerts(status: status), now: now, pump: pump),
            unit: .mgdl, dark: false, scale: 1, words: .en)
    }

    /// The panel's button sits on *Eat carbs* / *Take insulin* without a pump too, and never does the alert's action over
    /// the ended sensor's pill.
    @Test func thePanelsPillHasItsPlaceAndItsAlert() {
        let now = GraphFixtures.now
        for side in [AlertStatus.Side.low, .high] {
            let p = Self.panel(.needed(side), sgv: side == .low ? 60 : 240, now: now)
            #expect(p.pill != nil && p.pillStatus == .needed(side))
        }
        let ended = SensorInfo(start: now - 15 * 86_400, end: now - 600, warmupEnd: now - 15 * 86_400 + 3600)
        let unsaid = PumpCard(t: Int64(now) - 60, iob: 1.2, rate: 0.8)
        let replace = Self.panel(.needed(.high), sgv: 240, pump: unsaid, sensor: ended, now: now)
        #expect(replace.pill != nil && replace.pillStatus == .none)
        let calm = Self.panel(.none, sgv: 120, now: now)
        #expect(calm.pill == nil && calm.pillStatus == .none)
    }

    /// Where the slots fit (docs/50 "Slots and their priority"): the 332×138 widget shows three (the shape, slot 2,
    /// slot 3), the menu bar card two; a pill under the value takes slot 3's room.
    @Test func slotCounts() {
        let now = GraphFixtures.now
        let readings = stride(from: now - 8 * 86_400, through: now - 60, by: 300).map {
            GraphReading(t: $0, v: 120 + 25 * sin($0 / 9000), rate: 0.2)
        }
        func count(_ p: PumpCard, _ s: CardSurface, _ size: CGSize) -> String? {
            let st = s.style(GraphConfig(), sensor: nil, pump: p, words: .en)
            let ctx = CGContext(
                data: nil, width: Int(size.width), height: Int(size.height), bitsPerComponent: 8, bytesPerRow: 0,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
            let lay = GlucoseCard.draw(
                ctx, size: size, readings: readings, marks: [], now: now, st, GraphPalette.of(dark: false),
                surface: s, part: .all)
            return lay.first("slots")?.info
        }
        let t = Int64(now)
        let two = PumpCard(
            t: t - 60, iob: 2.4, rate: 0.8, usual: 0.6,
            states: [
                PumpCard.State(.less, since: t - 5400, end: t + 4500, name: "Activity", target: 150),
                PumpCard.State(.limited, since: t - 2100),
            ])
        #expect(count(two, .widgetCombined, CGSize(width: 332, height: 138)) == "3")
        #expect(count(two, .menubarCard, CGSize(width: 340, height: 196)) == "2")
        var stopped = two
        stopped.flow = .stopped
        stopped.states = [PumpCard.State(.stopped, since: t - 900)] + two.states
        #expect(count(stopped, .widgetCombined, CGSize(width: 332, height: 138)) == "2")
    }

    /// Pictures for a person to look at (not a test of pixels): with `PUMP_SHAPE_OUT=<dir>` set, each state on the menu
    /// bar card (two slots) and the 332×138 widget (three), light and dark (`slots-<theme>`).
    @Test(.enabled(if: PumpShapeRenders.out != nil)) func pictures() {
        let now = GraphFixtures.now, t = Int64(now)
        let readings = stride(from: now - 8 * 86_400, through: now - 60, by: 300).map {
            GraphReading(t: $0, v: 120 + 25 * sin($0 / 9000), rate: 0.2)
        }
        func st(
            _ k: OverrideKind, _ since: Int64? = nil, _ end: Int64? = nil, _ name: String? = nil,
            target: Double? = nil, percent: Double? = nil
        ) -> PumpCard.State {
            PumpCard.State(
                k, since: since.map { t + $0 * 60 }, end: end.map { t + $0 * 60 }, name: name, target: target,
                percent: percent)
        }
        func pump(
            _ s: [PumpCard.State], iob: Double = 2.4, flow: PumpFlow = .flowing, bolus: PumpCard.Bolus? = nil,
            ext: PumpCard.Extended? = nil, alarm: AlarmKind? = nil
        ) -> PumpCard {
            PumpCard(
                t: t - 60, iob: iob, rate: flow == .flowing ? 0.57 : 0, flow: flow, usual: 0.57, bolus: bolus,
                extended: ext, states: s, alarm: alarm)
        }
        let carbs = GraphMark(t: now - 900, k: "carbs", a: 20, id: "c")
        let shots: [(String, PumpCard, Bool)] = [
            ("Activity", pump([st(.less, -90, 75, "Activity", target: 150)]), false),
            ("Paused 40m left", pump([st(.paused, -20, 40)], iob: 0.9, flow: .paused), false),
            ("Paused, no end", pump([st(.paused, -15)], iob: 0.9, flow: .paused), false),
            ("Stopped (occlusion)", pump([st(.stopped, -15)], iob: 1.8, flow: .stopped, alarm: .occlusion), false),
            ("Pause over", pump([st(.pauseOver, -10)], iob: 1.1, flow: .pauseOver), false),
            ("Bolus", pump([st(.bolus)], iob: 3.4, bolus: .init(delivered: 3, programmed: 6.5)), false),
            (
                "Extended + exercise",
                pump(
                    [st(.extended, nil, 112), st(.less, -40, 50, "Exercise", target: 140)],
                    ext: .init(end: t + 112 * 60, length: 7200, units: 3)), false
            ),
            (
                "Dual wave",
                pump(
                    [st(.bolus), st(.extended, nil, 121)], iob: 2.2, bolus: .init(delivered: 1.2, programmed: 3),
                    ext: .init(end: t + 121 * 60, length: 7200, units: 3)), false
            ),
            (
                "Manual + square wave",
                pump(
                    [st(.extended, nil, 62), st(.manual, -130)], ext: .init(end: t + 62 * 60, length: 7200, units: 3)),
                false
            ),
            (
                "Limited + more",
                pump(
                    [st(.limited, -35), st(.more, -70, 50, "Pizza", percent: 120)], alarm: .pumpLinkLost), false
            ),
            (
                "Safe Basal, Enter BG",
                pump(
                    [st(.limited, -105, 135, "Safe Basal"), st(.less, -90, 75, "Temp Target", target: 150)],
                    alarm: .bgRequired), false
            ),
            ("Boost", pump([st(.more, -70, 50, "Boost", percent: 135)], iob: 4.1), false),
            ("Sleep + carbs", pump([st(.sleep, -450, 30)]), true),
            ("Less + carbs", pump([st(.less, -90, 75, "Activity")]), true),
        ]
        for dark in [false, true] {
            let pal = GraphPalette.of(dark: dark)
            let cols = 3, cellW: CGFloat = 356, cellH: CGFloat = 20 + 196 + 8 + 138 + 16
            let rows = (shots.count + cols - 1) / cols
            let ctx = PumpShapeRenders.canvas(CGFloat(cols) * cellW, CGFloat(rows) * cellH)
            ctx.setFillColor(pal.bg)
            ctx.fill(CGRect(x: 0, y: 0, width: 4000, height: 4000))
            for (i, (name, p, withCarbs)) in shots.enumerated() {
                let x = CGFloat(i % cols) * cellW, y = CGFloat(i / cols) * cellH
                Ink.draw(ctx, name, x: x + 4, y: y + 15, Ink.font(13, .medium), pal.ink)
                let marks = withCarbs ? [carbs] : []
                let alerts = CardAlerts(
                    last: withCarbs ? LastTreatment.Info(tr: carbs, until: now + 900) : nil,
                    muteEnds: withCarbs ? ["c": now + 900] : [:])
                let data = CardData(readings: readings, marks: marks, alerts: alerts, now: now, pump: p)
                for (surface, size, dy) in [
                    (CardSurface.menubarCard, CGSize(width: 340, height: 196), CGFloat(20)),
                    (.widgetCombined, CGSize(width: 332, height: 138), CGFloat(20 + 196 + 8)),
                ] {
                    guard
                        let img = GlucoseCard.image(
                            surface: surface, size: size, config: GraphConfig(), data: data, unit: .mgdl, dark: dark,
                            scale: 3)
                    else { continue }
                    ctx.saveGState()
                    ctx.translateBy(x: x, y: y + dy + size.height)
                    ctx.scaleBy(x: 1, y: -1)
                    ctx.draw(img, in: CGRect(origin: .zero, size: size))
                    ctx.restoreGState()
                }
            }
            PumpShapeRenders.write(ctx, "slots-\(dark ? "dark" : "light")")
        }
    }
}
