// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

// The shared graph fixtures (contracts/graph, README there): the same files Android's GraphFixtureTest runs, so both
// renderers decide every case the same way.

private let now = GraphFixtures.now

/// A y-down bitmap context of `size` points at 2 px per point, as the surfaces draw into.
func cardContext(_ size: CGSize) -> CGContext {
    let ctx = CGContext(
        data: nil, width: Int(size.width * 2), height: Int(size.height * 2), bitsPerComponent: 8, bytesPerRow: 0,
        space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    ctx.translateBy(x: 0, y: size.height * 2)
    ctx.scaleBy(x: 2, y: -2)
    return ctx
}

@Suite struct GlucoseCardTests {
    @Test func noValueIsADashNotANumber() {
        #expect(GlucoseCard.noValueText == "—")
        #expect(Int(GlucoseCard.noValueText) == nil)
    }

    @Test func noReadingDrawsNoValue() {
        let st = CardSurface.test.style(GraphConfig(), sensor: nil)
        let lay = GlucoseCard.draw(
            cardContext(CGSize(width: 340, height: 196)), size: CGSize(width: 340, height: 196), readings: [],
            marks: [],
            now: now, st, GraphPalette.of(dark: false), surface: .test, part: .all)
        #expect(lay.all("value.number").isEmpty)
        #expect(lay.first("value.none")?.info == "NONE")
    }
}

/// Every fixture set has cases (a moved or emptied folder would let the parameterized tests pass with none).
@Test(arguments: [
    "freshness/freshness.json", "clock", "sensor", "place/place.json", "mark", "share", "status.json", "labels",
    "range/range.json", "range/bands.json", "report", "metrics",
])
func fixtureSetHasCases(_ set: String) {
    #expect(!GraphFixtures.cases(set).isEmpty, "\(set) under \(GraphFixtures.dir.path)")
}

/// contracts/trend/bands.json: the one trend arrow (Android TrendFixtureTest): per band the text arrow, the doubled
/// arrow and the words; the face's `arrowText` every text place writes (a stale value writes the ring, as the card
/// draws it); the drawn angle, continuous.
@Suite struct TrendFixtureTests {
    static func list(_ key: String) -> [JSON] {
        (GraphFixtures.object("../trend/bands.json")[key] as? [[String: Any]] ?? []).map(JSON.init)
    }

    @Test func theArrowsAreThere() {
        #expect(Self.list("arrows").count == 8)
        #expect(!Self.list("angles").isEmpty)
    }

    @Test(arguments: list("arrows"))
    func arrow(_ c: JSON) {
        let band = c.number("band").map { Int($0) }
        #expect(TrendAngle.text(band: band) == c.string("text"))
        if let band { #expect(TrendAngle.isDouble(band: band) == c.bool("double")) }
        // the face of a reading with that trend (a rate whose own band is something else: the trend's band wins)
        let rate: Double? = band.map { Double($0) * 0.5 }
        let fresh = Freshness.look(sgv: 100, t: now - 30, rate: rate, band: band, now: now, ended: false)
        #expect(fresh.arrowText == c.string("text"))
        let stale = Freshness.look(sgv: 100, t: now - 6 * 60, rate: rate, band: band, now: now, ended: false)
        #expect(stale.arrowText == "○")
        // one word per arrow, in both languages (VoiceOver)
        #expect(CardWords.en.trend(band) == c.child("words").string("en"))
        #expect(CardWords.es.trend(band) == c.child("words").string("es"))
    }

    @Test(arguments: list("angles"))
    func angle(_ c: JSON) throws {
        let rate = try #require(c.number("rate")), deg = try #require(c.number("deg"))
        #expect(abs(TrendAngle.deg(rate) - deg) < 1e-6)
    }

    /// A reading's trend draws its own band: a rate of 3.4 not yet held 2 min is ↑, not ⇈, on every place.
    @Test func theTrendsBandIsWhatTheCardShows() {
        let held = GraphReading(t: now - 30, v: 180, rate: 3.4, band: 2)
        let face = GlucoseCard.face(CardData(readings: [held], now: now), unit: .mgdl, surface: .menubarTitle)
        #expect(face.arrowText == "↑" && face.band == 2)
        // without a band (a reading with nothing before it): the plain band
        let plain = GraphReading(t: now - 30, v: 180, rate: 3.4)
        #expect(
            GlucoseCard.face(CardData(readings: [plain], now: now), unit: .mgdl, surface: .menubarTitle).arrowText
                == "⇈")
    }
}

@Suite struct FreshnessFixtureTests {
    static let root = GraphFixtures.object("freshness/freshness.json")

    /// The pump's own freshness on a pump card (docs/54 G7; Android FreshnessFixtureTest.pump): its steps and the
    /// shape's face at each age.
    @Test func pump() throws {
        let pump = Self.root.child("pump")
        let stale = PumpFresh.staleAfterS(
            everyS: Int64(pump.number("every_s")!), delayS: Int64(pump.number("delay_s")!))
        #expect(Double(stale) == pump.number("stale_s"))
        #expect(Double(PumpFresh.lostAfterS(stale)) == pump.number("lost_s"))
        let t0: Int64 = 1_800_000_000
        let end = Int64(pump.number("state_end")!)
        func card(_ t: Int64) -> PumpCard {
            PumpCard(
                t: t, iob: 2.4, rate: 0.8, usual: 0.6, states: [PumpCard.State(.less, since: t - 600, end: t + end)],
                stale: stale, lost: PumpFresh.lostAfterS(stale))
        }
        let steps = pump.child("steps")
        let from = try #require(steps["from"] as? [NSNumber]), next = try #require(steps["next"] as? [Any])
        #expect(from.count == next.count)
        for (f, x) in zip(from, next) {
            let got = PumpCard.nextChangeAt(card(t0), now: t0 + f.int64Value).map { $0 - t0 }
            #expect(got == (x as? NSNumber)?.int64Value, "the pump card's next change \(f) s after its data")
        }
        let cases = try #require(pump["cases"] as? [[String: Any]]).map(JSON.init)
        #expect(!cases.isEmpty)
        for c in cases {
            let p = card(t0 - Int64(c.number("age")!))
            let slots = PumpSlots.of(p, now: t0, unit: .mgdl, words: .en)
            let face = try #require(
                PumpFace.of(p, kind: .drop, now: t0, full: 1.2, shown: Set(slots.map(\.kind)), words: .en))
            let x = c.expect
            #expect(face.body.rawValue == x.string("body"), "\(c.testDescription)")
            #expect(face.strike == x.bool("strike"), "\(c.testDescription)")
            #expect(face.underKind.rawValue == x.string("under"), "\(c.testDescription)")
            #expect(!slots.isEmpty == x.bool("states"), "\(c.testDescription)")
        }
    }

    @Test func redrawTimes() throws {
        let steps = Self.root.child("steps")
        let from = try #require(steps["from"] as? [NSNumber]), next = try #require(steps["next"] as? [Any])
        #expect(from.count == next.count)
        for (f, x) in zip(from, next) {
            // null = the step never changes again
            #expect(Freshness.nextChangeAt(0, now: f.doubleValue) == (x as? NSNumber)?.doubleValue, "step after \(f)")
        }
    }

    /// When a reading turns old (#216): its source's cadence, seen in the readings, and its delay; never before 5 min.
    @Test func stale() throws {
        let stale = Self.root.child("stale")
        #expect(stale.number("floor_s") == Freshness.staleS)
        #expect(stale.number("margin_s") == Freshness.staleMarginS)
        #expect(stale.number("every_min_s") == Freshness.everyMinS)
        #expect(stale.number("every_max_s") == Freshness.everyMaxS)
        #expect(stale.number("every_n") == Double(Freshness.everyN))
        for c in try #require(stale["every"] as? [[String: Any]]).map(JSON.init) {
            let times = try #require(c["times"] as? [NSNumber]).map(\.doubleValue)
            let want = c.number("expect"), start = c.number("start")
            #expect(Freshness.every(times, start: start) == want, "\(c.string("name") ?? "?")")
            // annotated readings, shuffled, give their newest the stale age of that cadence
            let readings = Freshness.withStale(
                times.shuffled().map { GraphReading(t: $0, v: 120) }, delay: 65, start: start)
            #expect(
                readings.last?.stale == Freshness.staleAfter(every: want, delay: 65), "\(c.string("name") ?? "?")")
        }
        for c in try #require(stale["after"] as? [[String: Any]]).map(JSON.init) {
            let got = Freshness.staleAfter(every: c.number("every"), delay: try #require(c.number("delay")))
            #expect(got == c.number("expect"), "\(c.string("name") ?? "?")")
        }
        let steps = stale.child("steps")
        let staleS = try #require(steps.number("stale_s"))
        let from = try #require(steps["from"] as? [NSNumber]), next = try #require(steps["next"] as? [Any])
        for (f, x) in zip(from, next) {
            let latest = GraphReading(t: 0, v: 120, stale: staleS)
            #expect(Freshness.nextChangeAt(latest, now: f.doubleValue) == (x as? NSNumber)?.doubleValue, "step \(f)")
        }
    }

    /// The reading's time: the clock time, the day with it from 12 h (or another day), the date after 6 days.
    @Test func timeKinds() throws {
        let times = Self.root.child("times")
        let fileNow = try #require(times.number("now"))
        let cases = try #require(times["cases"] as? [[String: Any]])
        #expect(!cases.isEmpty)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        for c in cases.map(JSON.init) {
            let at = c.number("now") ?? fileNow, age = try #require(c.number("age"))
            #expect(
                Freshness.timeKind(at - age, now: at, calendar: utc).rawValue == c.string("expect"),
                "\(c.string("name") ?? "?")")
        }
    }

    @Test(arguments: GraphFixtures.cases("freshness/freshness.json"))
    func look(_ c: JSON) {
        let e = c.expect
        let l = Freshness.look(
            sgv: c.number("sgv").map { Int($0) }, t: c.number("age").map { now - $0 }, rate: c.number("rate"), now: now,
            ended: c.bool("ended") ?? false, pastEnd: c.bool("past_end") ?? false,
            stale: c.number("stale_s") ?? Freshness.staleS)
        #expect(l.state.rawValue == e.string("state"))
        #expect(l.text == e.string("text"))
        #expect(l.strike == (e.bool("strike") ?? false))
        #expect(l.trend?.rawValue == e.string("trend"))
        #expect(l.fresh.showTime == (e.bool("time") ?? false))
        #expect(l.fresh.showGraph == (e.bool("graph") ?? false))
        #expect(l.ended == (e.bool("ended") ?? false))
        #expect(l.pastEnd == (e.bool("past_end") ?? false))
    }

    /// The card draws what `look` decided: the value (struck), the no-trend ring, the time, the chart.
    @Test(arguments: GraphFixtures.cases("freshness/freshness.json"))
    func card(_ c: JSON) {
        let e = c.expect
        let state = e.string("state") ?? "?", strike = e.bool("strike") ?? false
        var readings: [GraphReading] = []
        if let age = c.number("age"), let sgv = c.number("sgv") {
            let t = now - age
            readings = (1...60).reversed().map { GraphReading(t: t - Double($0) * 60, v: 120, rate: 0) }
            readings.append(GraphReading(t: t, v: sgv, rate: c.number("rate"), stale: c.number("stale_s")))
        }
        var st = CardStyle(graph: GraphStyle(), rings: [], sensorTime: false, bands: Bands())
        let ended = c.bool("ended") == true
        if ended || c.bool("past_end") == true {
            st.sensor = SensorInfo(
                start: now - 15 * 86400 - 3600, end: now - 3600, warmupEnd: now - 15 * 86400, endedAt: ended ? now : nil
            )
        }
        let size = CGSize(width: 360, height: 200)
        let lay = GlucoseCard.draw(
            cardContext(size), size: size, readings: readings, marks: [], now: now, st, GraphPalette.of(dark: true),
            surface: .test, part: .all)
        switch state {
        case "value":
            #expect(lay.all("value.number").map(\.info) == [(e.string("text") ?? "") + (strike ? " struck" : "")])
            #expect((lay.first("value.trend")?.info == "ring") == (e.string("trend") == "none"))
            // the late time; a fresh value shows none (no "now" either: the PoC's look, #181)
            #expect((lay.first("value.time") != nil) == (e.bool("time") ?? false))
            // a sensor past its end (#343) or just ended (#3): the value with its pill
            if e.bool("ended") == true || e.bool("past_end") == true {
                #expect(lay.first("value.status")?.info.hasPrefix("sensor") == true)
            }
        case "no_readings": #expect(lay.first("value.none")?.info == "NO_READINGS")
        case "none": #expect(lay.first("value.none")?.info == "NONE")
        case "ended": #expect(lay.first("value.ended") != nil)
        default: Issue.record("unknown state \(state)")
        }
        if state != "ended" { #expect((lay.first("chart") != nil) == (e.bool("graph") ?? false)) }
    }

    /// A card without a value (the graph widget) shows its data's age: the time label, the dimmed chart, the icon.
    @Test(arguments: GraphFixtures.cases("freshness/freshness.json"))
    func graphOnly(_ c: JSON) {
        let want = c.expect.string("graph_only")
        let fr = Freshness.of(age: c.number("age"), stale: c.number("stale_s") ?? Freshness.staleS)
        #expect(fr.ageMark.rawValue == want)
        var readings: [GraphReading] = []
        if let age = c.number("age"), let sgv = c.number("sgv") {
            readings = (1...60).reversed().map { GraphReading(t: now - age - Double($0) * 60, v: 120, rate: 0) }
            readings.append(GraphReading(t: now - age, v: sgv, rate: c.number("rate"), stale: c.number("stale_s")))
        }
        let st = CardStyle(graph: GraphStyle(), rings: [], value: false, sensorTime: false, bands: Bands())
        let size = CGSize(width: 332, height: 138)
        let lay = GlucoseCard.draw(
            cardContext(size), size: size, readings: readings, marks: [], now: now, st, GraphPalette.of(dark: false),
            surface: .widgetGraph, part: .all)
        switch want {
        case "none": #expect(lay.first("graph.age") == nil && lay.first("chart") != nil)
        case "face": #expect(lay.first("graph.age") == nil && lay.first("value.none") != nil)
        default:
            #expect(lay.first("graph.age")?.info == want)
            #expect(lay.first("chart") != nil)
        }
        // VoiceOver hears the same age (the time at every age)
        let spoken = GlucoseCard.accessibilityLabel(
            CardData(readings: readings, now: now), unit: .mgdl, surface: .widgetGraph, config: GraphConfig(),
            words: .en)
        #expect(spoken.hasPrefix("Glucose:") == (want != "none"), "\(spoken)")
        #expect(spoken.contains("old reading") == (want == "dimmed"), "\(spoken)")
    }

    /// An ended sensor on a card without a value says "Sensor ended" with the flag over the chart, never the last
    /// reading's time (a gap), at every graph widget size; VoiceOver says it too (GraphOnlyAgeTest.endedIsNeverAGap).
    @Test func anEndedSensorIsNeverAGap() {
        let age = 4200.0
        var readings = (1...60).reversed().map { GraphReading(t: now - age - Double($0) * 60, v: 120, rate: 0) }
        readings.append(GraphReading(t: now - age, v: 118, rate: 0.2))
        let sensor = SensorInfo(start: now - 15 * 86400 - 3600, end: now - 3600, warmupEnd: now - 15 * 86400)
        var st = CardStyle(graph: GraphStyle(), rings: [], value: false, sensorTime: true, bands: Bands())
        st.sensor = sensor
        for size in [CGSize(width: 138, height: 138), CGSize(width: 332, height: 138), CGSize(width: 60, height: 60)] {
            let lay = GlucoseCard.draw(
                cardContext(size), size: size, readings: readings, marks: [], now: now, st,
                GraphPalette.of(dark: false), surface: .widgetGraph, part: .all)
            #expect(lay.first("graph.age")?.info == "ended", "\(size)")
            let last = Freshness.timeText(now - age, now: now)
            #expect(!lay.all("time.text").contains { $0.info == last }, "\(size)")
        }
        let spoken = GlucoseCard.accessibilityLabel(
            CardData(readings: readings, sensor: sensor, now: now), unit: .mgdl, surface: .widgetGraph,
            config: GraphConfig(), words: .en)
        #expect(spoken.hasPrefix("Sensor ended. Replace sensor"), "\(spoken)")
    }

    /// A new sensor warming up says so in the pill over the chart ("Warming up · 40m", "Almost ready" past the warm-up's
    /// end), never the previous sensor's last reading time (a gap) nor the countdown at the value's size (#27), at every
    /// graph widget size; VoiceOver says it too (GraphOnlyAgeTest.warmupIsNeverAGap).
    @Test func aWarmingUpSensorIsNeverAGap() {
        let age = 7500.0  // off the hour: a 24-hour hour label never equals the reading's time
        var readings = (1...60).reversed().map { GraphReading(t: now - age - Double($0) * 60, v: 120, rate: 0) }
        readings.append(GraphReading(t: now - age, v: 110, rate: 0))
        let last = Freshness.timeText(now - age, now: now)
        let cases = [
            (
                SensorInfo(start: now - 1200, end: now + 1_208_400, warmupEnd: now + 2400), "Warming up · 40m",
                "Sensor warming up, 40 min left. "
            ),
            (
                SensorInfo(start: now - 3900, end: now + 1_205_700, warmupEnd: now - 300), "Almost ready",
                "Sensor almost ready, waiting for the first reading. "
            ),
        ]
        for (sensor, want, said) in cases {
            var st = CardStyle(graph: GraphStyle(), rings: [], value: false, sensorTime: true, bands: Bands())
            st.sensor = sensor
            for size in [
                CGSize(width: 138, height: 138), CGSize(width: 332, height: 138), CGSize(width: 60, height: 60),
            ] {
                let lay = GlucoseCard.draw(
                    cardContext(size), size: size, readings: readings, marks: [], now: now, st,
                    GraphPalette.of(dark: false), surface: .widgetGraph, part: .all)
                #expect(lay.first("graph.age")?.info == "warmup", "\(size)")
                #expect(lay.first("graph.age.text")?.info == want, "\(size)")
                #expect(!lay.all("time.text").contains { $0.info == last }, "\(size)")
                #expect(lay.all("value.warmup").isEmpty, "\(size): no countdown at the value's size")
                #expect((lay.first("graph.age")?.box?.height ?? .infinity) <= 16 * 1.7, "\(size): the pill's size")
            }
            let spoken = GlucoseCard.accessibilityLabel(
                CardData(readings: readings, sensor: sensor, now: now), unit: .mgdl, surface: .widgetGraph,
                config: GraphConfig(), words: .en)
            #expect(spoken.hasPrefix(said), "\(spoken)")
        }
    }

    /// The age pill never grows past the chart, however narrow the widget (GraphOnlyAgeTest.pillStaysInsideTheChart).
    @Test(arguments: [40.0, 60.0, 90.0, 140.0, 332.0])
    func agePillStaysInsideTheChart(_ w: Double) {
        for age in [10.0, 400.0, 1500.0] {
            var readings = (1...60).reversed().map { GraphReading(t: now - age - Double($0) * 60, v: 120, rate: 0) }
            readings.append(GraphReading(t: now - age, v: 118, rate: 0.2))
            let st = CardStyle(graph: GraphStyle(), rings: [], value: false, sensorTime: false, bands: Bands())
            let size = CGSize(width: w, height: 60)
            let lay = GlucoseCard.draw(
                cardContext(size), size: size, readings: readings, marks: [], now: now, st,
                GraphPalette.of(dark: false),
                surface: .widgetGraph, part: .all)
            guard let chart = lay.first("chart")?.box, let pill = lay.first("graph.age")?.box else {
                Issue.record("w=\(w) age=\(age): no chart or pill"); continue
            }
            #expect(
                pill.minX >= chart.minX - 0.01 && pill.maxX <= chart.maxX + 0.01,
                "w=\(w) age=\(age): \(pill) in \(chart)")
        }
    }
}

