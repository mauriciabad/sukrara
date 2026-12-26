// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// A moment of the chart: what is read there, how it is drawn beside the value of now, how it is said.
@Suite struct MomentTests {
    private let now = GraphFixtures.now
    private let size = CGSize(width: 378, height: 330)

    /// A reading a minute, 100 and from `high` on 200.
    private func readings(hours: Double, high: Double = 0) -> [GraphReading] {
        let n = Int(hours * 60)
        return (0...n).map { i in
            let t = now - Double(n - i) * 60
            return GraphReading(t: t, v: t > now - high * 3600 ? 200 : 100, rate: 0, band: 0)
        }
    }

    private func mark(_ k: String, _ a: Double, _ hoursAgo: Double, _ note: String = "") -> GraphMark {
        GraphMark(t: now - hoursAgo * 3600, k: k, a: a, n: note, id: "\(k)\(hoursAgo)")
    }

    @Test func itIsTheNearestReading() {
        let all = readings(hours: 2)
        #expect(GraphMoment.at(now - 3629, readings: all, marks: [], near: 60).t == now - 3600)
        #expect(GraphMoment.at(now - 3631, readings: all, marks: [], near: 60).t == now - 3660)
        #expect(GraphMoment.at(now + 40, readings: all, marks: [], near: 60).t == now)
        // a source of a reading every five minutes: the line goes on between them
        let few = stride(from: 0.0, through: 12, by: 1).map { GraphReading(t: now - 3600 + $0 * 300, v: 100 + $0) }
        #expect(GraphMoment.at(now - 140, readings: few, marks: [], near: 1).reading?.v == 112)
    }

    @Test func aGapHasNoReading() {
        let all = readings(hours: 2).filter { $0.t < now - 5400 || $0.t > now - 1800 }
        let inside = GraphMoment.at(now - 3600, readings: all, marks: [], near: 600)
        #expect(inside.reading == nil && inside.t == now - 3600)
        #expect(GraphMoment.at(now - 2000, readings: all, marks: [], near: 600).reading != nil)
        #expect(GraphMoment.at(now, readings: [], marks: [], near: 600).reading == nil)
    }

    @Test func itSaysWhatHadBeenEaten() {
        let marks = [mark("carbs", 55, 3), mark("rapid", 6, 3.1), mark("carbs", 20, 9), mark("long", 16, 2.9)]
        func kinds(_ hoursAgo: Double) -> [String] {
            GraphMoment.at(now - hoursAgo * 3600, readings: [], marks: marks, near: 300).entries.map {
                "\($0.k)\($0.a)"
            }
        }
        #expect(kinds(2) == ["rapid6.0", "carbs55.0"])  // the last ones before it, not the long-acting dose
        #expect(kinds(2.9) == ["carbs55.0", "long16.0"])  // the one under the finger is meant
        #expect(kinds(5.9) == [])  // nothing in the three hours before
        #expect(kinds(6.2) == ["carbs20.0"])
        #expect(kinds(12) == [])  // nothing of later
    }

    @Test func whatIsPassedIsFeltTheStrongestFirst() {
        let b = Bands()
        func at(_ t: TimeInterval, _ v: Double) -> GraphMoment { GraphMoment(t: t, reading: GraphReading(t: t, v: v)) }
        let carbs = [GraphMark(t: 150, k: "carbs", a: 10)]
        func passed(_ a: GraphMoment, _ b2: GraphMoment, _ m: [GraphMark] = [], apart: Bool = true) -> GraphNotch? {
            GraphNotch.passed(from: a, to: b2, marks: m, bands: b, isApart: apart)
        }
        #expect(passed(at(100, 100), at(200, 69), carbs) == .treatment)
        #expect(passed(at(200, 100), at(100, 100), carbs, apart: false) == .treatment)
        #expect(passed(at(100, 70), at(200, 69), apart: false) == .edge)
        #expect(passed(at(100, 100), at(200, 101)) == .reading)
        #expect(passed(at(100, 100), at(200, 101), apart: false) == nil)
        #expect(passed(at(100, 100), at(100, 100), carbs) == nil)
        // the same one isn't felt again on the way on
        #expect(passed(at(150, 100), at(200, 100), carbs, apart: false) == nil)
    }

    // MARK: drawn

    private func layout(
        _ view: ChartView?, dark: Bool = false, value: Double? = nil, words: CardWords = .en, unit: GlucoseUnit = .mgdl
    )
        -> CardLayout
    {
        var all = readings(hours: 40, high: 5)
        if let value { all[all.count - 1].v = value }
        var style = CardSurface.test.style(GraphConfig(), sensor: nil, words: words)
        style.unit = unit
        return GlucoseCard.render(
            size: size, readings: all, marks: [mark("carbs", 55, 3), mark("rapid", 6, 3)], now: now, style,
            .of(dark: dark), surface: .test, overflow: 12, view: view)!.layout
    }

    private func looking(_ hoursAgo: Double, end: Double = 0) -> ChartView {
        let t = now - hoursAgo * 3600
        let m = GraphMoment.at(
            t, readings: readings(hours: 40, high: 5), marks: [mark("carbs", 55, 3), mark("rapid", 6, 3)], near: 960)
        return ChartView(end: now - end * 3600, now: 1, saysDay: true, reading: MomentLook(m))
    }

