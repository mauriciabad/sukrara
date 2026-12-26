// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The card on the Apple Watch: its first page, the page that goes back in time, and the complications.
@Suite struct WatchCardTests {
    static let now: TimeInterval = 1_798_293_000

    /// A reading each 5 minutes over the last day, 112 at the end; `ago` = how old the newest is.
    static func data(ago: TimeInterval = 20, last: Double = 112) -> CardData {
        let readings = (0..<288).reversed().map { i in
            GraphReading(t: now - ago - Double(i) * 300, v: i == 0 ? last : 110 + Double(i % 40), rate: 0.1)
        }
        let marks = [
            GraphMark(t: now - 6 * 3600, k: "rapid", a: 4.5, id: "a"),
            GraphMark(t: now - 6 * 3600, k: "carbs", a: 45, id: "b"),
        ]
        return CardData(readings: readings, marks: marks, now: now)
    }

    private func laid(
        _ surface: CardSurface, _ data: CardData, part: CardPart = .all, size: CGSize = CGSize(width: 195, height: 180),
        view: ChartView? = nil, config: GraphConfig = GraphConfig()
    ) throws -> CardLayout {
        try #require(
            GlucoseCard.render(
                size: size, readings: data.readings, marks: data.marks, now: data.now,
                surface.style(config, sensor: data.sensor), GlucoseCard.palette(surface, dark: true, contrast: false),
                surface: surface, alerts: data.alerts, view: view, part: part)
        ).layout
    }

    @Test func theFirstPageHasTheValueOneMetricAndTheGraph() throws {
        let card = try laid(.watchApp, Self.data())
        #expect(card.first("value.number")?.info == "112")
        #expect(card.all("slot").count == 1)
        #expect(card.first("chart.plot") != nil)
    }

    @Test func anOldValueIsStruckAndSaysWhen() throws {
        let card = try laid(.watchApp, Self.data(ago: 480))
        #expect(card.first("value.number")?.info == "112 struck")
        #expect(card.first("time.text") != nil)
        #expect(try laid(.watchApp, Self.data(ago: 1500)).first("value.number") == nil)
    }

    @Test func theCalmCardHasNoMetricAndNothingLogged() throws {
        let card = try laid(.watchApp, Self.data(), config: GraphConfig().calm())
        #expect(card.first("value.number") != nil)
        #expect(card.all("slot").isEmpty)
        #expect(!card.elements.contains { $0.name.hasPrefix("chart.mark") })
    }

    @Test func whatIsReadOfThePastStandsAlone() throws {
        let data = Self.data()
        let old = data.readings[data.readings.count - 61]
        let moment = GraphMoment.at(old.t, readings: data.readings, marks: data.marks, near: 300)
        let view = ChartView(end: Self.now, span: 12 * 3600, reading: MomentLook(moment))
        let card = try laid(.watchLook, data, view: view)
        // the value of now isn't beside it
        #expect(card.first("value.number") == nil)
        let said = try #require(card.first("moment")?.info)
        #expect(said.contains("\(old.sgv)"))
        #expect(said.contains("4.5u") && said.contains("45g"))
    }

    @Test func theNewestReadingIsNow() throws {
        let data = Self.data()
        let newest = try #require(data.latest)
        func said(_ data: CardData) throws -> String {
            let moment = GraphMoment(t: newest.t, reading: data.latest)
            let view = ChartView(end: Self.now, reading: MomentLook(moment, shown: 0))
            return try #require(try laid(.watchLook, data, view: view).first("moment")?.info)
        }
        #expect(try said(data).hasPrefix("Now"))
        // 8 minutes later it is of then
        var later = data
        later.now += 480
        #expect(try !said(later).hasPrefix("Now"))
    }

    @Test func aFaceShowsThreeHoursAndNoMetric() throws {
        #expect(GlucoseCard.chartSpan(surface: .watchFace, config: GraphConfig()) == TimeInterval(3 * 3600))
        let value = try laid(.watchFace, Self.data(), part: .value, size: CGSize(width: 78, height: 69))
        #expect(value.first("value.number")?.info == "112")
        #expect(value.all("slot").isEmpty)
    }

    /// Little data: the number and its line, and nothing that A has beside them; its range is in the words, so not on the picture too.
    @Test func theNumberPageHasTheNumberAndThreeHours() throws {
        #expect(GlucoseCard.chartSpan(surface: .watchNumber, config: GraphConfig()) == TimeInterval(3 * 3600))
        var high = Self.data(last: 214)
        high.sensor = SensorInfo(start: Self.now - 86_400, end: Self.now + 86_400, warmupEnd: Self.now - 80_000)
        let value = try laid(.watchNumber, high, part: .value, size: CGSize(width: 195, height: 90))
        #expect(value.first("value.number")?.info == "214")
        #expect(value.all("slot").isEmpty && value.first("value.range") == nil)
        let graph = try laid(.watchNumber, high, part: .graph, size: CGSize(width: 195, height: 60))
        #expect(graph.first("chart.plot") != nil)
        #expect(!graph.elements.contains { $0.name.hasPrefix("chart.mark") || $0.name.contains("sensor") })
        // the number is larger than on the overview
        let size = { (l: CardLayout) in l.first("value.number")?.box?.height ?? 0 }
        #expect(size(value) > 1.3 * size(try laid(.watchApp, high)))
    }

    @Test func theRangeAndTheTrendInWords() {
        func words(_ data: CardData, _ w: CardWords = .en) -> String? {
            GlucoseCard.rangeAndTrend(data, config: GraphConfig(), words: w)
        }
        #expect(words(Self.data()) == "In range, steady")
        #expect(words(Self.data(last: 214)) == "High, steady")
        #expect(words(Self.data(last: 64), .es) == "Baja, estable")
        // an old value has no range any more, and none has none
        #expect(words(Self.data(ago: 480)) == nil)
        #expect(words(Self.data(ago: 1500)) == nil)
        #expect(words(CardData(readings: [], now: Self.now)) == nil)
    }

    /// *High, rising* beside an arrow that points up, not *High, steady*.
    @Test func theWordsSayWhereTheArrowPoints() {
        func words(_ rate: Double, _ arrows: ArrowStyle = .turning) -> String? {
            var data = Self.data(last: 214)
            data.readings[data.readings.count - 1].rate = rate
            var config = GraphConfig()
            config.arrows = arrows
            return GlucoseCard.rangeAndTrend(data, config: config, words: .en)
        }
        #expect(words(0.8) == "High, rising" && words(-0.8) == "High, falling")
        #expect(words(0.3) == "High, steady" && words(-0.3) == "High, steady")
        #expect(words(1.5) == "High, rising" && words(2.5) == "High, rising fast")
        // these arrows lie flat, or aren't there, below the band's limit
        #expect(words(0.8, .stepped) == "High, steady" && words(0.8, .stacked) == "High, steady")
    }

    /// At a low the smallest watch says what to do in words, and shows a mute; the metric gives way there.
    @Test(arguments: [
        CGSize(width: 160, height: 106), CGSize(width: 163, height: 112), CGSize(width: 160, height: 150),
    ])
    func whatToDoNowHasRoomBeforeTheMetric(size: CGSize) throws {
        for words in [CardWords.en, .es] {
            for status in [AlertStatus.needed(.low), .paused(.low, until: Self.now + 1800)] {
                var data = Self.data(last: 65)
                data.alerts = CardAlerts(status: status)
                let look = try #require(StatusBadge.card(status, pump: nil, now: data.now, words: words))
                let pill = try #require(
                    GlucoseCard.picture(
                        surface: .watchApp, size: size, config: GraphConfig(), data: data, unit: .mgdl, dark: true,
                        words: words
                    ).pill)
                // a mute has its bell at least: beside it stands *Low*
                let least = look.tonal ? pill.height : StatusBadge.width(look, h: pill.height, short: true)
                #expect(pill.width >= least - 0.5, "\(look.text) \(size)")
                #expect(pill.maxX <= size.width)
            }
        }
    }

    @Test func aDayAtEveryFiveMinutesKeepsTheNewest() {
        let minutes = (0..<1440).map { GraphReading(t: Double($0) * 60, v: 100) }
        let few = minutes.thinned(from: 0, every: 300)
        #expect(few.last == minutes.last)
        #expect(few.count == 288)
        #expect(zip(few, few.dropFirst()).allSatisfy { $1.t - $0.t == 300 })
    }

    @Test func theReportIsTheSameCountedElsewhere() throws {
        let data = Self.data()
        let there = GlucoseReport.count(data.readings, days: 1, now: Self.now, config: GraphConfig())
        let came = try JSONDecoder().decode(GlucoseReport.Counted.self, from: JSONEncoder().encode(there))
        #expect(
            GlucoseReport.of(came, config: GraphConfig(), unit: .mgdl)
                == GlucoseReport.of(data.readings, days: 1, now: Self.now, config: GraphConfig(), unit: .mgdl))
    }
}