@Suite struct ClockFixtureTests {
    /// U+00A0 and U+202F (the day period's spaces) compare as plain spaces.
    private func plain(_ s: String) -> String {
        s.replacingOccurrences(of: "\u{00A0}", with: " ").replacingOccurrences(of: "\u{202F}", with: " ")
    }

    @Test(arguments: GraphFixtures.cases("clock"))
    func timeAndHourLabel(_ c: JSON) {
        let locale = Locale(identifier: c.string("locale") ?? "en-US")
        let minute = Int(c.number("minute") ?? 0), hour24 = c.bool("hour24") ?? true
        #expect(plain(Clock.minuteOfDay(minute, hour24: hour24, locale: locale)) == c.expect.string("time"))
        #expect(plain(Clock.hourLabel(minute / 60, hour24, locale: locale)) == c.expect.string("axis"))
    }
}

@Suite struct SensorLifeFixtureTests {
    @Test(arguments: GraphFixtures.cases("sensor"))
    func badgeWarmupAndRing(_ c: JSON) throws {
        let start = now + (c.number("start") ?? 0)
        let info = SensorInfo(
            start: start, end: now + (c.number("end") ?? 0),
            warmupEnd: c.number("warmup").map { now + $0 } ?? start + 3600,
            renew: c.string("renew").flatMap(SensorRenew.init(rawValue:)), endedAt: c.number("said").map { now + $0 })
        let e = c.expect
        let look = try #require(
            SensorBadge.look(info, now: now, latest: c.number("latest").map { now + $0 }, words: .en))
        let ring = SensorBadge.ring(look, info, now: now, hours: Int(c.number("countdownHours") ?? 8))
        #expect(look.label == e.string("label"))
        #expect(look.ended == e.bool("ended"))
        #expect(look.pastEnd == (e.bool("pastEnd") ?? false))
        #expect(abs(look.life - (e.number("life") ?? .nan)) <= 0.001)
        #expect(look.warmup == e.string("warmup"))
        if let want = e.number("ring") { #expect(abs((ring ?? .nan) - want) <= 0.001) } else { #expect(ring == nil) }
        // the sensor's pill as the value's place draws it, for a reading at `latest`
        let latest = c.number("latest").map { now + $0 }
        var face = Freshness.look(
            sgv: latest == nil ? nil : 120, t: latest, rate: 0, now: now, ended: look.ended, pastEnd: look.pastEnd,
            warmup: look.warmup)
        face.renew = look.renew
        let pill = StatusBadge.sensor(face, .en)
        let wp = e.child("pill")
        #expect(pill?.kind == wp.string("kind") && pill?.text == wp.string("text") && pill?.short == wp.string("short"))
    }
}

