// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import CoreGraphics
import Foundation
import SukraraCore
import Testing

@testable import SukraraGraph

/// The Live Activity's small form on every Apple Watch and in CarPlay (sizes: Apple's Human Interface Guidelines, Live Activities):
/// nothing of the value is lost, its time is always there, and the graph has a line.
struct SmallCardTests {
    static let now: TimeInterval = 1_800_000_000

    nonisolated struct Form: CustomTestStringConvertible, Sendable {
        let name: String
        let size: CGSize
        var testDescription: String { name }
        init(_ name: String, _ width: CGFloat, _ height: CGFloat) {
            (self.name, size) = (name, CGSize(width: width, height: height))
        }
        var inside: CGSize {
            let m = SmallCard.margins(size)
            return CGSize(width: size.width - 2 * m.width, height: size.height - 2 * m.height)
        }
    }

    nonisolated static let watches = [
        Form("40 mm", 152, 69.5), Form("41 mm", 165, 72.5), Form("42 mm", 176, 72.5), Form("44 mm", 173, 76.5),
        Form("45 mm", 184, 80.5), Form("46 mm", 194, 80.5), Form("Ultra 3", 198, 81.5), Form("Ultra 1, 2", 191, 81.5),
    ]
    nonisolated static let cars = [Form("car 170", 170, 78), Form("car 240", 240, 78), Form("car, tall", 240, 100)]

    /// The last readings end at `last`, `age` seconds ago, with everything a card can have beside them.
    private static func snapshot(_ last: Int, age: TimeInterval = 0, unit: GlucoseUnit = .mgdl, name: String? = nil)
        -> WidgetSnapshot
    {
        let readings = stride(from: 72.0, through: 0, by: -1).map { i in
            GraphReading(
                t: now - age - i * 300, v: Double(last) + (last < 100 ? i : -min(i, 60)), rate: last < 100 ? -1.4 : 1.4)
        }
        let marks = [
            GraphMark(t: now - 3000, k: "rapid", a: 4.5, n: "", id: "a"),
            GraphMark(t: now - 900, k: "carbs", a: 15, n: "", id: "b"),
        ]
        var data = CardData(readings: readings, marks: marks, now: now)
        data.sensor = SensorInfo(start: now - 8 * 86400, end: now + 6 * 86400, warmupEnd: now - 8 * 86400 + 3600)
        data.alerts = CardAlerts(status: last < 70 ? .needed(.low) : .none)
        return WidgetSnapshot(writtenAt: now, data: data, config: GraphConfig(), unit: unit, name: name).small()
    }

