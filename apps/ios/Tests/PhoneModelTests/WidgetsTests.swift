// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import Foundation
import SukraraCore
import SukraraGraph
import Testing

@testable import PhoneModel

/// What the widgets and the Live Activity show outside the app: never an old value as one of now, what a driver may see and no
/// more, what was chosen there, in the room iOS gives.
struct WidgetsTests {
    private let now: TimeInterval = 1_800_000_000

    /// A reading a minute for a day, never the same twice in a row, the newest `age` seconds old.
    private func readings(age: TimeInterval = 20) -> [GraphReading] {
        (0..<1440).map { n in
            let minute = Double(1439 - n)
            return GraphReading(
                t: now - age - minute * 60 + Double(n * 7 % 11), v: 120 + 60 * sin(minute / 90) + Double(n * 13 % 9),
                rate: Double(n * 5 % 7) / 3, band: n % 3, stale: 330)
        }
    }

    /// A full day of somebody who writes notes, with a pump that sends its own graph.
    private func snapshot(age: TimeInterval = 20, hours: Int = 12, pump: Bool = false) -> WidgetSnapshot {
        let marks = (0..<40).map { n in
            GraphMark(
                t: now - Double(n) * 2000 - 300, k: ["rapid", "carbs", "note", "long"][n % 4], a: Double(n % 9) + 0.5,
                n: "Second plate, \(UUID().uuidString)", id: UUID().uuidString)
        }
        var config = GraphConfig()
        config.hours = hours
        let chart = PumpChart(
            iob: (0..<288).map { IobPoint(t: Int64(now) - Int64($0) * 300, units: Double($0 % 13) / 3) })
        return WidgetSnapshot(
            writtenAt: now,
            data: CardData(
                readings: readings(age: age), marks: marks,
                sensor: SensorInfo(start: now - 5 * 86_400, end: now + 9 * 86_400, warmupEnd: now - 5 * 86_400 + 3600),
                alerts: CardAlerts(
                    status: .needed(.low), last: LastTreatment.Info(tr: marks[0], until: now + 3000),
                    muteEnds: Dictionary(uniqueKeysWithValues: marks.map { ($0.id, $0.t + 3600) })),
                now: now, pump: pump ? PumpCard(t: Int64(now) - 60, iob: 2.4, rate: 0.9, chart: chart) : nil),
            config: config, unit: .mgdl, name: "Ana")
    }

    private func unpacked(_ data: Data?) throws -> WidgetSnapshot {
        let data = try #require(data)
        #expect(data.count <= ActivityCard.most)
        return try #require(WidgetSnapshot.decode(try (data as NSData).decompressed(using: .lzfse) as Data))
    }

    // MARK: the line over the clock