@Suite struct PlaceFixtureTests {
    static let root = GraphFixtures.object("place/place.json")

    @Test func roomsKeptFreeOfLabels() {
        for r in Self.root["rooms"] as? [[String: Any]] ?? [] {
            let label = r["label"] as? String ?? ""
            let got = (Double(GlucoseGraph.sensorWidth(label, d: 1)) * 10).rounded() / 10
            #expect(abs(((r["room"] as? NSNumber)?.doubleValue ?? .nan) - got) <= 0.05, "room \(label)")
        }
    }

    @Test(arguments: GraphFixtures.cases("place/place.json"))
    func sensorSpot(_ c: JSON) {
        let card = c.child("card")
        var g = GraphStyle()
        g.axisLabels = card.bool("axisLabels") ?? true
        let st = CardStyle(
            graph: card.bool("graph") == true ? g : nil, value: card.bool("value") ?? true,
            sensorTime: card.bool("sensorTime") ?? true, bands: Bands())
        let latest = now - (c.number("age") ?? 60)
        let kind = c.string("sensor") ?? "none"
        let info: SensorInfo? =
            switch kind {
            case "live": SensorInfo(start: now - 2 * 86400, end: now + 13 * 86400, warmupEnd: now - 2 * 86400 + 3600)
            case "warmup": SensorInfo(start: now - 600, end: now + 15 * 86400 - 600, warmupEnd: now + 3000)
            case "ended", "past_end":
                SensorInfo(start: now - 15 * 86400 - 3600, end: now - 3600, warmupEnd: now - 15 * 86400)
            default: nil
            }
        let look = SensorBadge.look(info, now: now, latest: kind == "warmup" ? nil : latest, words: .en)
        #expect(GlucoseCard.sensorSpot(st, look, Freshness.of(age: now - latest)).rawValue == c.expect.string("spot"))
        let chart = c.child("chart")
        if let h = chart.number("h") {
            let top = GlucoseGraph.sensorTop(CGFloat(h), lane1: 0, d: 1)
            let want = (c.expect["box"] as? [NSNumber])?.map(\.doubleValue) ?? []
            #expect(want.count == 3)
            if want.count == 3 {
                #expect(want[0] == 0)
                #expect(abs(Double(top) - want[1]) < 0.05)
                #expect(abs(Double(GlucoseGraph.sensorDp) - want[2]) < 0.05)
            }
        }
    }
}