    private static func context(_ size: CGSize) -> CGContext {
        CGContext(
            data: nil, width: Int(size.width.rounded(.up)) + 1, height: Int(size.height.rounded(.up)) + 1,
            bitsPerComponent: 8,
            bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    }

    /// As `CardPicture` draws it, and what was laid out.
    private static func draw(_ s: WidgetSnapshot, _ part: CardPart, _ place: SmallCard.Part, words: CardWords = .en)
        -> CardLayout
    {
        var style = CardSurface.activitySmall.style(
            s.config, sensor: s.data.sensor, pause: s.data.pause, pump: s.data.pump, words: words)
        style.unit = s.unit
        return GlucoseCard.draw(
            context(place.drawn), size: place.drawn, readings: s.data.readings, marks: s.data.marks, now: s.data.now,
            style,
            GraphPalette.of(dark: true), surface: .activitySmall, part: part, alerts: s.data.alerts)
    }

    @Test(arguments: watches + cars, [nil, "Ana"])
    func theValueItsTimeAndALine(_ form: Form, name: String?) throws {
        for (last, unit) in [
            (112, GlucoseUnit.mgdl), (64, .mgdl), (39, .mgdl), (214, .mgdl), (312, .mgdl), (250, .mmol), (62, .mmol),
        ] {
            let at = Comment(rawValue: "\(form.name) \(name ?? "") \(last) \(unit)")
            let s = Self.snapshot(last, unit: unit, name: name)
            let place = SmallCard(form.inside, hasValue: true, hasName: name != nil, hasTime: true)
            let value = Self.draw(s, .value, place.value)
            let number = try #require(value.first("value.number")?.box, at)
            // as large as others' (17 pt tall is a font of 24), and all of it there with its arrow
            #expect(number.height * place.value.zoom >= 17, at)
            let trend = try #require(value.first("value.trend")?.box, at)
            #expect(trend.maxX <= place.value.drawn.width + 1, at)
            #expect(number.minY >= -1 && number.maxY <= place.value.drawn.height + 1, at)
            // the time is written once, under it, by the place
            #expect(value.first("value.time") == nil && place.time != nil, at)

            let part = try #require(place.graph, at)
            let graph = Self.draw(s, .graph, part)
            let plot = try #require(graph.first("chart.plot")?.box, at)
            #expect(plot.width * part.zoom >= 24 && plot.height * part.zoom >= 20, at)
            // nothing that a wrist or a driver has no use for
            #expect(["chart.markers", "chart.label", "chart.sensor"].allSatisfy { graph.first($0) == nil }, at)
        }
    }

    /// Never by colour alone: from 42 mm on a low says so, and so does a high.
    @Test(arguments: watches.dropFirst(2) + cars, [64, 214])
    func theRangeIsAWordToo(_ form: Form, last: Int) throws {
        let place = SmallCard(form.inside, hasValue: true, hasName: false, hasTime: true)
        let range = try #require(Self.draw(Self.snapshot(last), .value, place.value).first("value.range"))
        #expect(range.box != nil, "\(range.info)")
    }

    /// Struck through, with its time under it, large enough to read.
    @Test(arguments: watches + cars, [nil, "Ana"])
    func anOldValue(_ form: Form, name: String?) throws {
        let s = Self.snapshot(112, age: 480, name: name).standing()
        let place = SmallCard(form.inside, hasValue: true, hasName: name != nil, hasTime: false)
        let value = Self.draw(s, .value, place.value)
        #expect(value.first("value.number")?.info == "112 struck")
        let time = try #require(value.first("value.time")?.box)
        #expect(time.maxX <= place.value.drawn.width && time.maxY <= place.value.drawn.height + 1)
        // its line is a quarter taller than its text
        #expect(time.height / 1.25 * place.value.zoom >= 11)
        #expect(place.time == nil)
    }

    /// Without a value its words have the whole width, and no graph is beside them.
    @Test(arguments: watches + cars)
    func noReading(_ form: Form) throws {
        let place = SmallCard(form.inside, hasValue: false, hasName: false, hasTime: false)
        #expect(place.graph == nil && place.time == nil && place.value.box.width == form.inside.width)
        let s = Self.snapshot(112, age: 25 * 60)
        for words in [CardWords.en, .es] {
            #expect(Self.draw(s, .value, place.value, words: words).first("value.none") != nil)
        }
    }

    /// The parts never lie over each other and stay inside.
    @Test(arguments: watches + cars, [true, false])
    func thePartsStandApart(_ form: Form, hasName: Bool) {
        for hasTime in [true, false] {
            let place = SmallCard(form.inside, hasValue: true, hasName: hasName, hasTime: hasTime)
            let boxes = [place.name, place.value.box, place.time, place.graph?.box].compactMap(\.self)
            #expect(boxes.count == 2 + (hasName ? 1 : 0) + (hasTime ? 1 : 0))
            for (i, a) in boxes.enumerated() {
                #expect(CGRect(origin: .zero, size: form.inside).insetBy(dx: -0.01, dy: -0.01).contains(a))
                #expect(boxes.dropFirst(i + 1).allSatisfy { a.insetBy(dx: 0.01, dy: 0.01).intersection($0).isEmpty })
            }
            #expect((1...1.25).contains(place.value.zoom))
        }
    }

    /// A place much narrower than any there is: the value, whole.
    @Test func noRoomForALine() {
        let place = SmallCard(CGSize(width: 110, height: 50), hasValue: true, hasName: false, hasTime: true)
        #expect(place.graph == nil && place.value.box.width == 110)
    }
}