    @Test func aLineNeverSaysAnOldValueAsOneOfNow() {
        let shot = snapshot(age: 0)
        let read = Date(timeIntervalSince1970: shot.data.latest!.t)
        func line(_ seconds: TimeInterval) -> GlanceLine { shot.line(at: read.addingTimeInterval(seconds)) }
        // at its limit it is still one of now, a second later no more (contracts/graph/freshness)
        for age in stride(from: 0.0, through: 330, by: 15) {
            guard case .now(_, let arrow, let at) = line(age) else {
                Issue.record("\(age) s")
                continue
            }
            #expect(at == read)
            #expect(arrow != nil)
        }
        for age in stride(from: 331.0, through: 1200, by: 11) {
            guard case .was(_, let at) = line(age) else {
                Issue.record("\(age) s")
                continue
            }
            #expect(at == read)
        }
        for age in [1201, 3600, 10 * 3600] as [TimeInterval] { #expect(line(age) == .noReading(since: read)) }
    }

    @Test func aLineWithoutAValueSaysWhy() {
        var shot = snapshot()
        shot.data.readings = []
        shot.data.sensor = nil
        let at = Date(timeIntervalSince1970: now)
        #expect(shot.line(at: at) == .noReading(since: nil))
        shot.data.sensor = SensorInfo(start: now - 600, end: now + 86_400, warmupEnd: now + 3000)
        #expect(shot.line(at: at) == .warmingUp)
        var over = snapshot(age: 3600)
        over.data.sensor = SensorInfo(
            start: now - 15 * 86_400, end: now - 3600, warmupEnd: now - 14 * 86_400, endedAt: now - 3600)
        #expect(over.line(at: at) == .ended)
    }

    // MARK: at a glance

    /// Android Auto's list (docs/58): no treatments, no lines, nothing to act on, two metrics at most.
    @Test func aDriverSeesTheGlucoseAndNothingToActOn() {
        let whole = snapshot(pump: true)
        let glance = whole.atAGlance()
        #expect(glance.data.readings == whole.data.readings)
        #expect(glance.data.marks.isEmpty)
        #expect(glance.data.alerts == .none)
        #expect(glance.config.lines.isEmpty)
        #expect(glance.config.metricsShown == 2)
        let left = [
            glance.config.side, glance.config.sensorTime, glance.config.lastOn, glance.config.ringMarks,
            glance.config.iobGraph, glance.config.pumpLine, glance.config.setTime, glance.config.reservoir,
            glance.config.battery,
        ]
        #expect(!left.contains(true))
        #expect(glance.config.bands == whole.config.bands)
        #expect(glance.name == "Ana")
        #expect(whole.with(PlaceOverrides(slots: 0)).atAGlance().config.metricsShown == 0)
    }

    // MARK: little room

    @Test func besideTheValueOnTheLockScreenIsTheLineAlone() {
        let whole = snapshot(pump: true)
        let lock = whole.besideValue()
        #expect(lock.data.readings == whole.data.readings)
        #expect(lock.data.marks.isEmpty)
        #expect(!lock.config.side && !lock.config.sensorTime)
        #expect(lock.data.alerts == whole.data.alerts)  // what to do stays
    }

    @Test func aSmallCardWithoutAValueHasRoomToSayWhy() {
        let shot = snapshot()
        func rings(_ seconds: TimeInterval, small: Bool) -> Int {
            shot.ringless(if: small, at: shot.data(at: Date(timeIntervalSince1970: now + seconds))).config.metricsShown
        }
        #expect(rings(0, small: true) == shot.config.metricsShown)
        #expect(rings(600, small: true) == shot.config.metricsShown)  // struck through, but there
        #expect(rings(3600, small: true) == 0)
        #expect(rings(3600, small: false) == shot.config.metricsShown)
    }

    // MARK: what was chosen for one place

    @Test func aPlaceChangesOnlyWhatWasChosenThere() {
        var shot = snapshot()
        shot.config.metricsShown = 1
        #expect(shot.with(PlaceOverrides()) == shot)
        let placed = shot.with(PlaceOverrides(hours: 3, slots: 0, ringRange: .tight, side: false, sensor: false))
        #expect(placed.config.hours == 3)
        #expect(placed.config.metricsShown == 0)
        #expect(placed.config.ringRange == .tight)
        #expect(!placed.config.side)
        #expect(!placed.config.sensorTime)
        #expect(placed.data == shot.data)
        #expect(placed.config.bands == shot.config.bands)
    }

    /// The choices of the Live Activity stay this iPhone's own, and a file from before them still opens.
    @Test func theLiveActivitysChoicesAreKept() async throws {
        let world = LiveWorld()
        await world.start()
        var look = LookFacts()
        look.place.hours = 3
        look.place.sensor = false
        _ = await world.logic.set(look: look)
        #expect(world.logic.look.activity == PlaceOverrides(hours: 3, sensor: false))
        look.place = PlaceOverrides()
        #expect(look.activity == nil)

        let before = try JSONEncoder().encode(LookFacts(unit: .mmol))
        #expect(!String(decoding: before, as: UTF8.self).contains("activity"))
        #expect(try JSONDecoder().decode(LookFacts.self, from: before).unit == .mmol)
    }

    // MARK: the Live Activity's card, in 4 KB

    @Test(arguments: [3, 6, 12, 24], [false, true])
    func theLiveActivityFitsWithItsHours(hours: Int, pump: Bool) throws {
        let whole = snapshot(hours: hours, pump: pump)
        let card = try unpacked(ActivityCard.packed(whole))
        #expect(card.config.hours == min(hours, 12))
        #expect(card.data.latest == whole.data.latest)
        #expect(card.name == "Ana")
        let steps = zip(card.data.readings, card.data.readings.dropFirst()).map { $1.t - $0.t }
        // longer and the line would break
        #expect(steps.allSatisfy { $0 < 15 * 60 })
        let oldest = try #require(card.data.readings.first)
        #expect(whole.data.now - oldest.t > Double(card.config.hours) * 3600 - 900)
        #expect(card.data.marks.count == whole.data.marks.count { $0.t >= now - Double(card.config.hours) * 3600 })
        // each keeps its mute
        for mark in card.data.marks { #expect(card.data.alerts.muteEnds[mark.id] == mark.t + 3600) }
        #expect(card.data.pump?.iob == (pump ? 2.4 : nil))
    }

    @Test func theLiveActivityShowsWhatWasChosenForIt() throws {
        let card = try unpacked(
            ActivityCard.packed(snapshot(hours: 24), PlaceOverrides(hours: 3, slots: 0, sensor: false)))
        #expect(card.config.hours == 3)
        #expect(card.config.metricsShown == 0)
        #expect(!card.config.sensorTime)
    }

    /// Without room it goes back less far, and never without the value.
    @Test func withoutRoomTheLiveActivityGoesBackLessFar() throws {
        let whole = snapshot()
        let full = try #require(ActivityCard.packed(whole))
        let less = try #require(ActivityCard.packed(whole, most: full.count - 600))
        let card = try #require(WidgetSnapshot.decode(try (less as NSData).decompressed(using: .lzfse) as Data))
        #expect(card.data.latest == whole.data.latest)
        #expect(ActivityCard.packed(whole, most: 10) == nil)
    }

    // MARK: a widget's pictures

    @Test func aTimelineHasAsManyPicturesAsItMay() {
        let shot = snapshot(), at = Date(timeIntervalSince1970: now)
        let all = WidgetTimeline.dates(shot, now: at)
        let few = WidgetTimeline.dates(shot, now: at, most: 8)
        #expect(all.count > 8)
        #expect(few == Array(all.prefix(8)))
        #expect(WidgetTimeline.dates(shot, now: at, most: 500) == all)
        // it is asked for the rest right after the last one
        #expect(WidgetTimeline.reloadAfter(few) == few.last?.addingTimeInterval(1))
    }
}