@Suite struct MarkFixtureTests {
    @Test(arguments: GraphFixtures.cases("mark"))
    func ringMarkAndCrown(_ c: JSON) {
        let t = c["tir"] as? [String: Double] ?? [:], e = c.expect
        let tir = TimeInRange(
            veryLow: t["veryLow"] ?? 0, low: t["low"] ?? 0, tight: t["tight"] ?? 0, target: t["target"] ?? 0,
            high: t["high"] ?? 0, veryHigh: t["veryHigh"] ?? 0, coverage: t["coverage"] ?? 0)
        let range: TirRange = c.string("range") == "tight" ? .tight : .inRange
        let col = GlucoseGraph.pct3(tir.below, tir.inRange, tir.above)
        #expect(TirMark.of(tir, range).rawValue == e.string("mark"))
        #expect(TirRing.text(tir, RingSpec(window: 86_400, range: range)) == e.string("text"))
        #expect([col.0, col.1, col.2] == (e["column"] as? [Int] ?? []))
        #expect(TirMark.column(tir) == (e.bool("crown") ?? false))
        #expect((Bloom.of(tir, range)?.rawValue ?? "none") == e.string("flower"))
    }
}

@Suite struct ShareFixtureTests {
    @Test(arguments: GraphFixtures.cases("share"))
    func shareText(_ c: JSON) {
        let goals: [String: Goal] = [
            "veryHigh": .veryHigh, "above": .above, "inRange": .inRange, "below": .below, "veryLow": .veryLow,
        ]
        let locale = Locale(identifier: c.string("locale") ?? "en-US")
        let x = c.number("x") ?? 0, goal = c.string("goal")
        let got =
            goal == "coverage"
            ? ShareText.coverage(x, locale: locale) : ShareText.of(x, goal.flatMap { goals[$0] }, locale: locale)
        #expect(got == c.string("expect"))
    }
}