    /// The value of now stays whole while another is read, and that one is in nobody's way.
    @Test(arguments: [GlucoseUnit.mgdl, .mmol], [100.0, 45, 312])
    func theValueOfNowStays(_ unit: GlucoseUnit, _ value: Double) throws {
        for words in [CardWords.en, .es] {
            let before = layout(nil, value: value, words: words, unit: unit)
            let read = layout(looking(2), value: value, words: words, unit: unit)
            let number = try #require(read.first("value.number")?.box)
            #expect(number == before.first("value.number")?.box)
            let face = try #require(read.first("moment")?.box)
            for taken in ["value.number", "value.trend", "value.status"] {
                if let box = read.first(taken)?.box { #expect(!box.intersects(face), "\(taken) \(value) \(unit)") }
            }
            #expect(CGRect(origin: .zero, size: size).insetBy(dx: -0.5, dy: -0.5).contains(face))
            // over the plot, where no finger is
            #expect(face.maxY <= (read.first("chart.plot")?.box?.minY ?? 0))
            // far from as large as the value of now
            #expect(face.height < 1.4 * number.height)
        }
    }

    /// Outside what a sensor measures the store has 39 and 401: numbers nobody measured, so they are written as the value of
    /// now is.
    @Test(arguments: [(39.0, "LO"), (401, "HI")], [GlucoseUnit.mgdl, .mmol])
    func outsideTheSensorsRangeItHasNoNumber(_ at: (v: Double, text: String), _ unit: GlucoseUnit) throws {
        let all = readings(hours: 12).map { GraphReading(t: $0.t, v: at.v, rate: 0, band: 0) }
        let moment = GraphMoment(t: now - 3 * 3600, reading: all[all.count - 181])
        var style = CardSurface.test.style(GraphConfig(), sensor: nil, words: .en)
        style.unit = unit
        let drawn = try #require(
            GlucoseCard.render(
                size: size, readings: all, marks: [], now: now, style, .of(dark: false), surface: .test, overflow: 12,
                view: ChartView(end: now, reading: MomentLook(moment)))
        ).layout
        #expect(drawn.first("moment")?.info.hasSuffix("| \(at.text)") == true, "\(drawn.first("moment")?.info ?? "")")
        #expect(drawn.first("value.number")?.info == at.text)
        let written = moment.written(now: now, unit: unit, bands: Bands(), words: .en).split(separator: "\n")
        #expect(written.last?.hasPrefix(at.text + ", ") == true, "\(written)")
    }

    @Test func itsLineStandsAtItsTime() throws {
        let read = layout(looking(3))
        let plot = try #require(read.first("chart.plot")?.box)
        let line = try #require(read.first("chart.moment")?.box)
        #expect(abs((plot.maxX - line.minX) / plot.width - 3 / 12) < 0.002)
    }

    @Test func aChartThatLeftNowSaysWhichDay() throws {
        #expect(layout(ChartView(end: now - 30 * 3600, now: 1)).first("chart.day") == nil)  // where it isn't asked for
        #expect(layout(looking(3)).first("chart.day") == nil)  // it ends now
        let there = layout(looking(28, end: 26))
        let day = try #require(there.first("chart.day"))
        #expect(day.info.hasSuffix("1d ago") || day.info.hasSuffix("26h ago"), "\(day.info)")
        let pill = try #require(there.first("chart.now")?.box)
        #expect(!pill.intersects(try #require(day.box)))
    }

    /// The calendar opens from the day's name, so it says where that is, on a plate as all that isn't now.
    @Test func theDaysNameCanBeTouched() throws {
        let data = CardData(readings: readings(hours: 40, high: 5), now: now)
        func day(_ end: TimeInterval) -> CGRect? {
            GlucoseCard.picture(
                surface: .test, size: size, config: GraphConfig(), data: data, unit: .mgdl, dark: false,
                view: ChartView(end: end, now: 1, saysDay: true)
            ).day
        }
        #expect(day(now) == nil)
        let box = try #require(day(now - 26 * 3600))
        #expect(box.height == GlucoseGraph.nowPill && box.width > 60)
    }

    /// After three hours without a reading every card has the value's face instead of its chart, but the one somebody can
    /// go back in: just then they want to.
    @Test(arguments: [4.0, 30]) func aChartToLookBackInStays(_ hours: Double) throws {
        let old = readings(hours: 40, high: 5).map { r in
            var r = r
            r.t -= hours * 3600
            return r
        }
        func drawn(_ view: ChartView?) -> CardLayout {
            let sensor = SensorInfo(start: now - 5 * 86_400, end: now + 86_400, warmupEnd: now - 4 * 86_400)
            return GlucoseCard.render(
                size: size, readings: old, marks: [], now: now,
                CardSurface.test.style(GraphConfig(), sensor: sensor, words: .en), .of(dark: false), surface: .test,
                overflow: 12, view: view)!.layout
        }
        #expect(drawn(nil).first("chart.plot") == nil)
        #expect(drawn(ChartView(end: now)).first("chart.plot") == nil)
        var view = ChartView(end: now)
        view.looksBack = true
        let there = drawn(view)
        #expect(there.first("chart.plot") != nil && there.first("chart.sensor") != nil)
        // and it says that there is no value now
        #expect(there.first("value.number") == nil)
        #expect(there.first("value.none")?.info == "NO_READINGS")
    }