/// contracts/graph/report/report.json: the report's periods, its 5-minute step and what a period counts (Android
/// `GraphFixtureTest.report`).
@Suite struct ReportFixtureTests {
    @Test func periodsAndStep() {
        let file = GraphFixtures.object("report/report.json")
        #expect(GlucoseReport.periods == (SettingsSpec.options["reportPeriod"] ?? []).compactMap { Int($0) })
        #expect(GlucoseReport.defaultDays == file.number("opens").map { Int($0) })
        #expect(GlucoseReport.step == file.number("stepS"))
        #expect(Goal.minCoverage == file.number("minCoverage"))
        let notes = (file["notes"] as? [[String: Any]] ?? []).map(JSON.init)
        #expect(notes.map { $0.string("note") } == GlucoseReport.CoverageNote.allCases.map(\.rawValue))
        for n in notes {
            #expect(GlucoseReport.CoverageNote(rawValue: n.string("note") ?? "")?.from == n.number("from"))
        }
    }

    @Test(arguments: GraphFixtures.cases("report"))
    func period(_ c: JSON) {
        var readings: [GraphReading] = []
        for run in c["readings"] as? [[NSNumber]] ?? [] {
            let r = run.map(\.doubleValue)
            readings += stride(from: r[0], to: r[1], by: r[2]).map { GraphReading(t: now + $0, v: r[3]) }
        }
        let days = Int(c.number("days") ?? 0)
        #expect(GlucoseReport.periods.contains(days))
        let report = GlucoseReport.of(
            readings, days: days, now: now + (c.number("now") ?? 0), config: GraphConfig(), unit: .mgdl)
        let e = c.expect
        #expect(report.empty == e.bool("empty"))
        guard !report.empty else { return }
        #expect(report.coverage == e.string("coverage"))
        #expect(report.lowCoverage == e.bool("lowCoverage"))
        #expect(report.note.rawValue == e.string("note"))
        // under a quarter the goals get no verdict
        #expect(report.rows.allSatisfy { $0.met == nil } == (report.note == .strong))
        #expect(report.rows.first { $0.kind == .target }?.share == e.string("inRange"))
        #expect(report.average.value == "\(Int(e.number("mean") ?? 0)) mg/dL")
    }
}

/// contracts/graph/metrics/stored.json: a metric beside the value counts the stored days before the panel's own
/// (Android `GraphFixtureTest.storedMetrics`).
@Suite struct StoredMetricsFixtureTests {
    @Test(arguments: GraphFixtures.cases("metrics"))
    func window(_ c: JSON) {
        let held = GraphFixtures.object("metrics/stored.json").number("held") ?? 0
        var all: [GraphReading] = []
        for run in c["readings"] as? [[NSNumber]] ?? [] {
            let r = run.map(\.doubleValue)
            all += stride(from: r[0], to: r[1], by: r[2]).map { GraphReading(t: now + $0, v: r[3]) }
        }
        let chart = all.filter { $0.t >= now - held }
        let window = c.number("window") ?? 0
        var config = GraphConfig()
        config.slots = [RingSpec(window: window)]
        let bands = config.bands.sane()
        let slots = SlotNumbers.of(chart, now: now, configs: [config], all: { all })
        let m = try? #require(slots.metrics(window, bands))
        let e = c.expect
        #expect(m.map { ShareText.whole($0.tir.inRange) } == e.string("inRange"))
        #expect(abs((m?.tir.coverage ?? -1) - (e.number("coverage") ?? 0)) < 0.001)
        #expect(m.map { Int($0.mean.rounded()) } == e.number("mean").map { Int($0) })
        // the panel drawing the chart's readings takes them as they are
        #expect(slots.counted == chart.count)
    }
}