    @Test func daysHaveTheirNames() {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Madrid")!
        // Friday 25 December 2026, 9 PM in Madrid
        let now = calendar.date(from: DateComponents(year: 2026, month: 12, day: 25, hour: 21))!.timeIntervalSince1970
        func day(_ ago: Double, _ w: CardWords) -> String { w.day(now - ago * 3600, now: now, calendar: calendar) }
        #expect(
            [day(1, .en), day(22, .en), day(72, .en), day(24 * 6, .en)] == [
                "Today", "Yesterday", "Tuesday", "Saturday",
            ])
        #expect(day(24 * 7, .en).contains("18"))
        #expect([day(1, .es), day(22, .es), day(72, .es)] == ["Hoy", "Ayer", "Martes"])
        #expect(
            CardWords.en.window(from: now - 30 * 3600, to: now - 18 * 3600, now: now, calendar: calendar)
                == "Yesterday – Today · 18h ago")
        // until midnight sharp is still the day before
        #expect(
            CardWords.es.window(from: now - 33 * 3600, to: now - 21 * 3600, now: now, calendar: calendar)
                == "Ayer · hace 21 h")
    }

    @Test func aCardOfOneWindowIsTheSameCard() throws {
        let all = readings(hours: 40, high: 5)
        let config = GraphConfig()
        let data = CardData(readings: all, marks: [], now: now)
        let slots = SlotNumbers.of(all, now: now, configs: [config])
        let from = now - 38 * 3600, end = now - 26 * 3600
        let part = data.showing(from: from, to: end, of: [Array(all[..<900]), Array(all[900...])], slots: slots)
        #expect(part.readings.count < 900)
        let view = ChartView(end: end, now: 1)
        func drawn(_ data: CardData) throws -> CFData {
            let picture = GlucoseCard.picture(
                surface: .test, size: size, config: config, data: data, unit: .mgdl, dark: false, view: view)
            return try #require(picture.image?.dataProvider?.data)
        }
        #expect(
            try drawTheSame {
                try drawn(data)
            } _: {
                try drawn(part)
            })
    }

    // MARK: said

    @Test func itIsSaid() {
        let m = GraphMoment(
            t: now - 3600, reading: GraphReading(t: now - 3600, v: 187, rate: 1.5, band: 1),
            entries: [mark("rapid", 6, 2), mark("carbs", 55, 1.9)])
        let said = m.spoken(now: now, unit: .mgdl, bands: Bands(), words: .en)
        #expect(said.contains("1 h ago: 187 milligrams per decilitre, rising, high. "))
        #expect(said.contains("carbs 55 grams. ") && said.hasSuffix("rapid insulin 6 units"))
        let none = GraphMoment(t: now - 3600, reading: nil)
        #expect(none.spoken(now: now, unit: .mmol, bands: Bands(), words: .es).hasSuffix(": Sin lectura"))
    }

    // MARK: how long a frame takes

    /// Ninety days of a reading a minute: a frame costs what its window shows.
    @Test func aFrameCostsWhatItShows() {
        let all = RealisticSynthetic.readings(until: now, days: 90)
        let config = GraphConfig()
        let marks = (0..<720).map {
            GraphMark(t: now - Double($0) * 3 * 3600, k: $0 % 2 == 0 ? "carbs" : "rapid", a: 5)
        }
        let data = CardData(readings: Array(all.suffix(31 * 1440)), marks: marks, now: now)
        let slots = SlotNumbers.of(data.readings, now: now, configs: [config])
        let parts = [Array(all.dropLast(31 * 1440)), data.readings]
        let clock = ContinuousClock()
        for (name, span, ago) in [
            ("12h now", 0.5, 0.0), ("12h, 60 days back", 0.5, 60), ("3h", 0.125, 60), ("7 days", 7, 60),
            ("31 days", 31, 45),
        ] {
            let frames = 30
            var times: [Duration] = []
            for i in 0..<frames {
                let end = now - ago * 86_400 - Double(i) * 600
                let span = span * 86_400
                times.append(
                    clock.measure {
                        let part = data.showing(from: end - span, to: end, of: parts, slots: slots)
                        let y = GlucoseCard.yRange(
                            surface: .test, config: config, readings: part.readings, end: end, span: span)
                        let m = GraphMoment.at(end - span / 2, readings: part.readings, marks: marks, near: span / 45)
                        let view = ChartView(end: end, y: y, now: 1, span: span, saysDay: true, reading: MomentLook(m))
                        _ = GlucoseCard.picture(
                            surface: .test, size: size, config: config, data: part, unit: .mgdl, dark: false, scale: 3,
                            view: view)
                    })
            }
            times.sort()
            print("frame \(name): middle \(times[frames / 2]), longest \(times.last!)")
        }
    }
}