/// The treatment amounts of the status fixtures (the status, badge and slot: AppTests `StatusFixtureTests`).
@Suite struct AmountFixtureTests {
    @Test(arguments: GraphFixtures.cases("status.json"))
    func amounts(_ c: JSON) {
        let marks = (c["treatments"] as? [[String: Any]] ?? []).map {
            GraphMark(
                t: now + (($0["t"] as? NSNumber)?.doubleValue ?? 0), k: $0["k"] as? String ?? "",
                a: ($0["a"] as? NSNumber)?.doubleValue ?? 0, n: $0["n"] as? String ?? "", id: $0["id"] as? String ?? "")
        }
        for (id, want) in c.expect["amounts"] as? [String: Any] ?? [:] {
            let mark = marks.first { $0.id == id }
            #expect(mark != nil, "amount \(id) exists")
            if let mark {
                #expect(
                    TreatmentMarks.amount(mark, locale: Locale(identifier: "en")) == want as? String, "amount \(id)")
            }
        }
    }
}

@Suite struct LabelFixtureTests {
    static let files: [String: (pct: CGFloat, value: CGFloat)] = {
        let names =
            (try? FileManager.default.contentsOfDirectory(atPath: GraphFixtures.dir.appending(path: "labels").path))
            ?? []
        return Dictionary(
            uniqueKeysWithValues: names.filter { $0.hasSuffix(".json") }.map { f in
                let o = GraphFixtures.object("labels/\(f)")
                return ("labels/\(f)", (CGFloat(o.number("pctLabel") ?? 0), CGFloat(o.number("valueLabel") ?? 0)))
            })
    }()

    static func marksOf(_ m: Any?) -> MarkShow {
        if m == nil { return .defaults }
        if (m as? String) == "all" { return .all }
        guard let o = m as? [String: [String]] else { return .defaults }
        return MarkShow.parse(o.map { "\($0.key):" + $0.value.joined(separator: "+") }.joined(separator: ","))
    }

    @Test(arguments: GraphFixtures.cases("labels"))
    func layout(_ c: JSON) throws {
        func r(_ v: CGFloat) -> Double { (Double(v) * 2).rounded() / 2 }
        func near(_ a: Any?, _ b: Double) -> Bool {
            ((a as? NSNumber)?.doubleValue).map { abs($0 - b) <= 0.5 } ?? false
        }
        let file = try #require(c.testDescription.components(separatedBy: ": ").first)
        let widths = try #require(Self.files[file])
        let chart = c.child("chart")
        let w = CGFloat(chart.number("w") ?? 0), h = CGFloat(chart.number("h") ?? 0)
        let window = (c.number("hours") ?? 12) * 3600
        // a large system font: the labels and the side columns' widest labels grow, the geometry doesn't
        let scale = GlucoseGraph.textScale(CGFloat(c.number("fontScale") ?? 1))
        let (left, right) = GlucoseGraph.plotX(
            0, w, pct: c.bool("pct") ?? true, labels: true, d: 1, pctW: widths.pct * scale, valW: widths.value * scale)
        let from = now - window
        let marks = (c["treatments"] as? [[String: Any]] ?? []).map {
            GraphMark(
                t: now + (($0["t"] as? NSNumber)?.doubleValue ?? 0), k: $0["k"] as? String ?? "",
                a: ($0["a"] as? NSNumber)?.doubleValue ?? 0, id: $0["id"] as? String ?? "")
        }.filter { $0.t >= from && $0.t <= now }
        let lanes = GlucoseGraph.lanes(h, d: 1)
        let lay = TreatmentMarks.layout(
            marks, x: { left + CGFloat(($0 - from) / window) * (right - left) }, now: now, minX: 0, maxX: w,
            lanes: lanes,
            d: 1, show: Self.marksOf(c["marks"]), words: c.string("locale") == "es" ? .es : .en, textScale: scale,
            reserve: c.number("hourDent").map { CGFloat($0) },
            looks: Dictionary(
                uniqueKeysWithValues: (c["treatments"] as? [[String: Any]] ?? []).compactMap { o in
                    (o["look"] as? String).flatMap(MarkLook.init).map { (o["id"] as? String ?? "", $0) }
                }))
        let got = lay.labels.sorted { $0.left + $0.w / 2 < $1.left + $1.w / 2 }
        // the width model holds the real text (SF Pro) of every label
        let bold = Ink.font(TreatmentMarks.labelSize * scale, .bold)
        let medium = Ink.font(TreatmentMarks.labelSize * scale, .medium)
        for l in got {
            let real =
                l.amounts.reduce(0) { $0 + Ink.width($1, bold) }
                + CGFloat(max(0, l.amounts.count - 1)) * Ink.width(TreatmentMarks.sep, medium)
                + (l.time.map { Ink.width((l.amounts.isEmpty ? "" : " ") + $0, medium) } ?? 0)
            #expect(real <= l.w + 0.01, "\"\(l.text)\" is \(real) wide, modelled \(l.w)")
        }
        let e = c.expect
        let plot = e["plot"] as? [Any] ?? []
        #expect(plot.count == 2 && near(plot[0], r(left)) && near(plot[1], r(right)), "plot [\(r(left)), \(r(right))]")
        #expect((e["lanes"] as? Int) == lanes)
        #expect((e["dropped"] as? [[String]] ?? []) == lay.dropped.map { $0.map(\.id) })
        let want = e["labels"] as? [[String: Any]] ?? []
        let dump = got.map { "{\($0.members.map(\.id)) \"\($0.text)\" lane \($0.lane) x \(r($0.left + $0.w / 2))}" }
        #expect(
            want.count == got.count
                && zip(want, got).allSatisfy { wl, l in
                    (wl["ids"] as? [String]) == l.members.map(\.id) && (wl["text"] as? String) == l.text
                        && (wl["lane"] as? Int) == l.lane && near(wl["x"], r(l.left + l.w / 2))
                }, "labels \(dump)")
    }
}
